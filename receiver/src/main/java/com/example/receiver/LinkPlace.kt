package com.example.receiver

/**
 * What the link [url], typed or pasted for a favorite, says of its place: its [name], blank if there's none,
 * and where it is.
 */
data class LinkPlace(
    val url: String,
    val name: String,
    /** See [FavoriteItem.foundAddress]: blank if it has none, null if Google Maps didn't answer (e.g. offline). */
    val nameAndAddress: String?,
) {
    /** To show next to the [title], as [FavoriteItem.address]. Blank if it has none, null if it isn't known. */
    fun address(title: String): String? = when {
        !MapsUtils.isShortLink(url) -> MapsUtils.extractAddress(url, title).orEmpty()
        nameAndAddress == null -> null
        else -> MapsUtils.addressBesideTitle(nameAndAddress, title).orEmpty()
    }

    companion object {
        /**
         * The place of the link in [text] (see [SharedLink.fromTyped]). A name written with the link comes
         * before the one in it. For a short link it asks Google Maps. Null without a link: an address or
         * coordinates are all there is to know.
         */
        suspend fun find(text: String): LinkPlace? {
            val url = linkIn(text) ?: return null
            return of(text, url, MapsUtils.expandShortLinkOrNull(url))
        }

        /** [fullUrl]: what [url] leads to, null if it isn't known. */
        fun of(text: String, url: String, fullUrl: String?): LinkPlace {
            // A geo: link has its own title in it: a label, or else its address
            val hasTitle = url.startsWith("geo:", ignoreCase = true) || text.substringBefore(url).isNotBlank()
            val title = if (hasTitle) SharedLink.parse(text)?.title.orEmpty() else ""
            return LinkPlace(
                url = url,
                name = title.ifEmpty { fullUrl?.let { MapsUtils.extractName(it) }.orEmpty() },
                nameAndAddress = fullUrl?.let { MapsUtils.extractNameAndAddress(it).orEmpty() },
            )
        }

        /** The one looked up when [favorite], with a short link, was saved. Null if it wasn't. */
        fun of(favorite: FavoriteItem): LinkPlace? = favorite.foundAddress?.let {
            LinkPlace(favorite.url, name = MapsUtils.nameWithoutAddress(it), nameAndAddress = it)
        }

        /** The link in [text], null if it has none. */
        fun linkIn(text: String): String? = SharedLink.fromTyped(text)?.url?.takeIf { it in text }
    }
}
