package com.example.receiver

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.statsDataStore: DataStore<Preferences> by preferencesDataStore(name = "destination_stats")

/**
 * How a place was used, for the shortcuts' "Recently opened" and "Most used" groups. Kept apart from
 * the history, which holds only what was received and can be cleared.
 */
data class DestinationStat(
    val url: String,
    val title: String,
    /** When it was last opened in a navigation app, 0 if never. */
    val lastOpenedAt: Long = 0,
    /** When it last arrived from the Sender, 0 if never. */
    val lastReceivedAt: Long = 0,
    /** Times received plus times opened: opened by itself as it arrived, it counts once. */
    val uses: Int = 0,
)

// At most this many places, the ones used least recently are forgotten
private const val MAX_STATS = 300

/** [countsAsUse]: false when it opened by itself as it arrived, already counted by [withReceived]. */
fun List<DestinationStat>.withOpen(url: String, title: String, time: Long, countsAsUse: Boolean): List<DestinationStat> =
    update(url, title) { it.copy(lastOpenedAt = time, uses = it.uses + if (countsAsUse) 1 else 0) }

fun List<DestinationStat>.withReceived(url: String, title: String, time: Long): List<DestinationStat> =
    update(url, title) { it.copy(lastReceivedAt = maxOf(it.lastReceivedAt, time), uses = it.uses + 1) }

private fun List<DestinationStat>.update(url: String, title: String, change: (DestinationStat) -> DestinationStat): List<DestinationStat> {
    val old = firstOrNull { it.url == url } ?: DestinationStat(url, title)
    // The newest name, unless it has none
    val updated = change(old).copy(title = title.ifBlank { old.title })
    return (listOf(updated) + filterNot { it.url == url })
        .sortedByDescending { maxOf(it.lastOpenedAt, it.lastReceivedAt) }
        .take(MAX_STATS)
}

/**
 * The counts before they were kept: each time a place is in the history is a time it was received,
 * and the favorites count the times they were opened from there.
 */
fun seedStats(history: List<HistoryItem>, favorites: List<FavoriteItem>): List<DestinationStat> {
    var stats = emptyList<DestinationStat>()
    // Oldest first, so that the newest name stays
    for (item in history.filter { MapsUtils.isLocationLink(it.url) }.sortedBy { it.timestamp }) {
        stats = stats.withReceived(item.url, item.title, item.timestamp)
    }
    for (favorite in favorites.filter { MapsUtils.isLocationLink(it.url) && it.openCount > 0 }) {
        stats = stats.update(favorite.url, favorite.title) {
            it.copy(lastOpenedAt = maxOf(it.lastOpenedAt, favorite.lastOpenedAt), uses = it.uses + favorite.openCount)
        }
    }
    return stats
}

class DestinationStatsRepository(private val context: Context) {

    companion object {
        private val STATS_KEY = stringPreferencesKey("stat_items")
        private val SEEDED_KEY = booleanPreferencesKey("seeded")

        private fun read(preferences: Preferences): List<DestinationStat> {
            val array = JSONArray(preferences[STATS_KEY] ?: "[]")
            return (0 until array.length()).map { i ->
                val obj = array.getJSONObject(i)
                DestinationStat(
                    url = obj.optString("url"),
                    title = IncomingMessage.withoutGenericTitle(obj.optString("title")),
                    lastOpenedAt = obj.optLong("lastOpenedAt"),
                    lastReceivedAt = obj.optLong("lastReceivedAt"),
                    uses = obj.optInt("uses"),
                )
            }
        }

        private fun write(preferences: MutablePreferences, stats: List<DestinationStat>) {
            preferences[STATS_KEY] = JSONArray(stats.map {
                JSONObject()
                    .put("url", it.url)
                    .put("title", it.title)
                    .put("lastOpenedAt", it.lastOpenedAt)
                    .put("lastReceivedAt", it.lastReceivedAt)
                    .put("uses", it.uses)
            }).toString()
        }
    }

    val stats: Flow<List<DestinationStat>> = context.statsDataStore.data.map { read(it) }

    /** [fromReceived]: it opened by itself, or from the chooser that showed up, as it arrived. */
    suspend fun recordOpen(url: String, title: String, fromReceived: Boolean) {
        if (!MapsUtils.isLocationLink(url)) return
        edit { it.withOpen(url, title, System.currentTimeMillis(), countsAsUse = !fromReceived) }
    }

    suspend fun recordReceived(url: String, title: String, time: Long) {
        if (!MapsUtils.isLocationLink(url)) return
        edit { it.withReceived(url, title, time) }
    }

    /** Before the stats are first used: from the history and the favorites there are already. */
    suspend fun ensureSeeded() {
        if (context.statsDataStore.data.first()[SEEDED_KEY] != true) edit { it }
    }

    private suspend fun edit(transform: (List<DestinationStat>) -> List<DestinationStat>) {
        context.statsDataStore.edit { preferences ->
            val stats = if (preferences[SEEDED_KEY] == true) {
                read(preferences)
            } else {
                preferences[SEEDED_KEY] = true
                seedStats(HistoryRepository(context).historyItems.first(), FavoritesRepository(context).favorites.first())
            }
            write(preferences, transform(stats))
        }
    }
}
