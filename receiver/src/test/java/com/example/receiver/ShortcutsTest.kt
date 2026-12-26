package com.example.receiver

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShortcutsTest {

    @Test
    fun savedAndReadBack() {
        val shortcuts = listOf(
            HomeShortcut("a", "Casa", Destination("Via Roma 1", "geo:0,0?q=Via%20Roma%201"), createdAt = 5),
            HomeShortcut("b", "", null, createdAt = 7),
            HomeShortcut(
                "c", "Ufficio", Destination("Ufficio", "https://maps.app.goo.gl/abc"),
                navigator = NavigatorSettings(
                    delaySeconds = 7,
                    mapsApps = setOf(ReceiverRepository.APP_MAPS),
                    mapsDefaultApp = ReceiverRepository.APP_NONE,
                    geoApps = emptySet(),
                    geoDefaultApp = "org.example.navigator",
                    wazeStartNavigation = false,
                    wazeRouteFirstStop = true,
                ),
                createdAt = 9
            ),
        )
        assertEquals(shortcuts, HomeShortcut.listFromJson(HomeShortcut.listToJson(shortcuts)))
    }

    @Test
    fun missingValuesGetTheDefaults() {
        val json = JSONArray().put(JSONObject().put("id", "a").put("name", "Casa")).toString()
        val shortcut = HomeShortcut.listFromJson(json).single()
        assertNull(shortcut.destination)
        assertNull("Opens with the app's settings", shortcut.navigator)
        assertFalse("Saved before the option was there", shortcut.compactPlaces)
        assertFalse("Saved before the option was there", shortcut.noScrolling)
    }

    @Test
    fun entriesWithoutIdAreSkipped() {
        val json = JSONArray().put(JSONObject().put("name", "No id")).toString()
        assertTrue(HomeShortcut.listFromJson(json).isEmpty())
        assertTrue(HomeShortcut.listFromJson(null).isEmpty())
    }

    @Test
    fun opensAsTheSettingsSayOrAsItsOwn() {
        val appSettings = NavigatorSettings(delaySeconds = 5, mapsDefaultApp = ReceiverRepository.APP_WAZE)
        val own = NavigatorSettings(delaySeconds = 8, mapsDefaultApp = ReceiverRepository.APP_MAPS)
        val shortcut = HomeShortcut("a", "Casa", null)
        assertEquals("Also the delay", appSettings, shortcut.navigatorSettings(appSettings))
        assertEquals(own, shortcut.copy(navigator = own).navigatorSettings(appSettings))
    }

    @Test
    fun theDelaySavedApartGoesToItsOwnSettings() {
        val own = NavigatorSettings(delaySeconds = 5).toJson()
        val json = JSONArray()
            .put(JSONObject().put("id", "a").put("delaySeconds", 0).put("navigator", own))
            .put(JSONObject().put("id", "b").put("delaySeconds", 0))
            .toString()
        val (withOwn, asSettings) = HomeShortcut.listFromJson(json)
        assertEquals(0, withOwn.navigator?.delaySeconds)
        assertNull("The settings' delay, as their apps", asSettings.navigator)
    }
}
