package com.example.receiver

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class FavoriteAddressTest {

    private val mall = FavoriteItem("Centro Commerciale Globo", "https://maps.app.goo.gl/abc", addedAt = 1)
    private val found = mall.copy(foundAddress = "Centro Commerciale Globo, Via Italia, 197, 20874 Busnago MB")

    @Test
    fun aShortLinkHasTheOneLookedUp() {
        assertEquals("Still to be looked up", null, mall.address)
        assertEquals("Via Italia, 197, 20874 Busnago MB", found.address)
        assertEquals("Looked up, but there's none", "", mall.copy(foundAddress = "").address)
    }

    @Test
    fun staysWholeWhenTheFavoriteIsRenamed() {
        assertEquals("Centro Commerciale Globo, Via Italia, 197, 20874 Busnago MB", found.copy(title = "CC Globo").address)
        // Its first title was part of the address
        val home = mall.copy(title = "Via Dante, 215", foundAddress = "Via Dante, 215, 20863 Concorezzo MB")
        assertEquals("20863 Concorezzo MB", home.address)
        assertEquals("Via Dante, 215, 20863 Concorezzo MB", home.copy(title = "Casa").address)
    }

    @Test
    fun otherLinksHaveItInThem() {
        assertEquals("Via Roma 1, Milano", FavoriteItem("Casa", "geo:0,0?q=Via%20Roma%201%2C%20Milano", addedAt = 1).address)
        assertEquals("", FavoriteItem("Un sito", "https://example.com", addedAt = 1).address)
    }

    @Test
    fun savedAndReadBack() {
        for (item in listOf(mall, found, mall.copy(foundAddress = ""))) {
            assertEquals(item, FavoriteItem.fromJson(JSONObject(item.toJson().toString())))
        }
    }
}
