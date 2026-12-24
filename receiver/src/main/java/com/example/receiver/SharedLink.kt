package com.example.receiver

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * A link to save in the favorites. Shared with the Receiver from another app ([parse]), it's the same link
 * and title the history would get if it had been shared with the Sender instead (see the Sender's
 * ShareParser). It can also be typed ([fromTyped]).
 */
data class SharedLink(val title: String, val url: String) {
    companion object {
        private val LINK = Regex("(https?://|geo:)\\S+")
        private val GEO_SEARCH = Regex("geo:([^?]*)\\?q=([^&#]*)")
        private val GEO_QUERY = Regex("[?&]q=([^&#]*)")
        private val GEO_LABEL = Regex("\\(([^)]+)\\)")

        /**
         * The first link (http, https or geo) in [text], or else the whole text. Its title is [subject]
         * (some apps give one, e.g. a web page's title), else the text before the link (e.g. the place
         * name in a Google Maps share), else the place name in the link, else blank. Null for an empty text.
         */
        fun parse(text: String, subject: String = ""): SharedLink? {
            val trimmed = text.trim()
            if (trimmed.isEmpty()) return null
            val url = if (trimmed.startsWith("geo:", ignoreCase = true)) trimmed else LINK.find(trimmed)?.value
            if (url == null) return SharedLink(subject.trim(), trimmed)

            val title = subject.trim()
                .ifEmpty { trimmed.substringBefore(url).split("\n", "·", " - ").first().trim() }
                .ifEmpty { if (url.startsWith("geo:", ignoreCase = true)) geoLabel(url) else MapsUtils.extractPlaceName(url).orEmpty() }
            return SharedLink(title, url)
        }

        /**
         * What was typed for a favorite: some text with a link in it (see [parse]), or else coordinates or
         * an address (see [MapsUtils.destinationFromText]). Its title is [name], else the one found with
         * it, else the link itself. Null for an empty text. [originalUrl]: the link of the favorite being
         * edited, which stays exactly as it is when its text (see [typedText]) isn't changed.
         */
        fun fromTyped(text: String, name: String = "", originalUrl: String? = null): SharedLink? {
            // Some text saved from a share, neither a link nor a place: it stays a text
            val wasText = originalUrl != null && !LINK.containsMatchIn(originalUrl)
            val found = if (wasText || LINK.containsMatchIn(text)) parse(text)
            else MapsUtils.destinationFromText(text)?.let { SharedLink(it.title, it.url) }
            return found?.let {
                val url = if (originalUrl != null && text == typedText(originalUrl)) originalUrl else it.url
                SharedLink(name.trim().ifEmpty { it.title }.ifEmpty { it.url }, url)
            }
        }

        /** What to type for [url]: for an address or coordinates, only those, without the link made of them. */
        fun typedText(url: String): String {
            val (point, query) = GEO_SEARCH.matchEntire(url)?.destructured ?: return url
            val text = decode(query).trim()
            return if (text.isNotEmpty() && (point == "0,0" || point == text)) text else url
        }

        /** The label in brackets of a geo: link, else its q= parameter (an address), or blank. */
        private fun geoLabel(geoUri: String): String {
            val query = GEO_QUERY.find(geoUri)?.groupValues?.get(1)?.let { decode(it) }
            return (GEO_LABEL.find(query ?: decode(geoUri))?.groupValues?.get(1) ?: query.orEmpty()).trim()
        }

        private fun decode(text: String): String = try {
            URLDecoder.decode(text, StandardCharsets.UTF_8.name())
        } catch (_: Exception) {
            text
        }
    }
}
