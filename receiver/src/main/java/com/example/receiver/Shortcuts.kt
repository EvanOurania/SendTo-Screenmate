package com.example.receiver

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.shortcutsDataStore: DataStore<Preferences> by preferencesDataStore(name = "shortcuts")

/** A place to navigate to: a geo: or Google Maps link, and its name. */
data class Destination(val title: String, val url: String) {
    fun toJson(): JSONObject = JSONObject().put("title", title).put("url", url)

    companion object {
        fun fromJson(json: JSONObject?): Destination? {
            val url = json?.optString("url").orEmpty()
            return if (url.isBlank()) null else Destination(json?.optString("title").orEmpty(), url)
        }
    }
}

/**
 * A shortcut the user built in the Shortcuts screen (see [HomeShortcuts]). It stays there when it's
 * taken off the Home screen, so that it can be put back.
 */
data class HomeShortcut(
    /** Also the id of the Android shortcut on the Home screen. */
    val id: String,
    val name: String,
    /** Where it navigates. */
    val destination: Destination?,
    /**
     * Seconds before the default app opens by itself, as in the settings: with 0 it navigates without
     * the chooser, unless the default is "ask every time".
     */
    val delaySeconds: Int = 0,
    /** Its own navigation apps and Waze options; null: those of the settings. */
    val navigator: NavigatorSettings? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** How it opens, given the settings' [appSettings]: their apps or its own, and its delay. */
    fun navigatorSettings(appSettings: NavigatorSettings): NavigatorSettings =
        (navigator ?: appSettings).copy(delaySeconds = delaySeconds)

    /** The name on the Home screen: never empty, which Android refuses. */
    fun label(context: Context): String =
        name.ifBlank { destination?.title?.ifBlank { null } ?: context.getString(R.string.history_untitled) }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        destination?.let { put("destination", it.toJson()) }
        put("delaySeconds", delaySeconds)
        navigator?.let { put("navigator", it.toJson()) }
        put("createdAt", createdAt)
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        fun fromJson(json: JSONObject) = HomeShortcut(
            id = json.optString("id"),
            name = json.optString("name"),
            destination = Destination.fromJson(json.optJSONObject("destination")),
            delaySeconds = json.optInt("delaySeconds", 0),
            navigator = NavigatorSettings.fromJson(json.optJSONObject("navigator")),
            createdAt = json.optLong("createdAt"),
        )

        fun listFromJson(text: String?): List<HomeShortcut> {
            val array = JSONArray(text ?: "[]")
            return (0 until array.length()).map { fromJson(array.getJSONObject(it)) }.filter { it.id.isNotBlank() }
        }

        fun listToJson(shortcuts: List<HomeShortcut>): String = JSONArray(shortcuts.map { it.toJson() }).toString()
    }
}

class ShortcutsRepository(private val context: Context) {

    companion object {
        private val SHORTCUTS_KEY = stringPreferencesKey("shortcut_items")
    }

    /** The newest first. */
    val shortcuts: Flow<List<HomeShortcut>> = context.shortcutsDataStore.data.map { preferences ->
        HomeShortcut.listFromJson(preferences[SHORTCUTS_KEY]).sortedByDescending { it.createdAt }
    }

    suspend fun get(id: String): HomeShortcut? = shortcuts.first().firstOrNull { it.id == id }

    /** Adds it, or replaces the one with its id. */
    suspend fun save(shortcut: HomeShortcut) = edit { items ->
        if (items.any { it.id == shortcut.id }) items.map { if (it.id == shortcut.id) shortcut else it } else items + shortcut
    }

    suspend fun remove(id: String) = edit { items -> items.filterNot { it.id == id } }

    /** An app was removed from those the user added: no longer in the shortcuts' own settings. */
    suspend fun removeApp(app: String) = edit { items ->
        items.map { shortcut -> shortcut.navigator?.let { shortcut.copy(navigator = it.withoutApp(app)) } ?: shortcut }
    }

    /** Adds them, except the ones already there. */
    suspend fun addMissing(shortcuts: List<HomeShortcut>) = edit { items ->
        items + shortcuts.filter { new -> items.none { it.id == new.id } }
    }

    private suspend fun edit(transform: (List<HomeShortcut>) -> List<HomeShortcut>) {
        context.shortcutsDataStore.edit { preferences ->
            preferences[SHORTCUTS_KEY] = HomeShortcut.listToJson(transform(HomeShortcut.listFromJson(preferences[SHORTCUTS_KEY])))
        }
    }
}
