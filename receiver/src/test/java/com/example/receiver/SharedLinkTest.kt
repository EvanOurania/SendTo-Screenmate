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

    @Test
    fun typedPlaces() {
        assertEquals(SharedLink("Via Roma 1, Milano", "geo:0,0?q=Via%20Roma%201%2C%20Milano"), SharedLink.fromTyped(" Via Roma 1, Milano "))
        assertEquals(SharedLink("Casa", "geo:45.46,9.19?q=45.46,9.19"), SharedLink.fromTyped("45.46, 9.19", name = " Casa "))
        assertEquals(
            "Pasted from Google Maps: the name only, without the address",
            SharedLink("Colosseo", "https://maps.app.goo.gl/abc"),
            SharedLink.fromTyped("Colosseo\nPiazza del Colosseo, 1\nhttps://maps.app.goo.gl/abc"),
        )
    }

    @Test
    fun typedWebPageIsNotAnAddress() {
        assertEquals(SharedLink("Example", "https://example.com/a"), SharedLink.fromTyped("https://example.com/a", name = "Example"))
        assertEquals("Named after itself", SharedLink("https://example.com", "https://example.com"), SharedLink.fromTyped("https://example.com"))
    }

    @Test
    fun whatToTypeForALink() {
        assertEquals("Via Roma 1, Milano", SharedLink.typedText("geo:0,0?q=Via%20Roma%201%2C%20Milano"))
        assertEquals("45.46,9.19", SharedLink.typedText("geo:45.46,9.19?q=45.46,9.19"))
        for (url in listOf("https://maps.app.goo.gl/abc", "https://example.com", "geo:45.46,9.19?q=Casa", "geo:45.46,9.19")) {
            assertEquals(url, SharedLink.typedText(url))
        }
    }

    @Test
    fun editedWithoutChangingTheAddress() {
        for (url in listOf("geo:0,0?q=Via+Roma+1", "geo:45.46,9.19?q=45.46,9.19", "geo:45.46,9.19?q=Casa", "https://maps.app.goo.gl/abc", "Un testo")) {
            assertEquals(SharedLink("Casa", url), SharedLink.fromTyped(SharedLink.typedText(url), name = "Casa", originalUrl = url))
        }
    }

    @Test
    fun editedAddress() {
        assertEquals(
            SharedLink("Casa", "geo:45.46,9.19?q=45.46,9.19"),
            SharedLink.fromTyped("45.46, 9.19", name = "Casa", originalUrl = "geo:0,0?q=Via%20Roma%201"),
        )
        assertEquals(
            SharedLink("Casa", "https://maps.app.goo.gl/abc"),
            SharedLink.fromTyped("https://maps.app.goo.gl/abc", name = "Casa", originalUrl = "geo:0,0?q=Via%20Roma%201"),
        )
    }

    @Test
    fun nothingTyped() {
        assertNull(SharedLink.fromTyped("  ", name = "Casa"))
    }
}
