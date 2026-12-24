package com.example.sendtoscreenmate

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Where a Receiver listens, as set when pairing (see [PairedReceiver.toConfig]). */
data class NtfyConfig(
    /** Which links in the outbox are for it. */
    val receiverId: String,
    val serverUrl: String,
    val topic: String,
    /** Null: encryption is turned off. */
    val secretKey: String?,
    /**
     * The Receiver recognizes a link sent again and confirms also those it gets late. It's known
     * from its receipts: an older one (up to v1.6.0) would open the same link twice, so it's never sent again.
     */
    val receiverKnowsIds: Boolean,
) {
    /**
     * Tells apart the links sent with this pairing from those sent with an earlier one of the same
     * Receiver. Of the key only a hash: that's enough, and the key itself isn't kept twice.
     */
    val pairing: String get() = "$serverUrl/$topic#${secretKey.hashCode()}"
}

/**
 * Sends links to one Receiver through ntfy, and again until it confirms them: they're kept in the
 * [outbox] for that. [onReceiverKnowsIds]: see [NtfyConfig.receiverKnowsIds].
 */
class NtfyDelivery(
    private val config: NtfyConfig,
    private val outbox: OutboxRepository,
    private val onReceiverKnowsIds: suspend () -> Unit,
    private val receiptTimeoutMs: Long = RECEIPT_TIMEOUT_MS,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** The Receiver's answer: which message it got, and the id of the link in it (not up to v1.6.0). */
    private class Receipt(val messageId: String, val itemId: String) {
        fun confirms(item: OutboxItem) =
            (messageId.isNotEmpty() && messageId == item.messageId) || (itemId.isNotEmpty() && itemId == item.id)
    }

    private val receiptUrl = "${config.serverUrl}/${config.topic}$RECEIPT_TOPIC_SUFFIX/json"
    private var receiverKnowsIds = config.receiverKnowsIds
    // Gives up on the receipt stream when nothing arrives for this long
    private val receiptClient = client.newBuilder().readTimeout(receiptTimeoutMs, TimeUnit.MILLISECONDS).build()

    /** Whether the link is short enough for ntfy, now and each time it's sent again. */
    fun fits(item: OutboxItem): Boolean = encode(item.toLongestPayload()).toByteArray().size <= NTFY_MAX_MESSAGE_BYTES

    /**
     * Sends [item], which is in the outbox, and waits for the Receiver to confirm it. [onPublished] runs
     * as soon as it has left, before that wait.
     */
    suspend fun send(item: OutboxItem, onPublished: suspend () -> Unit = {}): SendResult = withContext(Dispatchers.IO) {
        // Listen for the Receiver's receipt *before* publishing: ntfy.sh stores messages a second
        // or two after receiving them, so a receipt sent before we listen would be neither
        // delivered to us live nor found among the stored ones yet
        val stream = openReceiptStream()
        try {
            val published = publish(item) ?: return@withContext SendResult.QUEUED
            onPublished()

            val receipt = stream?.let { awaitReceipt(it, published) } ?: run {
                // Couldn't listen: give the Receiver time to answer, then look among the stored receipts
                if (stream == null) delay(receiptTimeoutMs)
                fetchStoredReceipts()?.firstOrNull { it.confirms(published) }
            }
            if (receipt == null) return@withContext SendResult.NOT_CONFIRMED
            handleReceipts(listOf(receipt), listOf(published))
            SendResult.DELIVERED
        } finally {
            stream?.close()
        }
    }

    /**
     * Drops the links confirmed in the meantime, sends those that never left (or that left with an
     * earlier pairing) and sends again those the server is about to delete. True when there's nothing
     * more to retry. [inFlight]: gives the ids of the links that [send] is taking care of right now.
     */
    suspend fun deliverPending(inFlight: () -> Set<String> = { emptySet() }): Boolean = withContext(Dispatchers.IO) {
        // Before and after reading the outbox: [send] may start or end in the meantime
        val inFlightBefore = inFlight()
        val items = outbox.items.first()
        val skipped = inFlightBefore + inFlight()
        val (published, unpublished) = items
            .filter { isRetriedHere(it) && it.id !in skipped }
            .partition { it.isPublishedTo(config.pairing) }

        // Null: the server can't be reached, so nothing is known about them
        val unconfirmed = dropConfirmed(published).orEmpty()
        if (!receiverKnowsIds) {
            // With an older Receiver this is all that can be done: it may have got them, without saying so
            outbox.remove(unconfirmed.filter { it.isExpired(now()) }.map { it.id }.toSet())
        }

        val due = unpublished + if (receiverKnowsIds) unconfirmed.filter { it.isExpiring(now()) } else emptyList()
        val sentNow = mutableListOf<OutboxItem>()
        for (item in due.sortedBy { it.createdAt }) {
            sentNow += publish(item) ?: break // The others would fail too
        }
        if (sentNow.isNotEmpty()) {
            delay(receiptTimeoutMs) // For the Receiver to answer, if it's online
            dropConfirmed(sentNow)
        }
        outbox.items.first().none { isRetriedHere(it) }
    }

    /** Only the links for this Receiver: the others have a delivery of their own. */
    private fun isRetriedHere(item: OutboxItem): Boolean = item.receiverId == config.receiverId && item.isRetried(now())

    /** Removes the ones of [items] with a receipt from the outbox, and returns the others. Null if it couldn't check. */
    private suspend fun dropConfirmed(items: List<OutboxItem>): List<OutboxItem>? {
        if (items.isEmpty()) return items
        val receipts = fetchStoredReceipts() ?: return null
        val confirmedIds = handleReceipts(receipts, items)
        return items.filterNot { it.id in confirmedIds }
    }

    /** Returns the ids of the confirmed [items]. Not cancelled when the user closes the app: a receipt comes once. */
    private suspend fun handleReceipts(receipts: List<Receipt>, items: List<OutboxItem>): Set<String> =
        withContext(NonCancellable) {
            if (!receiverKnowsIds && receipts.any { it.itemId.isNotEmpty() }) {
                receiverKnowsIds = true
                onReceiverKnowsIds()
            }
            val confirmedIds = items.filter { item -> receipts.any { it.confirms(item) } }.map { it.id }.toSet()
            if (confirmedIds.isNotEmpty()) outbox.remove(confirmedIds)
            confirmedIds
        }

    /** Encrypted, unless encryption is turned off. */
    private fun encode(payload: String): String = config.secretKey?.let { CryptoManager.encrypt(payload, it) } ?: payload

    /** Hands [item] to the server and notes it in the outbox, as one step. Null if it didn't leave. */
    private suspend fun publish(item: OutboxItem): OutboxItem? = withContext(NonCancellable) {
        val answer = try {
            val request = Request.Builder()
                .url("${config.serverUrl}/${config.topic}")
                .post(encode(item.toPayload(now())).toRequestBody("text/plain".toMediaType()))
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) JSONObject(response.body.string()) else null
            }
        } catch (_: Exception) {
            null
        } ?: return@withContext null

        val publishedAt = now()
        // Missing if the server doesn't keep messages
        val lifetimeSeconds = (answer.optLong("expires") - answer.optLong("time")).coerceAtLeast(0)
        item.copy(
            publishedAt = publishedAt,
            publishedTo = config.pairing,
            messageId = answer.optString("id"),
            expiresAt = publishedAt + lifetimeSeconds * 1000,
        ).also { outbox.update(it) }
    }

    /** Subscribes to the receipt topic and waits until the server confirms it ("open" event), or null. */
    private fun openReceiptStream(): Response? {
        val response = try {
            receiptClient.newCall(Request.Builder().url(receiptUrl).build()).execute()
        } catch (_: Exception) {
            return null
        }
        return try {
            if (response.isSuccessful && response.body.source().readUtf8Line() != null) response else null
        } catch (_: Exception) {
            null
        } ?: run {
            response.close()
            null
        }
    }

    /** Reads the receipt stream until the one for [item] arrives; null when nothing arrives in time. */
    private fun awaitReceipt(stream: Response, item: OutboxItem): Receipt? = try {
        val source = stream.body.source()
        generateSequence { source.readUtf8Line() }.mapNotNull { parseReceipt(it) }.firstOrNull { it.confirms(item) }
    } catch (_: Exception) {
        null // Read timeout: no receipt within receiptTimeoutMs
    }

    /** The receipts the server still has, or null if it can't be reached. */
    private fun fetchStoredReceipts(): List<Receipt>? = try {
        client.newCall(Request.Builder().url("$receiptUrl?poll=1&since=all").build()).execute().use { response ->
            if (response.isSuccessful) response.body.string().lines().mapNotNull { parseReceipt(it) } else null
        }
    } catch (_: Exception) {
        null
    }

    /** Null for ntfy's other events (e.g. keepalive). */
    private fun parseReceipt(line: String): Receipt? = try {
        val event = JSONObject(line)
        if (event.optString("event") == "message") Receipt(event.optString("message"), event.optString("title")) else null
    } catch (_: Exception) {
        null
    }

    companion object {
        // ntfy turns longer messages into file attachments, which the Receiver can't read. Encryption and
        // non-ASCII characters (accents, emoji) make a message bigger than its number of characters.
        private const val NTFY_MAX_MESSAGE_BYTES = 4096

        // The Receiver publishes a receipt for each message on "<topic>_ack": the message's id, with the
        // link's id as the title. Must match NtfyListenerService.sendDeliveryReceipt in the Receiver.
        private const val RECEIPT_TOPIC_SUFFIX = "_ack"
        const val RECEIPT_TIMEOUT_MS = 10_000L

        private val client = OkHttpClient()
    }
}
