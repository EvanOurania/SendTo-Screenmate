package com.example.sendtoscreenmate

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Against a small ntfy server, with a Receiver that answers or not. */
class NtfyDeliveryTest {
    private enum class FakeReceiver { OFFLINE, UP_TO_1_6, CURRENT }

    @get:Rule
    val folder = TemporaryFolder()

    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private lateinit var executor: ExecutorService
    private lateinit var server: HttpServer
    private lateinit var outbox: OutboxRepository

    @Volatile private var receiver = FakeReceiver.CURRENT
    @Volatile private var isServerUp = true
    private var now = 1_000_000_000L
    private var learnedReceiverKnowsIds = false
    private val published = CopyOnWriteArrayList<JSONObject>()
    private val receipts = CopyOnWriteArrayList<String>()

    @Before
    fun setUp() {
        outbox = OutboxRepository(PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "outbox.preferences_pb") })
        executor = Executors.newCachedThreadPool()
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.executor = executor
        server.createContext("/topic") { exchange -> exchange.handle { publish(it) } }
        server.createContext("/topic_ack/json") { exchange -> exchange.handle { sendReceipts(it) } }
        server.start()
    }

    @After
    fun tearDown() {
        server.stop(0)
        executor.shutdownNow()
        scope.cancel()
    }

    private fun HttpExchange.handle(answer: (HttpExchange) -> Unit) {
        try {
            if (isServerUp) answer(this) else sendResponseHeaders(503, -1)
        } catch (_: Exception) {
            // The app closed the connection
        } finally {
            close()
        }
    }

    private fun publish(exchange: HttpExchange) {
        published += JSONObject(exchange.requestBody.readBytes().decodeToString())
        val messageId = "message${published.size}"
        if (receiver != FakeReceiver.OFFLINE) confirm(messageId, published.last())
        val time = now / 1000
        val answer = """{"id":"$messageId","time":$time,"expires":${time + 12 * 60 * 60},"event":"message"}""".toByteArray()
        exchange.sendResponseHeaders(200, answer.size.toLong())
        exchange.responseBody.write(answer)
    }

    private fun confirm(messageId: String, message: JSONObject) {
        val receipt = JSONObject().put("event", "message").put("message", messageId)
        if (receiver == FakeReceiver.CURRENT) receipt.put("title", message.getString("id"))
        receipts += receipt.toString()
    }

    /** The stored receipts; without poll=1 the connection stays open for those to come. */
    private fun sendReceipts(exchange: HttpExchange) {
        val isPoll = "poll=1" in exchange.requestURI.query.orEmpty()
        exchange.sendResponseHeaders(200, 0)
        val output = exchange.responseBody
        if (!isPoll) output.write("{\"event\":\"open\"}\n".toByteArray())
        output.flush()
        var sent = if (isPoll) 0 else receipts.size
        do {
            while (sent < receipts.size) output.write((receipts[sent++] + "\n").toByteArray())
            output.flush()
            if (!isPoll) Thread.sleep(10)
        } while (!isPoll)
    }

    private fun delivery(receiverKnowsIds: Boolean = true) = NtfyDelivery(
        NtfyConfig("http://${server.address.hostString}:${server.address.port}", "topic", secretKey = null, receiverKnowsIds),
        outbox,
        onReceiverKnowsIds = { learnedReceiverKnowsIds = true },
        receiptTimeoutMs = 300,
        now = { now },
    )

    private fun newItem(title: String = "Colosseo") =
        OutboxItem.create("https://maps.app.goo.gl/abc", title, now).also { runBlocking { outbox.add(it) } }

    private fun pending() = runBlocking { outbox.items.first() }

    private fun pass(hours: Long) {
        now += TimeUnit.HOURS.toMillis(hours)
    }

    @Test
    fun confirmedLinkLeavesTheOutbox() = runBlocking {
        var hasLeft = false
        assertEquals(SendResult.DELIVERED, delivery(receiverKnowsIds = false).send(newItem()) { hasLeft = true })
        assertTrue(hasLeft)
        assertTrue(pending().isEmpty())
        assertTrue(learnedReceiverKnowsIds)
    }

    @Test
    fun linkSentWithoutNetworkLeavesLater() = runBlocking {
        isServerUp = false
        val item = newItem()
        assertEquals(SendResult.QUEUED, delivery().send(item))
        assertFalse(delivery().deliverPending())
        assertEquals(listOf(item), pending())

        isServerUp = true
        pass(hours = 1)
        assertTrue(delivery().deliverPending())
        assertTrue(pending().isEmpty())
        assertEquals(item.id, published.single().getString("id"))
        assertEquals(3600, published.single().getLong("age")) // So that the Receiver doesn't open it by itself
    }

    @Test
    fun linksSentWithoutNetworkLeaveInOrder() = runBlocking {
        isServerUp = false
        for (title in listOf("First", "Second", "Third")) {
            delivery().send(newItem(title))
            now += 1000
        }
        isServerUp = true
        assertTrue(delivery().deliverPending())
        assertEquals(listOf("First", "Second", "Third"), published.map { it.getString("title") })
    }

    @Test
    fun unconfirmedLinkIsSentAgainBeforeTheServerDeletesIt() = runBlocking {
        receiver = FakeReceiver.OFFLINE
        val item = newItem()
        assertEquals(SendResult.NOT_CONFIRMED, delivery().send(item))

        // The server still has it for long enough
        pass(hours = 5)
        assertFalse(delivery().deliverPending())
        assertEquals(1, published.size)

        pass(hours = 5)
        assertFalse(delivery().deliverPending())
        assertEquals(2, published.size)
        assertEquals(listOf(item.id, item.id), published.map { it.getString("id") })
        assertEquals(10 * 3600L, published.last().getLong("age"))

        // The Receiver comes online and gets it
        receiver = FakeReceiver.CURRENT
        confirm("message2", published.last())
        pass(hours = 1)
        assertTrue(delivery().deliverPending())
        assertTrue(pending().isEmpty())
        assertEquals(2, published.size)
    }

    @Test
    fun olderReceiverNeverGetsALinkTwice() = runBlocking {
        receiver = FakeReceiver.UP_TO_1_6
        assertEquals(SendResult.DELIVERED, delivery(receiverKnowsIds = false).send(newItem()))
        assertFalse(learnedReceiverKnowsIds)

        // It gets this one later, but doesn't say so: no more is known once the server has deleted it
        receiver = FakeReceiver.OFFLINE
        delivery(receiverKnowsIds = false).send(newItem())
        pass(hours = 11)
        assertFalse(delivery(receiverKnowsIds = false).deliverPending())
        pass(hours = 2)
        assertTrue(delivery(receiverKnowsIds = false).deliverPending())
        assertTrue(pending().isEmpty())
        assertEquals(2, published.size)
    }

    @Test
    fun givesUpAfterAWeekUntilTheUserRetries() = runBlocking {
        isServerUp = false
        delivery().send(newItem())
        pass(hours = 7 * 24 + 1)
        isServerUp = true
        assertTrue(delivery().deliverPending()) // Nothing more to retry by itself...
        assertTrue(published.isEmpty())
        assertEquals(1, pending().size) // ...but the user still sees it

        outbox.extendRetries(now)
        assertTrue(delivery().deliverPending())
        assertEquals(1, published.size)
        assertTrue(pending().isEmpty())
    }

    @Test
    fun linkBeingSentIsLeftAlone() = runBlocking {
        val item = newItem()
        assertFalse(delivery().deliverPending { setOf(item.id) })
        assertTrue(published.isEmpty())
    }

    @Test
    fun removedLinkDoesNotComeBack() = runBlocking {
        receiver = FakeReceiver.OFFLINE
        val item = newItem()
        delivery().send(item) { outbox.remove(setOf(item.id)) }
        assertTrue(pending().isEmpty())
    }

    @Test
    fun longestTextThatFitsStillFitsWhenSentAgain() {
        // The limit is on what is sent, with the id and the age
        val title = "Text Message"
        val longest = (3000..4096).last { delivery().fits(OutboxItem.create("a".repeat(it), title, now)) }
        val item = OutboxItem.create("a".repeat(longest), title, now)
        assertTrue(item.toPayload(now + TimeUnit.DAYS.toMillis(30)).length <= 4096)
    }
}
