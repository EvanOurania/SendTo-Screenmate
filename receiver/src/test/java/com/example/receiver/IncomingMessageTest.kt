package com.example.receiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IncomingMessageTest {

    @Test
    fun testParseSenderJson() {
        val message = IncomingMessage.parse("""{"url":"https://maps.app.goo.gl/abc123","title":"Colosseo"}""")!!
        assertEquals("https://maps.app.goo.gl/abc123", message.targetUrl)
        assertEquals("Colosseo", message.displayTitle)
        assertEquals("Colosseo", message.refinedTitle)
        assertTrue(message.isMapsLink)
        assertTrue(message.isLocation)
    }

    @Test
    fun testGenericTitleIsReplacedByPlaceName() {
        val message = IncomingMessage.parse(
            """{"url":"https://www.google.com/maps/place/Colosseo/@41.89,12.49,17z","title":"Location"}"""
        )!!
        assertEquals("Colosseo", message.refinedTitle)
    }

    @Test
    fun testGenericTitleIsLeftOut() {
        // Senders up to v1.6.0 send these, in English whatever the phone's language
        for (title in listOf("Location", "Position", "Link", "Text Message")) {
            val message = IncomingMessage.parse("""{"url":"https://maps.app.goo.gl/abc123","title":"$title"}""")!!
            assertEquals("", message.displayTitle)
            assertEquals("", message.refinedTitle)
        }
        assertEquals("Link Hotel", IncomingMessage.withoutGenericTitle("Link Hotel"))
    }

    @Test
    fun testParsePlainLinkAndGeoLink() {
        val web = IncomingMessage.parse("https://www.corriere.it")!!
        assertEquals("https://www.corriere.it", web.targetUrl)
        assertEquals("", web.displayTitle)
        assertFalse(web.isLocation)

        assertTrue(IncomingMessage.parse("geo:0,0?q=Via+Roma+1,+Milano")!!.isLocation)
    }

    @Test
    fun testParseEmptyLink() {
        assertNull(IncomingMessage.parse("""{"url":"","title":"Colosseo"}"""))
    }

    @Test
    fun testParseIdAndAge() {
        val message = IncomingMessage.parse("""{"url":"https://www.corriere.it","title":"Link","id":"0a1b2c3d","age":3600}""")!!
        assertEquals("0a1b2c3d", message.id)
        assertEquals(3600, message.ageSeconds)

        // From a Sender that doesn't give them, or a plain link
        for (text in listOf("""{"url":"https://www.corriere.it","title":"Link"}""", "https://www.corriere.it")) {
            assertNull(IncomingMessage.parse(text)!!.id)
            assertEquals(0, IncomingMessage.parse(text)!!.ageSeconds)
        }
        // It goes into a header of the receipt
        assertNull(IncomingMessage.parse("""{"url":"https://www.corriere.it","id":"a\nb"}""")!!.id)
    }

    @Test
    fun testSentTime() {
        fun message(age: Long) = IncomingMessage.parse("""{"url":"https://www.corriere.it","id":"a","age":$age}""")!!
        val receivedAt = 1_000_000L
        assertEquals(receivedAt, message(age = 0).sentTime(receivedAt))
        assertEquals(receivedAt - 3600, message(age = 3600).sentTime(receivedAt))
        assertEquals(receivedAt, message(age = -5).sentTime(receivedAt)) // The phone's clock was set back
        assertEquals(0, message(age = 3600).sentTime(0)) // Unknown

        // A link that couldn't leave for an hour doesn't open by itself, even if the server just got it
        assertFalse(IncomingMessage.isRecent(message(age = 3600).sentTime(receivedAt), receivedAt, 30 * 60))
        assertFalse(IncomingMessage.isRecent(message(age = 99_999_999).sentTime(receivedAt), receivedAt, 30 * 60))
    }

    @Test
    fun testOpenAction() {
        val location = IncomingMessage.parse("""{"url":"https://maps.app.goo.gl/abc123","title":"Colosseo"}""")!!
        assertEquals(OpenAction.NAVIGATOR, location.openAction(0, ReceiverRepository.APP_WAZE))
        assertEquals(OpenAction.CHOOSER, location.openAction(5, ReceiverRepository.APP_WAZE))
        assertEquals(OpenAction.CHOOSER, location.openAction(0, ReceiverRepository.APP_NONE))

        // Web pages open in the browser even with delay 0 and a navigator chosen
        val web = IncomingMessage.parse("""{"url":"https://www.corriere.it","title":"Link"}""")!!
        assertEquals(OpenAction.DEFAULT_APP, web.openAction(0, ReceiverRepository.APP_WAZE))
    }

    @Test
    fun testIsRecent() {
        val sentAt = 1_000_000L
        assertTrue(IncomingMessage.isRecent(sentAt, sentAt + 30 * 60, 30 * 60))
        assertFalse(IncomingMessage.isRecent(sentAt, sentAt + 30 * 60 + 1, 30 * 60))
        assertTrue(IncomingMessage.isRecent(0, sentAt, 30 * 60)) // Unknown time: treat as recent
    }
}
