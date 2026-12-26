package com.example.receiver

import android.content.Context
import androidx.annotation.StringRes
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.text.Collator

private val Context.favoritesDataStore: DataStore<Preferences> by preferencesDataStore(name = "favorites")

/** A saved link: from the history, shared by another app or typed. A link is in the favorites only once. */
data class FavoriteItem(
    val title: String,
    val url: String,
    val addedAt: Long,
    /** When it was last opened from the favorites, 0 if never. */
    val lastOpenedAt: Long = 0,
    /** How many times it was opened from the favorites. */
    val openCount: Int = 0,
    val pinned: Boolean = false,
    /** The position among the pinned favorites, which the user sorts by hand. */
    val pinOrder: Int = 0,
    /** Its own icon; null: the one all those like it have (see [shownIcon]). */
    val icon: ShortcutIcon? = null,
    /**
     * For a short link, the place's name and address that Google Maps gave: whole, since the title, which
     * may be only a part of the address, can change. Blank if it has none, null if it's still to be looked up.
     */
    val foundAddress: String? = null,
) {
    val shownIcon: ShortcutIcon get() = icon ?: defaultIcon(url)

    /** To show next to the title. Blank if it has none, null if it's still to be looked up (see [FavoritesRepository.lookUpAddress]). */
    val address: String?
        get() = when {
            !MapsUtils.isShortLink(url) -> MapsUtils.extractAddress(url, title).orEmpty()
            foundAddress == null -> null
            else -> MapsUtils.addressBesideTitle(foundAddress, title).orEmpty()
        }

    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("url", url)
        put("addedAt", addedAt)
        put("lastOpenedAt", lastOpenedAt)
        put("openCount", openCount)
        put("pinned", pinned)
        put("pinOrder", pinOrder)
        icon?.let { put("icon", it.toJson()) }
        foundAddress?.let { put("foundAddress", it) }
    }

    companion object {
        /** Without one of its own: a pin for a place, a compass for a web page or a text. */
        fun defaultIcon(url: String): ShortcutIcon =
            if (MapsUtils.isLocationLink(url)) ShortcutIcon() else ShortcutIcon(symbol = ShortcutSymbol.EXPLORE)

        fun fromJson(json: JSONObject) = FavoriteItem(
            title = json.optString("title"),
            url = json.optString("url"),
            addedAt = json.optLong("addedAt"),
            lastOpenedAt = json.optLong("lastOpenedAt"),
            openCount = json.optInt("openCount"),
            pinned = json.optBoolean("pinned"),
            pinOrder = json.optInt("pinOrder"),
            icon = ShortcutIcon.fromJson(json.optJSONObject("icon")),
            foundAddress = if (json.has("foundAddress")) json.optString("foundAddress") else null,
        )
    }
}

/** How the favorites that aren't pinned are sorted. */
enum class FavoritesSort(val key: String, @param:StringRes val label: Int) {
    ALPHABETICAL("alphabetical", R.string.sort_alphabetical),
    ADDED("added", R.string.sort_added),
    OPENED("opened", R.string.sort_opened),
    OPEN_COUNT("open_count", R.string.sort_open_count);

    companion object {
        fun fromKey(key: String?): FavoritesSort = entries.firstOrNull { it.key == key } ?: ADDED
    }
}

/** The pinned favorites in their order, then the others sorted by [sort], the newest or most used first. */
fun sortFavorites(items: List<FavoriteItem>, sort: FavoritesSort): List<FavoriteItem> {
    val (pinned, others) = items.partition { it.pinned }
    val sortedOthers = when (sort) {
        FavoritesSort.ALPHABETICAL -> others.sortedWith(compareBy(Collator.getInstance()) { it.title })
        FavoritesSort.ADDED -> others.sortedByDescending { it.addedAt }
        // Never opened (0) last
        FavoritesSort.OPENED -> others.sortedByDescending { it.lastOpenedAt }
        FavoritesSort.OPEN_COUNT -> others.sortedWith(
            compareByDescending<FavoriteItem> { it.openCount }.thenByDescending { it.lastOpenedAt }
        )
    }
    return pinned.sortedBy { it.pinOrder } + sortedOthers
}

class FavoritesRepository(private val context: Context) {

    companion object {
        private val FAVORITES_KEY = stringPreferencesKey("favorite_items")
        private val SORT_KEY = stringPreferencesKey("sort")
    }

    val favorites: Flow<List<FavoriteItem>> = context.favoritesDataStore.data.map { read(it) }

    val sort: Flow<FavoritesSort> = context.favoritesDataStore.data.map { FavoritesSort.fromKey(it[SORT_KEY]) }

