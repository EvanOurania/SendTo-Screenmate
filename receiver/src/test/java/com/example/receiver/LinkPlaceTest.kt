package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LinkPlaceTest {

    private val short = "https://maps.app.goo.gl/abc"
    private val full = "https://www.google.com/maps/place/Colosseo,+Piazza+del+Colosseo,+1,+00184+Roma+RM/data=!4m2"
    private val whole = "Colosseo, Piazza del Colosseo, 1, 00184 Roma RM"

    @Test
    fun nameAndAddressOfALink() {
        assertEquals(LinkPlace(short, "Colosseo", whole), LinkPlace.of(short, short, full))
        assertEquals(LinkPlace(full, "Colosseo", whole), LinkPlace.of(full, full, full))
    }

    @Test
    fun aNameWrittenWithTheLinkComesFirst() {
        val shared = "Anfiteatro Flavio\nPiazza del Colosseo, 1\n$short"
        assertEquals(LinkPlace(short, "Anfiteatro Flavio", whole), LinkPlace.of(shared, short, full))
        assertEquals("No answer", LinkPlace(short, "Anfiteatro Flavio", null), LinkPlace.of(shared, short, null))
    }

    @Test
    fun aGeoLinkHasALabelOrAnAddress() {
        val labelled = "geo:0,0?q=Via%20Roma%201(Casa)"
        assertEquals(LinkPlace(labelled, "Casa", "Via Roma 1"), LinkPlace.of(labelled, labelled, labelled))
        val address = "geo:0,0?q=Via%20Roma%201"
        assertEquals(LinkPlace(address, "Via Roma 1", "Via Roma 1"), LinkPlace.of(address, address, address))
    }

    @Test
    fun nothingKnown() {
        assertEquals("No answer", LinkPlace(short, "", null), LinkPlace.of(short, short, null))
        assertEquals("The link leads nowhere", LinkPlace(short, "", ""), LinkPlace.of(short, short, short))
        val web = "https://example.com/a"
        assertEquals("A web page", LinkPlace(web, "", ""), LinkPlace.of(web, web, web))
    }

    @Test
    fun ofASavedFavorite() {
        val favorite = FavoriteItem("Anfiteatro", short, addedAt = 1)
        assertNull("Still to be looked up", LinkPlace.of(favorite))
        assertEquals(LinkPlace(short, "Colosseo", whole), LinkPlace.of(favorite.copy(foundAddress = whole)))
    }

    @Test
    fun addressNextToATitle() {
        val place = LinkPlace(short, "Colosseo", whole)
        for (title in listOf("Colosseo", "Gita a Roma")) assertEquals("Piazza del Colosseo, 1, 00184 Roma RM", place.address(title))
        assertEquals("None", "", LinkPlace(short, "", "").address("Casa"))
        assertNull("No answer", LinkPlace(short, "", null).address("Casa"))
        val geo = "geo:0,0?q=Via%20Roma%201%2C%20Milano"
        assertEquals("Via Roma 1, Milano", LinkPlace.of(geo, geo, geo).address("Casa"))
        assertEquals("The title is the address", "", LinkPlace.of(geo, geo, geo).address("Via Roma 1, Milano"))
    }

    @Test
    fun linkInTheText() {
        assertEquals(short, LinkPlace.linkIn(" Colosseo $short "))
        assertEquals("https://example.com", LinkPlace.linkIn("https://example.com"))
        for (text in listOf("", "Via Roma 1, Milano", "45.46, 9.19", "45.46,9.19")) assertNull(text, LinkPlace.linkIn(text))
    }
}
