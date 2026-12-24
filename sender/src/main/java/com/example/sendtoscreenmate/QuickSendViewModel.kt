package com.example.sendtoscreenmate

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * What [QuickSendActivity] is sending. It outlives the activity, which Android makes again e.g. when a
 * phone is unfolded or its language changes: the link must not be sent twice for that.
 */
class QuickSendViewModel(application: Application, private val savedState: SavedStateHandle) : AndroidViewModel(application) {
    private val repository = WebhookRepository(application)
    private var message: PreparedMessage? = null
    private var sending: Job? = null

    /** The Receivers to choose from, while the user has to; null: nothing to choose. */
    var choices by mutableStateOf<List<PairedReceiver>?>(null)
        private set
    var isSending by mutableStateOf(false)
        private set
    var statusText by mutableIntStateOf(R.string.sending_progress)
        private set
    /** Once the message has left, the user can close the popup instead of waiting for the confirmation. */
    var isPublished by mutableStateOf(false)
        private set

    private val _result = MutableStateFlow<SendResult?>(null)
    val result: StateFlow<SendResult?> = _result.asStateFlow()

    /** False when there's nothing to begin with: the activity has only been made again. */
    val isStarted: Boolean get() = message != null

    /**
     * Android had closed the app after the link was sent, or put in the outbox, and is now showing the
     * popup again: [OutboxWorker] takes care of the rest.
     */
    val wasSentBefore: Boolean get() = !isStarted && savedState.get<Boolean>(SENT_KEY) == true

    /** Sends [message], after asking for the Receiver if there's more than one. */
    fun start(message: PreparedMessage) {
        this.message = message
        // Another link shared while one is being sent: that one is in the outbox already, only the wait ends
        sending?.cancel()
        isSending = false
        viewModelScope.launch {
            val receivers = repository.sendTargets.first().receivers
            if (receivers.size > 1 && repository.serviceType.first() == WebhookRepository.SERVICE_NTFY) {
                choices = receivers
            } else {
                send(message, receiverId = null)
            }
        }
    }

    fun choose(receiver: PairedReceiver) {
        val message = message ?: return
        if (choices == null) return // Tapped twice
        choices = null
        send(message, receiver.id)
    }

    /** [receiverId]: null when there was nothing to choose. */
    private fun send(message: PreparedMessage, receiverId: String?) {
        savedState[SENT_KEY] = true
        isSending = true
        isPublished = false
        statusText = R.string.sending_progress
        sending = viewModelScope.launch {
            if (receiverId != null) repository.saveLastUsedReceiver(receiverId)
            _result.value = MessageSender.send(getApplication(), message.data, message.title, receiverId, onPublished = {
                statusText = R.string.waiting_confirmation
                isPublished = true
            })
        }
    }

    private companion object {
        const val SENT_KEY = "isSent"
    }
}
