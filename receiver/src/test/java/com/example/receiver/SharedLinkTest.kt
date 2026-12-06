package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SharedLinkTest {

    @Test
    fun googleMapsPlaceShare() {
        val shared = "Colosseo\nPiazza del Colosseo, 1, 00184 Roma RM\nhttps://maps.app.goo.gl/abc123"
        assertEquals(SharedLink("Colosseo", "https://maps.app.goo.gl/abc123"), SharedLink.parse(shared))
    }

    @Test
    fun titleSeparators() {
        assertEquals("Colosseo", SharedLink.parse("Colosseo · Roma https://maps.app.goo.gl/abc")?.title)
        assertEquals("Colosseo", SharedLink.parse("Colosseo - Roma https://maps.app.goo.gl/abc")?.title)
    }

    @Test
    fun subjectWins() {
        assertEquals(
            SharedLink("Page title", "https://example.com/page"),
            SharedLink.parse("Look at this https://example.com/page", subject = "Page title"),
        )
    }

    @Test
    fun placeNameInTheLink() {
        assertEquals(
            "Colosseo",
            SharedLink.parse("https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z")?.title,
        )
    }

    @Test
    fun noTitle() {
        assertEquals(SharedLink("", "https://example.com"), SharedLink.parse("  https://example.com  "))
        assertEquals("", SharedLink.parse("https://maps.app.goo.gl/abc")?.title)
    }

    @Test
    fun geoLinks() {
        assertEquals(
            SharedLink("Colosseo", "geo:0,0?q=41.89,12.49(Colosseo)"),
            SharedLink.parse("geo:0,0?q=41.89,12.49(Colosseo)"),
        )
        assertEquals("Via Roma 1, Milano", SharedLink.parse("geo:0,0?q=Via%20Roma%201%2C%20Milano")?.title)
        assertEquals("", SharedLink.parse("geo:41.89,12.49")?.title)
    }

    @Test
    fun textWithoutLink() {
        assertEquals(SharedLink("", "Buy milk"), SharedLink.parse("Buy milk"))
        assertEquals(SharedLink("Shopping", "Buy milk"), SharedLink.parse("Buy milk", subject = "Shopping"))
    }

    @Test
    fun emptyText() {
        assertNull(SharedLink.parse(""))
        assertNull(SharedLink.parse("  \n "))
    }
}
