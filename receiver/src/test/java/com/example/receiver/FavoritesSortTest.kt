package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Test

class FavoritesSortTest {

    private val colosseo = FavoriteItem("Colosseo", "a", addedAt = 300, lastOpenedAt = 0, openCount = 0)
    private val arena = FavoriteItem("Arena di Verona", "b", addedAt = 100, lastOpenedAt = 2000, openCount = 3)
    private val duomo = FavoriteItem("Duomo", "c", addedAt = 200, lastOpenedAt = 1000, openCount = 3)
    private val elba = FavoriteItem("Élba", "d", addedAt = 50, lastOpenedAt = 3000, openCount = 1)

    private fun titles(items: List<FavoriteItem>) = items.map { it.title }

    @Test
    fun testSortOthers() {
        val items = listOf(colosseo, arena, duomo, elba)
        // Accented letters with their base letter, not after Z
        assertEquals(listOf("Arena di Verona", "Colosseo", "Duomo", "Élba"), titles(sortFavorites(items, FavoritesSort.ALPHABETICAL)))
        assertEquals(listOf("Colosseo", "Duomo", "Arena di Verona", "Élba"), titles(sortFavorites(items, FavoritesSort.ADDED)))
        // Never opened last
        assertEquals(listOf("Élba", "Arena di Verona", "Duomo", "Colosseo"), titles(sortFavorites(items, FavoritesSort.OPENED)))
        // The same count: the last opened first
        assertEquals(listOf("Arena di Verona", "Duomo", "Élba", "Colosseo"), titles(sortFavorites(items, FavoritesSort.OPEN_COUNT)))
    }

    @Test
    fun testPinnedComeFirstInTheirOrder() {
        val items = listOf(
            colosseo,
            elba.copy(pinned = true, pinOrder = 1),
            arena,
            duomo.copy(pinned = true, pinOrder = 0),
        )
        for (sort in FavoritesSort.entries) {
            assertEquals(listOf("Duomo", "Élba"), titles(sortFavorites(items, sort)).take(2))
        }
        assertEquals(listOf("Duomo", "Élba", "Arena di Verona", "Colosseo"), titles(sortFavorites(items, FavoritesSort.ALPHABETICAL)))
    }

    @Test
    fun testUnknownSortKey() {
        assertEquals(FavoritesSort.ADDED, FavoritesSort.fromKey(null))
        assertEquals(FavoritesSort.ADDED, FavoritesSort.fromKey("something else"))
        assertEquals(FavoritesSort.OPEN_COUNT, FavoritesSort.fromKey("open_count"))
    }
}
