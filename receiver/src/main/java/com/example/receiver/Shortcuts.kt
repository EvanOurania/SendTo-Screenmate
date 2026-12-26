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

enum class ShortcutKind(val key: String) {
    /** Navigates to a place. */
    PLACE("place"),
    /** Shows places to choose from (see [PlacePage]). */
    CHOOSER("chooser");

    companion object {
        fun fromKey(key: String?): ShortcutKind = entries.firstOrNull { it.key == key } ?: PLACE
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
    /** Where it navigates, for [ShortcutKind.PLACE]. */
    val destination: Destination?,
    val kind: ShortcutKind = ShortcutKind.PLACE,
    /** The places to choose from, for [ShortcutKind.CHOOSER]. */
    val pages: List<PlacePage> = emptyList(),
    /** In the place chooser, each place only once. */
    val noDuplicates: Boolean = false,
    /** In the place chooser, no pages without places. */
    val hideEmptyPages: Boolean = false,
    /** In the place chooser, less space between the places. */
    val compactPlaces: Boolean = false,
    /** In the place chooser, no vertical scrolling: the places that don't fit go on another page (see [ShownPage.split]). */
    val noScrolling: Boolean = false,
    /** Its own navigation apps, delay and Waze options; null: those of the settings. */
    val navigator: NavigatorSettings? = null,
    /** Its own icon; null: the app's icon for the shortcuts. */
    val icon: ShortcutIcon? = null,
    val createdAt: Long = System.currentTimeMillis(),
) {
    /** How it opens: as the settings say ([appSettings]), or as its own. */
    fun navigatorSettings(appSettings: NavigatorSettings): NavigatorSettings = navigator ?: appSettings

    /** What its place chooser shows, with the places of [sources]. */
    fun shownPages(sources: PlaceSources): List<ShownPage> {
        val shown = resolvePages(pages, sources, noDuplicates)
        // When they're all empty, one is left to say so
        return if (hideEmptyPages) shown.filterNot { it.isEmpty }.ifEmpty { shown.take(1) } else shown
    }

    /** The name on the Home screen: never empty, which Android refuses. */
    fun label(context: Context): String = name.ifBlank {
        when (kind) {
            ShortcutKind.PLACE -> destination?.title?.ifBlank { null } ?: context.getString(R.string.untitled_place)
            ShortcutKind.CHOOSER -> context.getString(R.string.choose_place_title)
        }
    }

    /** Has what it needs to be saved: a place, or a section to choose from. */
    val isComplete: Boolean get() = when (kind) {
        ShortcutKind.PLACE -> destination != null
        ShortcutKind.CHOOSER -> pages.any { it.sections.isNotEmpty() }
    }

    /** A favorite was given another name or link: where it's as it was ([old]), it becomes [new]. */
    fun withFavoriteChanged(old: Destination, new: Destination): HomeShortcut {
        fun Destination.changed() = if (this == old) new else this
        val isNamedAfterIt = kind == ShortcutKind.PLACE && destination?.url == old.url && name == old.title
        return copy(
            name = if (isNamedAfterIt) new.title else name,
            destination = if (isNamedAfterIt) new else destination?.changed(),
            pages = pages.map { page ->
                page.copy(sections = page.sections.map { section -> section.copy(places = section.places.map { it.changed() }) })
            },
        )
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("name", name)
        destination?.let { put("destination", it.toJson()) }
        put("kind", kind.key)
        if (pages.isNotEmpty()) put("pages", JSONArray(pages.map { it.toJson() }))
        put("noDuplicates", noDuplicates)
        put("hideEmptyPages", hideEmptyPages)
        put("compactPlaces", compactPlaces)
        put("noScrolling", noScrolling)
        navigator?.let { put("navigator", it.toJson()) }
        icon?.let { put("icon", it.toJson()) }
        put("createdAt", createdAt)
    }

    companion object {
        fun newId(): String = UUID.randomUUID().toString()

        fun fromJson(json: JSONObject) = HomeShortcut(
            id = json.optString("id"),
            name = json.optString("name"),
            destination = Destination.fromJson(json.optJSONObject("destination")),
            kind = ShortcutKind.fromKey(json.optString("kind")),
            pages = PlacePage.listFromJson(json.optJSONArray("pages")),
            noDuplicates = json.optBoolean("noDuplicates"),
            hideEmptyPages = json.optBoolean("hideEmptyPages"),
            compactPlaces = json.optBoolean("compactPlaces"),
            noScrolling = json.optBoolean("noScrolling"),
            navigator = NavigatorSettings.fromJson(json.optJSONObject("navigator"))?.let { navigator ->
                // Saved when the shortcuts had a delay of their own, also with the settings' apps
                if (json.has("delaySeconds")) navigator.copy(delaySeconds = json.optInt("delaySeconds")) else navigator
            },
            icon = ShortcutIcon.fromJson(json.optJSONObject("icon")),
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
        private val THEME_COLORS_KEY = stringPreferencesKey("theme_colors")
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

    /** The device's theme colors when the icons that have them were made (see [IconColor.themeColors]). */
    suspend fun themeColors(): String? = context.shortcutsDataStore.data.first()[THEME_COLORS_KEY]

    suspend fun saveThemeColors(colors: String) {
        context.shortcutsDataStore.edit { it[THEME_COLORS_KEY] = colors }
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
