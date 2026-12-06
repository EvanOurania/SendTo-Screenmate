package com.example.receiver

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * A link shared with the Receiver from another app, to save in the favorites: the same link and title
 * the history would get if it had been shared with the Sender instead (see the Sender's ShareParser).
 */
data class SharedLink(val title: String, val url: String) {
    companion object {
        private val LINK = Regex("(https?://|geo:)\\S+")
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
