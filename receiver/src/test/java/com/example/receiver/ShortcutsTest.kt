package com.example.receiver

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutsTest {

    @Test
    fun savedAndReadBack() {
        val shortcuts = listOf(
            HomeShortcut("a", "Casa", Destination("Via Roma 1", "geo:0,0?q=Via%20Roma%201"), navigateRightAway = false, createdAt = 5),
            HomeShortcut("b", "", null, createdAt = 7),
        )
        assertEquals(shortcuts, HomeShortcut.listFromJson(HomeShortcut.listToJson(shortcuts)))
    }

    @Test
    fun missingValuesGetTheDefaults() {
        val json = JSONArray().put(JSONObject().put("id", "a").put("name", "Casa")).toString()
        val shortcut = HomeShortcut.listFromJson(json).single()
        assertTrue("Navigates right away, as the shortcuts made from the favorites did", shortcut.navigateRightAway)
        assertNull(shortcut.destination)
    }

    @Test
    fun entriesWithoutIdAreSkipped() {
        val json = JSONArray().put(JSONObject().put("name", "No id")).toString()
        assertTrue(HomeShortcut.listFromJson(json).isEmpty())
        assertTrue(HomeShortcut.listFromJson(null).isEmpty())
    }
}
