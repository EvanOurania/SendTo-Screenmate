package com.example.receiver

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteIconTest {

    private val home = "geo:45.46,9.19?q=45.46,9.19"
    private val web = "https://example.com"
    private val red = ShortcutIcon(symbol = ShortcutSymbol.HOME, color = IconColor.RED)

    @Test
    fun savedAndReadBack() {
        val withIcon = FavoriteItem("Casa", home, addedAt = 1, lastOpenedAt = 2, openCount = 3, pinned = true, pinOrder = 4, icon = red)
        for (item in listOf(withIcon, withIcon.copy(icon = null))) {
            assertEquals(item, FavoriteItem.fromJson(JSONObject(item.toJson().toString())))
        }
    }

    @Test
    fun savedBeforeTheIcons() {
        val item = FavoriteItem.fromJson(JSONObject().put("title", "Casa").put("url", home).put("addedAt", 1))
        assertNull(item.icon)
        assertEquals("The usual pin", ShortcutIcon(), item.shownIcon)
    }

    @Test
    fun aWebPageHasNoPinUnlessChosen() {
        val item = FavoriteItem("Un sito", web, addedAt = 1)
        assertEquals(ShortcutSymbol.EXPLORE, item.shownIcon.symbol)
        assertEquals(ShortcutIcon(), item.copy(icon = ShortcutIcon()).shownIcon)
    }

    @Test
    fun onlyTheIconsOfTheirOwnShowInThePlaceChooser() {
        val sources = PlaceSources(
            favorites = listOf(
                FavoriteItem("Casa", home, addedAt = 1, icon = red),
                FavoriteItem("Lavoro", "geo:1,1?q=1,1", addedAt = 2),
                FavoriteItem("Palestra", "geo:2,2?q=2,2", addedAt = 3, icon = ShortcutIcon()),
            )
        )
        assertEquals(mapOf(home to red), sources.icons)
    }
}
