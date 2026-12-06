package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DestinationStatsTest {

    private val place = "https://maps.app.goo.gl/abc"

    @Test
    fun openedByItselfAsItArrivedCountsOnce() {
        val stats = emptyList<DestinationStat>()
            .withReceived(place, "Colosseo", time = 100)
            .withOpen(place, "Colosseo", time = 101, countsAsUse = false)
            .single()
        assertEquals(1, stats.uses)
        assertEquals(100, stats.lastReceivedAt)
        assertEquals(101, stats.lastOpenedAt)
    }

    @Test
    fun openedByHandCountsEachTime() {
        val stats = emptyList<DestinationStat>()
            .withReceived(place, "Colosseo", time = 100)
            .withOpen(place, "Colosseo", time = 200, countsAsUse = true)
            .withOpen(place, "Colosseo", time = 300, countsAsUse = true)
            .single()
        assertEquals(3, stats.uses)
        assertEquals(300, stats.lastOpenedAt)
    }

    @Test
    fun aBlankTitleKeepsTheOldOne() {
        val stats = emptyList<DestinationStat>()
            .withReceived(place, "Colosseo", time = 100)
            .withOpen(place, "", time = 200, countsAsUse = true)
            .single()
        assertEquals("Colosseo", stats.title)
    }

    @Test
    fun mostRecentlyUsedFirst() {
        val stats = emptyList<DestinationStat>()
            .withReceived("geo:0,0?q=A", "A", time = 100)
            .withReceived("geo:0,0?q=B", "B", time = 200)
            .withOpen("geo:0,0?q=A", "A", time = 300, countsAsUse = true)
        assertEquals(listOf("A", "B"), stats.map { it.title })
    }

    @Test
    fun seededFromTheHistoryAndTheFavorites() {
        val history = listOf(
            HistoryItem("Colosseo new name", place, timestamp = 300),
            HistoryItem("Colosseo", place, timestamp = 100),
            HistoryItem("A web page", "https://example.com", timestamp = 200),
        )
        val favorites = listOf(FavoriteItem("Colosseo", place, addedAt = 50, lastOpenedAt = 400, openCount = 2))
        val stats = seedStats(history, favorites)
        assertEquals("Only places", 1, stats.size)
        val colosseo = stats.single()
        assertEquals("Received twice, opened twice from the favorites", 4, colosseo.uses)
        assertEquals(300, colosseo.lastReceivedAt)
        assertEquals(400, colosseo.lastOpenedAt)
    }

    @Test
    fun nothingToSeed() {
        assertTrue(seedStats(emptyList(), emptyList()).isEmpty())
    }
}
