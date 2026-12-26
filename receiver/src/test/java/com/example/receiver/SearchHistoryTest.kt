package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class SearchHistoryTest {

    private val cafe = HistoryItem("Caffè della Città", "https://maps.app.goo.gl/abc", 3)
    private val address = HistoryItem("", "geo:0,0?q=Via%20Roma%201%2C%20Forl%C3%AC", 2)
    private val news = HistoryItem("Notizie 100%", "https://example.com/100%", 1)
    private val items = listOf(cafe, address, news)

    @Test
    fun uppercaseLettersAndAccentsDontMatter() {
        assertEquals(listOf(cafe), searchHistory(items, "caffe CITTA"))
        assertEquals(listOf(cafe), searchHistory(items, "città"))
    }

    @Test
    fun allTheWordsInAnyOrder() {
        assertEquals(listOf(cafe), searchHistory(items, "citta caffe"))
        assertEquals(emptyList<HistoryItem>(), searchHistory(items, "caffe roma"))
    }

    @Test
    fun alsoInTheLinkAndInTheAddressWrittenInIt() {
        assertEquals(listOf(address), searchHistory(items, "via roma 1, forli"))
        assertEquals(listOf(address), searchHistory(items, "Via%20Roma"))
        assertEquals(listOf(news), searchHistory(items, "example.com"))
        assertEquals("A % that encodes nothing", listOf(news), searchHistory(items, "100%"))
    }

    @Test
    fun alsoInTheAddressLookedUp() {
        val lookedUp = cafe.copy(address = "Piazza Saffi, 5, 47121 Forlì FC")
        assertEquals(listOf(lookedUp, address), searchHistory(listOf(lookedUp, address, news), "forli"))
        // Still to be looked up
        assertEquals(emptyList<HistoryItem>(), searchHistory(listOf(cafe.copy(address = null)), "null"))
    }

    @Test
    fun anEmptySearchShowsAll() {
        assertEquals(items, searchHistory(items, "  "))
    }
}