    suspend fun saveSort(sort: FavoritesSort) {
        context.favoritesDataStore.edit { it[SORT_KEY] = sort.key }
    }

    /** False if the link is in the favorites already. [foundAddress]: null if it's still to be looked up. */
    suspend fun add(title: String, url: String, icon: ShortcutIcon? = null, foundAddress: String? = null): Boolean {
        var isAdded = false
        edit { items ->
            if (items.any { it.url == url }) {
                items
            } else {
                isAdded = true
                items + FavoriteItem(title, url, addedAt = System.currentTimeMillis(), icon = icon, foundAddress = foundAddress)
            }
        }
        return isAdded
    }

    suspend fun remove(item: FavoriteItem) = edit { items -> items.filterNot { it.url == item.url } }

    /** Puts back a favorite deleted by mistake, as it was. */
    suspend fun restore(item: FavoriteItem) = edit { items -> if (items.any { it.url == item.url }) items else items + item }

    /** Adds those whose link isn't there yet (see [mergeFavorites]). How many they were. */
    suspend fun addMissing(added: List<FavoriteItem>): Int {
        var count = 0
        edit { items -> mergeFavorites(items, added).also { count = it.size - items.size } }
        return count
    }

    suspend fun rename(url: String, title: String) = edit { items ->
        items.map { if (it.url == url) it.copy(title = title) else it }
    }

    /**
     * Asks Google Maps for the address of the favorite with the short link [url], and saves it, with the
     * place's name if the favorite is still called after its link: it was added without an answer. Without
     * one this time too (e.g. offline) it's still to be looked up.
     */
    suspend fun lookUpAddress(url: String) {
        if (!MapsUtils.isShortLink(url)) return
        val fullUrl = MapsUtils.expandShortLinkOrNull(url) ?: return
        val foundAddress = MapsUtils.extractNameAndAddress(fullUrl).orEmpty()
        val name = MapsUtils.extractName(fullUrl)
        edit { items ->
            items.map {
                if (it.url != url) return@map it
                it.copy(title = if (it.title == url && name != null) name else it.title, foundAddress = foundAddress)
            }
        }
    }

    /**
     * Changes all that the user can of the favorite [url]. False if another one has the link [newUrl] already.
     * [foundAddress]: that of [newUrl], null if it isn't known.
     */
    suspend fun change(url: String, title: String, newUrl: String, icon: ShortcutIcon?, foundAddress: String?): Boolean {
        var isChanged = false
        edit { items ->
            if (newUrl != url && items.any { it.url == newUrl }) {
                items
            } else {
                isChanged = true
                items.map {
                    if (it.url != url) return@map it
                    // Another link may be another place
                    val oldAddress = if (newUrl == url) it.foundAddress else null
                    it.copy(title = title, url = newUrl, icon = icon, foundAddress = foundAddress ?: oldAddress)
                }
            }
        }
        return isChanged
    }

    suspend fun setIcon(url: String, icon: ShortcutIcon) = edit { items ->
        items.map { if (it.url == url) it.copy(icon = icon) else it }
    }

    suspend fun recordOpen(url: String) = edit { items ->
        items.map { if (it.url == url) it.copy(lastOpenedAt = System.currentTimeMillis(), openCount = it.openCount + 1) else it }
    }

    /** A newly pinned favorite goes below the other pinned ones. */
    suspend fun setPinned(url: String, pinned: Boolean) = edit { items ->
        val nextPinOrder = (items.filter { it.pinned }.maxOfOrNull { it.pinOrder } ?: -1) + 1
        items.map { if (it.url == url) it.copy(pinned = pinned, pinOrder = if (pinned) nextPinOrder else 0) else it }
    }

    /** [urls]: the pinned favorites in their new order. */
    suspend fun savePinnedOrder(urls: List<String>) = edit { items ->
        items.map { item -> urls.indexOf(item.url).takeIf { it >= 0 }?.let { item.copy(pinOrder = it) } ?: item }
    }

    private suspend fun edit(transform: (List<FavoriteItem>) -> List<FavoriteItem>) {
        context.favoritesDataStore.edit { preferences ->
            val items = transform(read(preferences))
            preferences[FAVORITES_KEY] = JSONArray(items.map { it.toJson() }).toString()
        }
    }

    private fun read(preferences: Preferences): List<FavoriteItem> {
        val jsonArray = JSONArray(preferences[FAVORITES_KEY] ?: "[]")
        return (0 until jsonArray.length()).map { FavoriteItem.fromJson(jsonArray.getJSONObject(it)) }
    }
}
