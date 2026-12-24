package com.example.receiver

/** What the listener is doing, for the bar in the settings (see [NtfyListenerService.status]). */
sealed interface ListenerStatus {
    data object Stopped : ListenerStatus

    data object Connecting : ListenerStatus

    data object Connected : ListenerStatus

    /** Connected, but the last link was encrypted with another key: the Sender has to be paired again. */
    data object WrongKey : ListenerStatus

    /** No network, or the server can't be reached. It connects again by itself. */
    data object ConnectionLost : ListenerStatus

    /** The server refused the connection. It's tried again by itself. */
    data class ServerError(val code: Int) : ListenerStatus

    data object NoTopic : ListenerStatus

    data object InvalidTopic : ListenerStatus
}

/**
 * How long to wait before connecting again: longer each time, to save battery and not to burden the
 * server, until a connection lasts. Also a server that accepts the connection and closes it right away
 * makes the wait longer.
 */
class ReconnectBackoff {
    private var nextDelayMs = INITIAL_DELAY_MS

    /** [connectedForMs]: how long the connection just ended lasted, 0 if there was none. */
    fun delayAfter(connectedForMs: Long): Long {
        if (connectedForMs >= STABLE_CONNECTION_MS) nextDelayMs = INITIAL_DELAY_MS
        return nextDelayMs.also { nextDelayMs = (it * 2).coerceAtMost(MAX_DELAY_MS) }
    }

    companion object {
        const val INITIAL_DELAY_MS = 5_000L
        const val MAX_DELAY_MS = 60_000L
        const val STABLE_CONNECTION_MS = 60_000L
    }
}
