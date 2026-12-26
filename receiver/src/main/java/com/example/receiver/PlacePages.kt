package com.example.receiver

import android.content.Context
import androidx.annotation.StringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Where a [PlaceSection] takes its places from. Places only: web links and text are left out. */
enum class SectionSource(
    val key: String,
    @param:StringRes val label: Int,
    @param:StringRes val note: Int,
    /** How many it shows when added; null: all. */
    val defaultLimit: Int?,
    /** The list starts with the newest: "the last 5" rather than "the first 5". */
    val newestFirst: Boolean = false,
) {
    CHOSEN("chosen", R.string.source_chosen, R.string.source_chosen_note, null),
    FAVORITES("favorites", R.string.source_favorites, R.string.source_favorites_note, null),
    PINNED_FAVORITES("pinned", R.string.source_pinned, R.string.source_pinned_note, null),
    RECENTLY_OPENED("recent", R.string.source_recent, R.string.source_recent_note, 5, newestFirst = true),
    HISTORY("history", R.string.source_history, R.string.source_history_note, 5, newestFirst = true),
    MOST_USED("most_used", R.string.source_most_used, R.string.source_most_used_note, 5);

    /** Only the history can have a place more than once. */
    val canHaveDuplicates: Boolean get() = this == HISTORY

    companion object {
        fun fromKey(key: String?): SectionSource = entries.firstOrNull { it.key == key } ?: FAVORITES
    }
}

/** A list of places in a [PlacePage], with an optional title. */
data class PlaceSection(
    val id: String = newId(),
    val title: String = "",
    val source: SectionSource,
    /** At most this many; null: all. Not for [SectionSource.CHOSEN]. */
    val limit: Int? = source.defaultLimit,
    /** Each place once (see [SectionSource.canHaveDuplicates]). */
    val noDuplicates: Boolean = source.canHaveDuplicates,
    /** For [SectionSource.CHOSEN]. */
    val places: List<Destination> = emptyList(),
    /** Behind its places' icons, except those that have one of their own; null: none. */
    val iconColor: IconColor? = null,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("source", source.key)
        limit?.let { put("limit", it) }
        put("noDuplicates", noDuplicates)
        put("places", JSONArray(places.map { it.toJson() }))
        iconColor?.let { put("iconColor", it.key) }
    }

    companion object {
        fun fromJson(json: JSONObject): PlaceSection {
            val places = json.optJSONArray("places")
            return PlaceSection(
                id = json.optString("id").ifBlank { newId() },
                title = json.optString("title"),
                source = SectionSource.fromKey(json.optString("source")),
                limit = if (json.has("limit")) json.optInt("limit") else null,
                noDuplicates = json.optBoolean("noDuplicates"),
                places = places?.let { array -> (0 until array.length()).mapNotNull { Destination.fromJson(array.optJSONObject(it)) } }.orEmpty(),
                iconColor = json.optString("iconColor").ifBlank { null }?.let { IconColor.fromKey(it) },
            )
        }
    }
}

/** What a shortcut's place chooser shows at a time; swiped to the next one, or side by side on wide screens. */
data class PlacePage(
    val id: String = newId(),
    val title: String = "",
    val sections: List<PlaceSection> = emptyList(),
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("sections", JSONArray(sections.map { it.toJson() }))
    }

    companion object {
        fun fromJson(json: JSONObject): PlacePage {
            val sections = json.optJSONArray("sections")
            return PlacePage(
                id = json.optString("id").ifBlank { newId() },
                title = json.optString("title"),
                sections = sections?.let { array -> (0 until array.length()).map { PlaceSection.fromJson(array.getJSONObject(it)) } }.orEmpty(),
            )
        }

        fun listFromJson(array: JSONArray?): List<PlacePage> =
            array?.let { (0 until it.length()).map { i -> fromJson(it.getJSONObject(i)) } }.orEmpty()
    }
}

private fun newId(): String = UUID.randomUUID().toString()

/** The list with the item at [from] moved to [to], the others shifting to make room. */
fun <T> List<T>.moved(from: Int, to: Int): List<T> = toMutableList().apply { add(to, removeAt(from)) }

/** The section [sectionIndex] of the page [fromPage] moved to the end of the page [toPage]. */
fun List<PlacePage>.withSectionMoved(fromPage: Int, sectionIndex: Int, toPage: Int): List<PlacePage> {
    val section = this[fromPage].sections[sectionIndex]
    return mapIndexed { index, page ->
        when (index) {
            fromPage -> page.copy(sections = page.sections.filterIndexed { i, _ -> i != sectionIndex })
            toPage -> page.copy(sections = page.sections + section)
            else -> page
        }
    }
}

