package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchFavoritesTest {

    private val cafe = FavoriteItem(
        "Caffè della Città", "https://maps.app.goo.gl/abc", addedAt = 3,
        foundAddress = "Caffè della Città, Piazza Saffi, 5, 47121 Forlì FC"
    )
    private val home = FavoriteItem("Casa", "geo:0,0?q=Via%20Roma%201%2C%20Forl%C3%AC", addedAt = 2, pinned = true)
    private val news = FavoriteItem("Notizie", "https://example.com/news", addedAt = 1)
    private val items = listOf(home, cafe, news)

    @Test
    fun inTheNameTheAddressAndTheLink() {
        assertEquals(listOf(cafe), searchFavorites(items, "citta CAFFE"))
        assertEquals("The address looked up", listOf(cafe), searchFavorites(items, "piazza saffi"))
        assertEquals("The one written in the link", listOf(home), searchFavorites(items, "via roma"))
        assertEquals(listOf(news), searchFavorites(items, "example.com"))
        assertEquals(emptyList<FavoriteItem>(), searchFavorites(items, "caffe roma"))
    }

    @Test
    fun anAddressStillToBeLookedUp() {
        assertEquals(emptyList<FavoriteItem>(), searchFavorites(listOf(cafe.copy(foundAddress = null)), "null"))
    }

    @Test
    fun theyStayInTheirOrder() {
        assertEquals("The pinned one first", listOf(home, cafe), searchFavorites(items, "forli"))
        assertEquals(items, searchFavorites(items, "  "))
    }
}
