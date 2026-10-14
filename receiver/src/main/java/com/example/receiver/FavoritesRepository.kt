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

/** A link saved from the history. A link is in the favorites only once. */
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
)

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

    /** False if the link is in the favorites already. */
    suspend fun add(title: String, url: String): Boolean {
        var isAdded = false
        edit { items ->
            if (items.any { it.url == url }) {
                items
            } else {
                isAdded = true
                items + FavoriteItem(title, url, addedAt = System.currentTimeMillis())
            }
        }
        return isAdded
    }

    suspend fun remove(item: FavoriteItem) = edit { items -> items.filterNot { it.url == item.url } }

    /** Puts back a favorite deleted by mistake, as it was. */
    suspend fun restore(item: FavoriteItem) = edit { items -> if (items.any { it.url == item.url }) items else items + item }

    suspend fun rename(url: String, title: String) = edit { items ->
        items.map { if (it.url == url) it.copy(title = title) else it }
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
            preferences[FAVORITES_KEY] = JSONArray(items.map { toJson(it) }).toString()
        }
    }

    private fun read(preferences: Preferences): List<FavoriteItem> {
        val jsonArray = JSONArray(preferences[FAVORITES_KEY] ?: "[]")
        return (0 until jsonArray.length()).map { i ->
            val obj = jsonArray.getJSONObject(i)
            FavoriteItem(
                title = obj.optString("title"),
                url = obj.optString("url"),
                addedAt = obj.optLong("addedAt"),
                lastOpenedAt = obj.optLong("lastOpenedAt"),
                openCount = obj.optInt("openCount"),
                pinned = obj.optBoolean("pinned"),
                pinOrder = obj.optInt("pinOrder"),
            )
        }
    }

    private fun toJson(item: FavoriteItem) = JSONObject().apply {
        put("title", item.title)
        put("url", item.url)
        put("addedAt", item.addedAt)
        put("lastOpenedAt", item.lastOpenedAt)
        put("openCount", item.openCount)
        put("pinned", item.pinned)
        put("pinOrder", item.pinOrder)
    }
}
