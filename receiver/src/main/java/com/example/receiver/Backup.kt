package com.example.receiver

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import kotlin.io.encoding.Base64

/**
 * The favorites and the shortcuts as saved in a file (see [BackupFile]), to have them on another device
 * or after the app is installed again. Without the settings and the pairing: the encryption key is a
 * secret, and the file may end up anywhere.
 */
class Backup(
    val favorites: List<FavoriteItem>,
    val shortcuts: List<HomeShortcut>,
    /** The photos of their icons, by file name (see [ShortcutIcons.photoFile]). */
    val photos: Map<String, ByteArray> = emptyMap(),
) {
    val isEmpty: Boolean get() = favorites.isEmpty() && shortcuts.isEmpty()

    fun toJson(): JSONObject = JSONObject().apply {
        put("format", FORMAT)
        put("version", VERSION)
        put("favorites", JSONArray(favorites.map { it.toJson() }))
        put("shortcuts", JSONArray(shortcuts.map { it.toJson() }))
        put("photos", JSONObject().apply { photos.forEach { (name, bytes) -> put(name, Base64.encode(bytes)) } })
    }

    companion object {
        private const val FORMAT = "screenmate-receiver-backup"
        private const val VERSION = 1
        // As ShortcutIcons.savePhoto names them. It becomes a path: a file made by others can't choose where
        private val PHOTO_NAME = Regex("^[0-9a-f-]{36}\\.webp$")

        /**
         * What [text] has in it, leaving out what couldn't be used: links without an address, shortcuts
         * with nothing to open, icons whose photo is missing. Null if it isn't a file saved by this app.
         */
        fun fromJson(text: String): Backup? = try {
            val json = JSONObject(text)
            if (json.optString("format") == FORMAT) read(json) else null
        } catch (_: JSONException) {
            null
        }

        private fun read(json: JSONObject): Backup {
            val photosJson = json.optJSONObject("photos") ?: JSONObject()
            val photos = photosJson.keys().asSequence().filter { PHOTO_NAME.matches(it) }.mapNotNull { name ->
                try {
                    name to Base64.decode(photosJson.getString(name))
                } catch (_: IllegalArgumentException) {
                    null
                }
            }.toMap()

            // An icon that shows something else keeps no trace of a missing photo
            fun ShortcutIcon.withPhotoIn(names: Set<String>): ShortcutIcon? = when {
                photo == null || photo in names -> this
                type == IconType.PHOTO -> null
                else -> copy(photo = null)
            }

            val favoritesJson = json.optJSONArray("favorites") ?: JSONArray()
            val favorites = (0 until favoritesJson.length())
                .mapNotNull { favoritesJson.optJSONObject(it) }
                .map { FavoriteItem.fromJson(it) }
                .filter { it.url.isNotBlank() }
                .distinctBy { it.url }
                .map { it.copy(icon = it.icon?.withPhotoIn(photos.keys)) }
            val shortcuts = HomeShortcut.listFromJson((json.optJSONArray("shortcuts") ?: JSONArray()).toString())
                .filter { it.isComplete }
                .distinctBy { it.id }
                .map { it.copy(icon = it.icon?.withPhotoIn(photos.keys)) }
            return Backup(favorites, shortcuts, photos)
        }
    }
}

/**
 * [current] with those of [added] that aren't there yet: the ones already there stay as they are. The
 * pinned ones added go below the pinned ones there are, in their order.
 */
fun mergeFavorites(current: List<FavoriteItem>, added: List<FavoriteItem>): List<FavoriteItem> {
    val urls = current.map { it.url }.toSet()
    val firstPinOrder = (current.filter { it.pinned }.maxOfOrNull { it.pinOrder } ?: -1) + 1
    val new = added.filter { it.url !in urls }
    val pinOrders = new.filter { it.pinned }.sortedBy { it.pinOrder }.withIndex().associate { (index, item) -> item.url to firstPinOrder + index }
    return current + new.map { it.copy(pinOrder = pinOrders[it.url] ?: 0) }
}

/** Saves a [Backup] in a file that the user chose, and adds what's in one to what there is. */
object BackupFile {
    const val MIME_TYPE = "application/json"

    // Hundreds of photos: something bigger isn't a file of this app, and would fill the memory
    private const val MAX_BYTES = 32 * 1024 * 1024

    /** How many were added. */
    data class Added(val favorites: Int, val shortcuts: Int)

    /** What there is to save now. */
    suspend fun current(context: Context): Backup {
        val favorites = FavoritesRepository(context).favorites.first()
        val shortcuts = ShortcutsRepository(context).shortcuts.first()
        return withContext(Dispatchers.IO) {
            val photos = (favorites.mapNotNull { it.icon } + shortcuts.mapNotNull { it.icon })
                .mapNotNull { it.photo }
                .distinct()
                .map { it to ShortcutIcons.photoFile(context, it) }
                .filter { (_, file) -> file.isFile }
                .associate { (name, file) -> name to file.readBytes() }
            Backup(favorites, shortcuts, photos)
        }
    }

    /** False if the file can't be written. */
    suspend fun write(context: Context, uri: Uri, backup: Backup): Boolean = withContext(Dispatchers.IO) {
        try {
            // "wt": a file already there may be longer, and its end would stay
            val output = context.contentResolver.openOutputStream(uri, "wt") ?: return@withContext false
            output.use { it.write(backup.toJson().toString().toByteArray()) }
            true
        } catch (_: Exception) {
            // No space left, or the app that has the file refuses
            false
        }
    }

    /** Null if the file can't be read or isn't one of this app. */
    suspend fun read(context: Context, uri: Uri): Backup? = withContext(Dispatchers.IO) {
        try {
            context.contentResolver.openInputStream(uri)?.use { Backup.fromJson(readText(it)) }
        } catch (_: Exception) {
            null
        }
    }

    private fun readText(input: InputStream): String {
        val bytes = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val count = input.read(buffer)
            if (count < 0) return bytes.toString("UTF-8")
            bytes.write(buffer, 0, count)
            if (bytes.size() > MAX_BYTES) throw IOException("Too big")
        }
    }

    /**
     * Adds what's in [backup] and isn't there yet. Nothing there is changed or deleted. It goes on to the
     * end also if the screen is closed. An IOException means that there's no space left for the photos.
     */
    @Throws(IOException::class)
    suspend fun add(context: Context, backup: Backup): Added = withContext(NonCancellable + Dispatchers.IO) {
        // First, so that no icon is shown without its photo. Those not used are deleted at a later start
        for ((name, bytes) in backup.photos) {
            val file = ShortcutIcons.photoFile(context, name)
            if (file.exists()) continue
            file.parentFile?.mkdirs()
            try {
                file.writeBytes(bytes)
            } catch (e: IOException) {
                file.delete() // Not half of it
                throw e
            }
        }
        val favoritesAdded = FavoritesRepository(context).addMissing(backup.favorites)
        val shortcutsRepository = ShortcutsRepository(context)
        val currentIds = shortcutsRepository.shortcuts.first().map { it.id }.toSet()
        val newShortcuts = backup.shortcuts.filter { it.id !in currentIds }
        shortcutsRepository.addMissing(newShortcuts)
        HomeShortcuts.enableAgain(context, newShortcuts)
        Added(favoritesAdded, newShortcuts.size)
    }
}
