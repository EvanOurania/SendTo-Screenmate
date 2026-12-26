package com.example.receiver

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

private val Context.historyDataStore: DataStore<Preferences> by preferencesDataStore(name = "history_settings")

data class HistoryItem(
    val title: String,
    val url: String,
    val timestamp: Long,
    /** Blank if the place has none, null if it's still to be looked up (see [HistoryRepository.lookUpAddress]). */
    val address: String? = "",
)

/**
 * The entries with all the words of [query], in any order, in their title, address or link (also in the
 * address written inside a link). Uppercase letters and accents don't matter.
 */
fun searchHistory(items: List<HistoryItem>, query: String): List<HistoryItem> {
    val words = simplified(query).split(' ').filter { it.isNotEmpty() }
    if (words.isEmpty()) return items
    return items.filter { item ->
        // As it is too: a link pasted to look for it is encoded
        val text = simplified("${item.title} ${item.address.orEmpty()} ${item.url} ${MapsUtils.decode(item.url)}")
        words.all { it in text }
    }
}

private val ACCENTS = Regex("\\p{Mn}+")

private fun simplified(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()

class HistoryRepository(val context: Context) {
    companion object {
        val HISTORY_KEY = stringPreferencesKey("history_items")
        private const val MAX_HISTORY = 300

        // AUTO-FIX: ntfy sends seconds, but Date() expects milliseconds.
        // If the timestamp is too small (less than year 2286 in seconds), it's likely seconds.
        private fun toMillis(timestamp: Long): Long = if (timestamp in 1..9999999999L) timestamp * 1000 else timestamp

        private fun titleOf(entry: JSONObject): String = IncomingMessage.withoutGenericTitle(entry.optString("title"))

        /** Only the address of a short link is saved, since it has to be looked up: other links have it in them. */
        private fun addressOf(entry: JSONObject): String? {
            val url = entry.optString("url")
            return when {
                entry.has("address") -> entry.optString("address")
                MapsUtils.isShortLink(url) -> null
                else -> MapsUtils.extractAddress(url, titleOf(entry)).orEmpty()
            }
        }
    }

    val historyItems: Flow<List<HistoryItem>> = context.historyDataStore.data
        .map { preferences ->
            val jsonString = preferences[HISTORY_KEY] ?: "[]"
            val jsonArray = JSONArray(jsonString)
            val items = mutableListOf<HistoryItem>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                items.add(HistoryItem(
                    titleOf(obj),
                    obj.optString("url"),
                    toMillis(obj.optLong("timestamp")),
                    addressOf(obj)
                ))
            }
            items.sortedByDescending { it.timestamp }
        }

    /** False if it's in the history already. */
    suspend fun addHistoryItem(title: String, url: String, timestamp: Long = System.currentTimeMillis()): Boolean {
        var isAdded = false
        context.historyDataStore.edit { preferences ->
            val jsonString = preferences[HISTORY_KEY] ?: "[]"
            val jsonArray = JSONArray(jsonString)
            
            // Check for exact duplicate (same URL and same timestamp)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.optString("url") == url && obj.optLong("timestamp") == timestamp) {
                    return@edit
                }
            }
            
            val newItem = JSONObject().apply {
                put("title", title)
                put("url", url)
                put("timestamp", timestamp)
            }
            
            // Prepend new item
            val newList = JSONArray()
            newList.put(newItem)
            for (i in 0 until jsonArray.length()) {
                if (i >= MAX_HISTORY - 1) break
                newList.put(jsonArray.get(i))
            }
            
            preferences[HISTORY_KEY] = newList.toString()
            isAdded = true
        }
        return isAdded
    }

    /**
     * Asks Google Maps for the address of the entries with the short link [url], and saves it with them.
     * Without an answer (e.g. offline) it's still to be looked up.
     */
    suspend fun lookUpAddress(url: String) {
        if (!MapsUtils.isShortLink(url)) return
        val fullUrl = MapsUtils.expandShortLinkOrNull(url) ?: return
        context.historyDataStore.edit { preferences ->
            val jsonArray = JSONArray(preferences[HISTORY_KEY] ?: "[]")
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                if (obj.optString("url") == url) {
                    obj.put("address", MapsUtils.extractAddress(fullUrl, titleOf(obj)).orEmpty())
                }
            }
            preferences[HISTORY_KEY] = jsonArray.toString()
        }
    }

    suspend fun removeHistoryItem(item: HistoryItem) {
        context.historyDataStore.edit { preferences ->
            val jsonArray = JSONArray(preferences[HISTORY_KEY] ?: "[]")
            val newList = JSONArray()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                // The same link at the same time is never added twice
                val isItem = obj.optString("url") == item.url && toMillis(obj.optLong("timestamp")) == item.timestamp
                if (!isItem) newList.put(obj)
            }
            preferences[HISTORY_KEY] = newList.toString()
        }
    }

    /** Puts back an entry deleted by mistake, in its place by time (the newest entries come first). */
    suspend fun restoreHistoryItem(item: HistoryItem) {
        context.historyDataStore.edit { preferences ->
            val jsonArray = JSONArray(preferences[HISTORY_KEY] ?: "[]")
            val restored = JSONObject().apply {
                put("title", item.title)
                put("url", item.url)
                put("timestamp", item.timestamp)
                if (item.address != null) put("address", item.address)
            }
            val newList = JSONArray()
            var isPlaced = false
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val timestamp = toMillis(obj.optLong("timestamp"))
                if (obj.optString("url") == item.url && timestamp == item.timestamp) return@edit // Still there
                if (!isPlaced && timestamp < item.timestamp) {
                    newList.put(restored)
                    isPlaced = true
                }
                newList.put(obj)
            }
            if (!isPlaced) newList.put(restored)
            preferences[HISTORY_KEY] = newList.toString()
        }
    }

    suspend fun clearHistory() {
        context.historyDataStore.edit { preferences ->
            preferences[HISTORY_KEY] = "[]"
        }
    }
}
