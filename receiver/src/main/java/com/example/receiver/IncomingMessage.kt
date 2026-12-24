package com.example.receiver

import org.json.JSONObject

/** How a received link is opened automatically. */
enum class OpenAction {
    /** Straight into the chosen navigator, without the chooser (auto-open delay 0). */
    NAVIGATOR,
    /** Through ChooserActivity and its countdown. */
    CHOOSER,
    /** With the default app for the link (e.g. the browser for a web page). */
    DEFAULT_APP,
}

/**
 * A decrypted message from the Sender: JSON {"url": ..., "title": ..., "id": ..., "age": ...} or just a
 * link or text. Senders up to v1.6.0 don't give the last two.
 */
data class IncomingMessage(
    /** The link (or text) that was sent. */
    val targetUrl: String,
    /** The title sent with it (e.g. the place name), possibly empty. */
    val displayTitle: String,
    /** Title for history and notification: [displayTitle], or the place name found in the link. */
    val refinedTitle: String,
    val isMapsLink: Boolean,
    /** The http(s) link to give to the navigators. */
    val rawMapsUrl: String,
    /** The link to open (and to reopen from the notification). */
    val finalUrl: String,
    /** The same when the Sender sends the link again, because it got no confirmation. Null from an older Sender. */
    val id: String? = null,
    /** How long before this message the user sent the link: more than 0 if it couldn't leave or arrive then. */
    val ageSeconds: Long = 0,
) {
    /** Locations go to the navigator; other links (e.g. web pages) open with their default app. */
    val isLocation: Boolean get() = isMapsLink || finalUrl.startsWith("geo:")

    /** When the user sent it, given when the ntfy server got it (0 if unknown), both by the server's clock. */
    fun sentTime(serverTime: Long): Long = if (serverTime > 0) (serverTime - ageSeconds).coerceAtLeast(1) else 0

    fun openAction(autoOpenDelay: Int, preferredApp: String): OpenAction = when {
        !isLocation -> OpenAction.DEFAULT_APP
        autoOpenDelay == 0 && preferredApp != ReceiverRepository.APP_NONE -> OpenAction.NAVIGATOR
        else -> OpenAction.CHOOSER
    }

    companion object {
        private val HTTP_LINK = Regex("https?://[^\\s\\n\\r]+")
        // It goes back to the Sender in a header of the receipt
        private val ID_FORMAT = Regex("^[A-Za-z0-9]{1,64}$")
        // What Senders up to v1.6.0 call, in English, what they find no name for
        private val GENERIC_TITLES = setOf("location", "position", "link", "text message")

        /** [title], or blank if it's only a word for any link: [untitledLabel] says it in the device's language. */
        fun withoutGenericTitle(title: String): String = if (title.trim().lowercase() in GENERIC_TITLES) "" else title

        /** Null when the message has no link or text in it. */
        fun parse(decryptedMessage: String): IncomingMessage? {
            var targetUrl = decryptedMessage
            var displayTitle = ""
            var id: String? = null
            var ageSeconds = 0L
            val messageToParse = decryptedMessage.trim()
            if (messageToParse.startsWith("{") && messageToParse.endsWith("}")) {
                try {
                    val msgJson = JSONObject(messageToParse)
                    targetUrl = msgJson.optString("url")
                    displayTitle = withoutGenericTitle(msgJson.optString("title"))
                    id = msgJson.optString("id").takeIf { ID_FORMAT.matches(it) }
                    ageSeconds = msgJson.optLong("age").coerceAtLeast(0)
                } catch (_: Exception) {
                    // Not JSON after all: keep the whole text
                }
            }
            if (targetUrl.isBlank()) return null

            // Without a title, try to extract it from the URL
            val refinedTitle = displayTitle.ifBlank { MapsUtils.extractPlaceName(targetUrl).orEmpty() }

            // Detect a Google Maps link anywhere in the message, and the cleanest URL for the navigators
            val rawMapsUrl = when {
                targetUrl.contains("http") -> targetUrl
                decryptedMessage.contains("http") -> HTTP_LINK.find(decryptedMessage)?.value ?: targetUrl
                else -> targetUrl
            }

            return IncomingMessage(
                targetUrl = targetUrl,
                displayTitle = displayTitle,
                refinedTitle = refinedTitle,
                isMapsLink = MapsUtils.isGoogleMapsLink(decryptedMessage),
                rawMapsUrl = rawMapsUrl,
                finalUrl = MapsUtils.getGenericMapsUri(targetUrl),
                id = id,
                ageSeconds = ageSeconds,
            )
        }

        /**
         * Whether a message sent at [messageTime] is at most [maxAgeSeconds] old, compared with the
         * latest [serverTime] seen (both from the ntfy server's clock, so the device clock doesn't matter).
         */
        fun isRecent(messageTime: Long, serverTime: Long, maxAgeSeconds: Long): Boolean =
            messageTime <= 0 || serverTime - messageTime <= maxAgeSeconds
    }
}
