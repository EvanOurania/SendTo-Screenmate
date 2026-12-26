package com.example.receiver

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigatorSettingsTest {

    private val settings = NavigatorSettings(
        delaySeconds = 3,
        isChooserCompact = false,
        mapsApps = setOf(ReceiverRepository.APP_MAPS, "org.example.added"),
        mapsDefaultApp = "org.example.added",
        geoApps = setOf(ReceiverRepository.APP_WAZE, ReceiverRepository.APP_COPY),
        geoDefaultApp = ReceiverRepository.APP_WAZE,
        wazeStartNavigation = false,
        wazeRouteFirstStop = true,
    )

    @Test
    fun eachKindOfPlaceHasItsApps() {
        assertEquals(
            AutoOpenSettings("org.example.added", 3, setOf(ReceiverRepository.APP_MAPS, "org.example.added"), true, false),
            settings.forUrl("https://www.google.com/maps/place/Milano")
        )
        assertEquals(
            AutoOpenSettings(ReceiverRepository.APP_WAZE, 3, setOf(ReceiverRepository.APP_WAZE, ReceiverRepository.APP_COPY), true, false),
            settings.forUrl("geo:0,0?q=Via%20Roma%201")
        )
    }

    @Test
    fun aRemovedAppIsNeitherShownNorTheDefault() {
        val without = settings.withoutApp("org.example.added")
        assertEquals(setOf(ReceiverRepository.APP_MAPS), without.mapsApps)
        assertEquals(ReceiverRepository.APP_NONE, without.mapsDefaultApp)
        assertEquals("The other kind is unchanged", settings.geoApps, without.geoApps)
        assertEquals(settings.geoDefaultApp, without.geoDefaultApp)
    }

    @Test
    fun savedAndReadBack() {
        assertEquals(settings, NavigatorSettings.fromJson(JSONObject(settings.toJson().toString())))
        assertEquals("Empty sets stay empty", settings.copy(geoApps = emptySet()), NavigatorSettings.fromJson(settings.copy(geoApps = emptySet()).toJson()))
    }

    @Test
    fun missingValuesGetTheDefaults() {
        assertEquals(NavigatorSettings(), NavigatorSettings.fromJson(JSONObject()))
        assertEquals(null, NavigatorSettings.fromJson(null))
    }

    @Test
    fun theChooserStartsCompactOnlyWithACountdown() {
        val url = "geo:0,0?q=Via%20Roma%201"
        assertTrue("By default", NavigatorSettings().forUrl(url).startsCompact)
        assertFalse(NavigatorSettings(isChooserCompact = false).forUrl(url).startsCompact)
        assertFalse(NavigatorSettings(delaySeconds = 0).forUrl(url).startsCompact)
        assertFalse(NavigatorSettings(geoDefaultApp = ReceiverRepository.APP_NONE).forUrl(url).startsCompact)
    }
}
