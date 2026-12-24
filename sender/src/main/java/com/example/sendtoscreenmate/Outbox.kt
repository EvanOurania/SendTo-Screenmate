package com.example.sendtoscreenmate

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
import java.util.UUID
import java.util.concurrent.TimeUnit

/** A link on its way to the Receiver, kept until the Receiver confirms it. Times are the phone's, in milliseconds. */
data class OutboxItem(
    /** The same each time it's sent, so that the Receiver recognizes a link it already has. */
    val id: String,
    /** The [PairedReceiver] it's for. */
    val receiverId: String,
    val data: String,
    /** Empty if it has none. */
    val title: String,
    /** When the user sent it. */
    val createdAt: Long,
    /** From then on it's no longer sent again by itself: it waits for the user to retry or remove it. */
    val retryUntil: Long,
    /** When it last reached the ntfy server, 0 if it never did. */
    val publishedAt: Long = 0,
    /** The pairing it was sent with then (see [NtfyConfig.pairing]). */
    val publishedTo: String = "",
    /** ntfy's id for that message, which a receipt names. */
    val messageId: String = "",
    /** When the server deletes that message (after 12 hours on ntfy.sh). */
    val expiresAt: Long = 0,
) {
    val isPublished: Boolean get() = publishedAt > 0

    /** Not when the Receiver has been paired again since: it no longer listens where the link went, or can't read it. */
    fun isPublishedTo(pairing: String): Boolean = isPublished && publishedTo == pairing

    fun isRetried(now: Long): Boolean = now <= retryUntil

    /** The server has deleted it, so a Receiver that comes online doesn't get it anymore. */
    fun isExpired(now: Long): Boolean = isPublished && now >= expiresAt

    /**
     * Whether to send it again, so that the server always has it for when the Receiver comes online:
     * well before it expires, because Android may run [OutboxWorker] hours late.
     */
    fun isExpiring(now: Long): Boolean {
        val lifetime = expiresAt - publishedAt
        val renewAt = publishedAt + maxOf(lifetime - RENEW_BEFORE_EXPIRY_MS, lifetime / 2)
        // Before publishedAt: the phone's clock was set back, and says nothing about the server's
        return isPublished && now !in publishedAt until renewAt
    }

    /**
     * What the Receiver gets. "age" says how long ago the user sent it, for a link that arrives late:
     * a duration, because the clocks of the two devices may differ.
     */
    fun toPayload(now: Long): String = payload(ageSeconds = ((now - createdAt) / 1000).coerceAtLeast(0))

    /** The longest that [toPayload] can get: a link that fits when it's sent must fit when it's sent again. */
    fun toLongestPayload(): String = payload(ageSeconds = MAX_AGE_SECONDS)

    private fun payload(ageSeconds: Long): String = JSONObject().apply {
        put("url", data)
        put("title", title)
        put("id", id)
        put("age", ageSeconds.coerceAtMost(MAX_AGE_SECONDS))
    }.toString()

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("receiverId", receiverId)
        put("data", data)
        put("title", title)
        put("createdAt", createdAt)
        put("retryUntil", retryUntil)
        put("publishedAt", publishedAt)
        put("publishedTo", publishedTo)
        put("messageId", messageId)
        put("expiresAt", expiresAt)
    }

    companion object {
        private val RETRY_FOR_MS = TimeUnit.DAYS.toMillis(7)
        // More than the longest wait between two runs of OutboxWorker (5 hours)
        private val RENEW_BEFORE_EXPIRY_MS = TimeUnit.HOURS.toMillis(6)
        private const val MAX_AGE_SECONDS = 99_999_999L // About 3 years
        private const val ID_LENGTH = 16

        fun create(receiverId: String, data: String, title: String, now: Long) = OutboxItem(
            id = UUID.randomUUID().toString().replace("-", "").take(ID_LENGTH),
            receiverId = receiverId,
            data = data,
            title = title,
            createdAt = now,
            retryUntil = retryUntil(now),
        )

        fun retryUntil(now: Long): Long = now + RETRY_FOR_MS

        fun fromJson(json: JSONObject) = OutboxItem(
            id = json.optString("id"),
            // Saved when there was only one Receiver
            receiverId = json.optString("receiverId").ifEmpty { PairedReceiver.FIRST_ID },
            data = json.optString("data"),
            title = json.optString("title"),
            createdAt = json.optLong("createdAt"),
            retryUntil = json.optLong("retryUntil"),
            publishedAt = json.optLong("publishedAt"),
            publishedTo = json.optString("publishedTo"),
            messageId = json.optString("messageId"),
            expiresAt = json.optLong("expiresAt"),
        )
    }
}

// Left out of Android's backup (res/xml): on a new phone it would send old links again
private val Context.outboxDataStore: DataStore<Preferences> by preferencesDataStore(name = "outbox")

/** The links that the Receivers haven't confirmed yet, the oldest first. */
class OutboxRepository(private val dataStore: DataStore<Preferences>) {

    constructor(context: Context) : this(context.outboxDataStore)

    companion object {
        private val ITEMS_KEY = stringPreferencesKey("items")
    }

    val items: Flow<List<OutboxItem>> = dataStore.data.map { read(it) }

    suspend fun add(item: OutboxItem) = edit { it + item }

    /** Does nothing if the item has been removed in the meantime. */
    suspend fun update(item: OutboxItem) = edit { items -> items.map { if (it.id == item.id) item else it } }

    suspend fun remove(ids: Set<String>) = edit { items -> items.filterNot { it.id in ids } }

    /** All those for a Receiver that has been removed. */
    suspend fun removeAllFor(receiverId: String) = edit { items -> items.filterNot { it.receiverId == receiverId } }

    /** The user asked to try again: also the links given up on are sent again by themselves. */
    suspend fun extendRetries(now: Long) = edit { items -> items.map { it.copy(retryUntil = OutboxItem.retryUntil(now)) } }

    private suspend fun edit(transform: (List<OutboxItem>) -> List<OutboxItem>) {
        dataStore.edit { preferences ->
            val json = JSONArray()
            transform(read(preferences)).forEach { json.put(it.toJson()) }
            preferences[ITEMS_KEY] = json.toString()
        }
    }

    private fun read(preferences: Preferences): List<OutboxItem> {
        val json = JSONArray(preferences[ITEMS_KEY] ?: "[]")
        return (0 until json.length()).map { OutboxItem.fromJson(json.getJSONObject(it)) }
    }
}
