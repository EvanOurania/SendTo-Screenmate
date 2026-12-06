package com.example.receiver

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutIconTest {

    @Test
    fun savedAndReadBack() {
        val icons = listOf(
            ShortcutIcon(type = IconType.SYMBOL, symbol = ShortcutSymbol.RESTAURANT, color = IconColor.RED),
            ShortcutIcon(type = IconType.LETTERS, letters = "🏠A", color = IconColor.YELLOW),
            ShortcutIcon(type = IconType.PHOTO, symbol = ShortcutSymbol.HOME, letters = "C", photo = "a.jpg"),
        )
        for (icon in icons) {
            val shortcut = HomeShortcut("a", "Casa", Destination("Casa", "geo:0,0?q=1"), icon = icon, createdAt = 1)
            assertEquals(listOf(shortcut), HomeShortcut.listFromJson(HomeShortcut.listToJson(listOf(shortcut))))
        }
        val withoutIcon = HomeShortcut("a", "Casa", Destination("Casa", "geo:0,0?q=1"), createdAt = 1)
        assertEquals(listOf(withoutIcon), HomeShortcut.listFromJson(HomeShortcut.listToJson(listOf(withoutIcon))))
    }

    @Test
    fun unknownValuesReadAsTheDefaults() {
        val icon = ShortcutIcon.fromJson(JSONObject().put("type", "x").put("symbol", "y").put("color", "z"))
        assertEquals(ShortcutIcon(), icon)
        assertNull(ShortcutIcon.fromJson(null))
    }

    @Test
    fun theDefaultLook() {
        assertTrue(ShortcutIcon().isDefault)
        assertTrue("What the other kinds keep doesn't matter", ShortcutIcon(letters = "AB", photo = "a.jpg").isDefault)
        assertFalse(ShortcutIcon(color = IconColor.BLUE).isDefault)
        assertFalse(ShortcutIcon(symbol = ShortcutSymbol.HOME).isDefault)
        assertFalse(ShortcutIcon(type = IconType.LETTERS, letters = "A").isDefault)
    }

    @Test
    fun completeWithWhatItShows() {
        assertTrue(ShortcutIcon().isComplete)
        assertFalse(ShortcutIcon(type = IconType.LETTERS, letters = " ").isComplete)
        assertTrue(ShortcutIcon(type = IconType.LETTERS, letters = "A").isComplete)
        assertFalse(ShortcutIcon(type = IconType.PHOTO).isComplete)
        assertTrue(ShortcutIcon(type = IconType.PHOTO, photo = "a.jpg").isComplete)
    }

    @Test
    fun lettersAreLimitedAsTheyAreSeen() {
        assertEquals("CASA", ShortcutIcon.limitLetters("CASA MIA"))
        assertEquals("AB", ShortcutIcon.limitLetters("AB"))
        assertEquals("", ShortcutIcon.limitLetters(""))
        // Each of these emoji is two chars
        assertEquals("😀😀😀😀", ShortcutIcon.limitLetters("😀😀😀😀😀"))
        assertEquals("🏠", ShortcutIcon.limitLetters("🏠 Casa", max = 1))
    }

    @Test
    fun theSymbolsHaveDifferentKeys() {
        assertEquals(ShortcutSymbol.entries.size, ShortcutSymbol.entries.map { it.key }.toSet().size)
        assertTrue(ShortcutSymbol.entries.all { it.pathData.startsWith("M") })
    }
}
