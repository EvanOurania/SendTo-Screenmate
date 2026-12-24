package com.example.sendtoscreenmate

import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** Outcome of a send attempt, with the message to show to the user. */
enum class SendResult(
    @StringRes val messageRes: Int,
    private val isLongMessage: Boolean = false,
    /** The user has nothing more to do: the message left, or will by itself. */
    val isAccepted: Boolean = false,
) {
    /** Sent through MacroDroid, which cannot confirm delivery. */
    SENT(R.string.sent_ntfy, isAccepted = true),
    /** The Receiver confirmed it got the message. */
    DELIVERED(R.string.delivered, isAccepted = true),
    /** Sent, but the Receiver didn't confirm in time (off or offline): [OutboxWorker] sends it again if needed. */
    NOT_CONFIRMED(R.string.not_confirmed, isLongMessage = true, isAccepted = true),
    /** The server couldn't be reached (e.g. no network): [OutboxWorker] sends it as soon as it can. */
    QUEUED(R.string.queued, isLongMessage = true, isAccepted = true),
    /** MacroDroid only: it isn't sent again. */
    FAILED(R.string.error_ntfy),
    TOO_LONG(R.string.char_limit_exceeded, isLongMessage = true),
    MISSING_KEY(R.string.missing_key_error, isLongMessage = true),
    INVALID_TOPIC(R.string.invalid_topic_error, isLongMessage = true);

    fun showToast(context: Context) {
        Toast.makeText(context, messageRes, if (isLongMessage) Toast.LENGTH_LONG else Toast.LENGTH_SHORT).show()
    }
}

/** Sends links and text to the Receivers, shared by MainActivity, QuickSendActivity and [OutboxWorker]. */
object MessageSender {
    private const val MAX_PAYLOAD_LENGTH = 3000
    // Longer than sending and waiting for the confirmation usually take
    private const val FIRST_CHECK_DELAY_MINUTES = 1L

    private val client = OkHttpClient()

    private val _inFlight = MutableStateFlow(emptySet<String>())
    /** The ids of the links in the outbox that [send] is taking care of, so [OutboxWorker] leaves them alone. */
    val inFlight: StateFlow<Set<String>> = _inFlight.asStateFlow()

    /**
     * Sends [data] with its [title] through the service chosen in the settings (ntfy or MacroDroid).
     * With ntfy it goes to the Receiver [receiverId], or to the last one used when it's null, and then
     * waits for it to confirm; [onPublished] runs as soon as the message has left, before that wait.
     * Until it's confirmed the message stays in the outbox, also if the app is closed in the meantime.
     */
    suspend fun send(
        context: Context,
        data: String,
        title: String,
        receiverId: String?,
        onPublished: () -> Unit = {},
    ): SendResult {
        val repository = WebhookRepository(context)
        val length = JSONObject().put("url", data).put("title", title).toString().length
        if (length > MAX_PAYLOAD_LENGTH) return SendResult.TOO_LONG

        return if (repository.serviceType.first() == WebhookRepository.SERVICE_MACRODROID) {
            sendToMacroDroid(repository.webhookUrl.first(), data)
        } else {
            sendToNtfy(context.applicationContext, repository, data, title, receiverId, onPublished)
        }
    }

    private suspend fun sendToMacroDroid(webhookUrl: String, text: String): SendResult = withContext(Dispatchers.IO) {
        try {
            val url = webhookUrl.toHttpUrlOrNull()?.newBuilder()?.addQueryParameter("value", text)?.build()
                ?: return@withContext SendResult.FAILED
            val request = Request.Builder().url(url).get().build()
            val success = client.newCall(request).execute().use { it.isSuccessful }
            if (success) SendResult.SENT else SendResult.FAILED
        } catch (_: Exception) {
            SendResult.FAILED
        }
    }

    private suspend fun sendToNtfy(
        context: Context,
        repository: WebhookRepository,
        data: String,
        title: String,
        receiverId: String?,
        onPublished: () -> Unit,
    ): SendResult {
        val receiver = repository.sendTargets.first().let { targets ->
            if (receiverId == null) targets.lastUsed else targets.receivers.firstOrNull { it.id == receiverId }
        } ?: return SendResult.INVALID_TOPIC // Removed since it was chosen
        if (receiver.isKeyMissing) return SendResult.MISSING_KEY
        val config = receiver.toConfig() ?: return SendResult.INVALID_TOPIC

        val outbox = OutboxRepository(context)
        val delivery = createDelivery(config, repository, outbox)
        val item = OutboxItem.create(receiver.id, data, title, System.currentTimeMillis())
        if (!delivery.fits(item)) return SendResult.TOO_LONG

        _inFlight.update { it + item.id }
        try {
            outbox.add(item)
            // Planned before sending: from here on the app may be closed at any time
            OutboxWorker.schedule(context, FIRST_CHECK_DELAY_MINUTES)
            val result = delivery.send(item, onPublished = { withContext(Dispatchers.Main) { onPublished() } })
            if (result == SendResult.QUEUED) OutboxWorker.schedule(context) // As soon as there's a network
            return result
        } finally {
            _inFlight.update { it - item.id }
        }
    }

    /** Called by [OutboxWorker]. True when there's nothing more to retry. */
    suspend fun deliverPending(context: Context): Boolean =
        deliverPending(WebhookRepository(context), OutboxRepository(context))

    /**
     * One Receiver at a time, each with its own links: one whose server can't be reached doesn't hold
     * back those of the others.
     */
    suspend fun deliverPending(
        repository: WebhookRepository,
        outbox: OutboxRepository,
        receiptTimeoutMs: Long = NtfyDelivery.RECEIPT_TIMEOUT_MS,
    ): Boolean {
        val now = System.currentTimeMillis()
        val waitingIds = outbox.items.first().filter { it.isRetried(now) }.map { it.receiverId }.toSet()
        var isAllDone = true
        for (receiver in repository.receivers.first().filter { it.id in waitingIds }) {
            val isDone = receiver.toConfig()
                ?.let { config -> createDelivery(config, repository, outbox, receiptTimeoutMs).deliverPending { inFlight.value } }
                ?: false // Not paired (anymore): its links wait for the new pairing
            if (!isDone) isAllDone = false
        }
        return isAllDone
    }

    /** Its links still waiting go with it, since they'd have nowhere to go. */
    suspend fun removeReceiver(repository: WebhookRepository, outbox: OutboxRepository, id: String) {
        // Both, also if the user leaves the screen in the meantime
        withContext(NonCancellable) {
            outbox.removeAllFor(id)
            repository.removeReceiver(id)
        }
    }

    private fun createDelivery(
        config: NtfyConfig,
        repository: WebhookRepository,
        outbox: OutboxRepository,
        receiptTimeoutMs: Long = NtfyDelivery.RECEIPT_TIMEOUT_MS,
    ) = NtfyDelivery(
        config,
        outbox,
        onReceiverKnowsIds = { repository.updateReceiver(config.receiverId) { it.copy(topicWithIds = config.topic) } },
        receiptTimeoutMs = receiptTimeoutMs,
    )
}