/** By link, those of the favorites that have one of their own, other than the usual pin. */
fun List<FavoriteItem>.customIcons(): Map<String, ShortcutIcon> =
    mapNotNull { item -> item.icon?.takeUnless { it.isDefault }?.let { item.url to it } }.toMap()

/** What the sections take their places from. */
data class PlaceSources(
    /** In the order of the Favorites screen. */
    val favorites: List<FavoriteItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val stats: List<DestinationStat> = emptyList(),
) {
    /** The icons that the user gave to the places in the favorites, by link: wherever a place is from, it shows its own. */
    val icons: Map<String, ShortcutIcon> get() = favorites.customIcons()

    companion object {
        /** All at the same time and off the main thread: a shortcut's window waits for them to show up. */
        suspend fun load(context: Context): PlaceSources = withContext(Dispatchers.Default) {
            val favorites = async {
                val repository = FavoritesRepository(context)
                sortFavorites(repository.favorites.first(), repository.sort.first())
            }
            val history = async { HistoryRepository(context).historyItems.first() }
            val stats = async {
                val repository = DestinationStatsRepository(context)
                repository.ensureSeeded()
                repository.stats.first()
            }
            PlaceSources(favorites.await(), history.await(), stats.await())
        }
    }
}

/** [source] and [iconColor]: for the icons of the places without one of their own. */
data class ShownSection(val title: String, val places: List<Destination>, val source: SectionSource, val iconColor: IconColor?)

data class ShownPage(
    val title: String,
    val sections: List<ShownSection>,
    /** Which one it is, from 1, of those that a page was split into (see [split]). */
    val part: Int = 1,
) {
    val isEmpty: Boolean get() = sections.all { it.places.isEmpty() }

    /**
     * The pages that it takes to show all of its places, when each one must pass [fits]: as many places as
     * possible in each, and at least one even if it doesn't fit. A section that goes on in the next page has its
     * title there too.
     */
    fun split(fits: (ShownPage) -> Boolean): List<ShownPage> {
        val parts = mutableListOf(copy(sections = emptyList()))
        for (section in sections) {
            // Those of this section in the last part
            var places = emptyList<Destination>()
            for (place in section.places) {
                val last = parts.last()
                val sectionsBefore = if (places.isEmpty()) last.sections else last.sections.dropLast(1)
                val longer = last.copy(sections = sectionsBefore + section.copy(places = places + place))
                if (last.isEmpty || fits(longer)) {
                    places = places + place
                    parts[parts.lastIndex] = longer
                } else {
                    places = listOf(place)
                    parts += copy(sections = listOf(section.copy(places = places)), part = parts.size + 1)
                }
            }
        }
        return parts
    }
}

/**
 * The places each section shows. With [noDuplicates] a place is shown only the first time, and the
 * sections after it show others in its place, up to their limit. The places in the favorites have
 * the name given them there.
 */
fun resolvePages(pages: List<PlacePage>, sources: PlaceSources, noDuplicates: Boolean): List<ShownPage> {
    val favoriteNames = sources.favorites.filter { it.title.isNotBlank() }.associate { it.url to it.title }
    fun place(url: String, title: String) = Destination(favoriteNames[url] ?: title, url)

    fun candidates(section: PlaceSection): List<Destination> = when (section.source) {
        SectionSource.CHOSEN -> section.places
        SectionSource.FAVORITES -> sources.favorites.map { place(it.url, it.title) }
        SectionSource.PINNED_FAVORITES -> sources.favorites.filter { it.pinned }.map { place(it.url, it.title) }
        SectionSource.RECENTLY_OPENED -> sources.stats.filter { it.lastOpenedAt > 0 }
            .sortedByDescending { it.lastOpenedAt }
            .map { place(it.url, it.title) }
        SectionSource.HISTORY -> sources.history.sortedByDescending { it.timestamp }.map { place(it.url, it.title) }
        SectionSource.MOST_USED -> sources.stats.filter { it.uses > 0 }
            .sortedWith(compareByDescending<DestinationStat> { it.uses }.thenByDescending { maxOf(it.lastOpenedAt, it.lastReceivedAt) })
            .map { place(it.url, it.title) }
    }.filter { MapsUtils.isLocationLink(it.url) }

    val shown = mutableSetOf<String>()
    return pages.map { page ->
        ShownPage(page.title, page.sections.map { section ->
            var places = candidates(section)
            if (section.noDuplicates || noDuplicates) places = places.distinctBy { it.url }
            if (noDuplicates) places = places.filter { it.url !in shown }
            section.limit?.let { places = places.take(it) }
            shown += places.map { it.url }
            ShownSection(section.title, places, section.source, section.iconColor)
        })
    }
}
