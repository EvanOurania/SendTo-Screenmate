package com.example.updater

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress

class AppUpdaterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var server: HttpServer
    private val content = ByteArray(300_000) { it.toByte() }
    private val target get() = File(folder.root, "updater/update.apk")

    @Before
    fun startServer() {
        server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/file") { it.reply(200, content) }
        server.createContext("/moved") {
            it.responseHeaders.add("Location", url("/file"))
            it.reply(302, ByteArray(0))
        }
        server.createContext("/missing") { it.reply(404, "Not found".toByteArray()) }
        server.createContext("/cut") {
            // Promises the whole file, then closes the connection half way
            it.sendResponseHeaders(200, content.size.toLong())
            it.responseBody.write(content, 0, content.size / 2)
            it.responseBody.flush()
            it.close()
        }
        server.start()
    }

    @After
    fun stopServer() = server.stop(0)

    private fun HttpExchange.reply(status: Int, body: ByteArray) {
        sendResponseHeaders(status, if (body.isEmpty()) -1 else body.size.toLong())
        if (body.isNotEmpty()) responseBody.use { it.write(body) }
        close()
    }

    private fun url(path: String) = "http://${server.address.hostString}:${server.address.port}$path"

    private fun download(
        path: String,
        isCancelled: () -> Boolean = { false },
        onProgress: (Long, Long) -> Unit = { _, _ -> }
    ) = AppUpdater.downloadUrlCancellable(url(path), target, isCancelled, {}, onProgress)

    @Test
    fun downloadsTheFileAndReportsTheProgress() {
        val progress = mutableListOf<Pair<Long, Long>>()
        val file = download("/file") { downloaded, total -> progress += downloaded to total }

        assertArrayEquals(content, file!!.readBytes())
        assertEquals(0L to content.size.toLong(), progress.first())
        assertEquals(content.size.toLong() to content.size.toLong(), progress.last())
    }

    @Test
    fun followsTheRedirectOfGitHubsDownloads() {
        assertArrayEquals(content, download("/moved")!!.readBytes())
    }

    @Test
    fun failsWithoutTheFile() {
        assertNull(download("/missing"))
    }

    @Test
    fun leavesNoFileWhenTheConnectionDrops() {
        assertNull(download("/cut"))
        assertFalse(target.exists())
    }

    @Test
    fun leavesNoFileWhenCancelled() {
        var isCancelled = false
        val file = download("/file", { isCancelled }) { downloaded, _ -> if (downloaded > 50_000) isCancelled = true }

        assertNull(file)
        assertFalse(target.exists())
    }

    @Test
    fun picksTheApkOfEachApp() {
        val sender = AppUpdater.parseRelease(RELEASE, "SendTo-ScreenMate-")!!
        assertEquals("https://example.com/sender.apk", sender.assetUrl)
        assertEquals(9890220L, sender.assetSize)

        val receiver = AppUpdater.parseRelease(RELEASE, "ScreenMate-Receiver-")!!
        assertEquals("https://example.com/receiver.apk", receiver.assetUrl)
        assertEquals("https://example.com/v1.5.0", receiver.pageUrl)
    }

    @Test
    fun readsTheVersionOfEachApp() {
        // The Sender hasn't changed since v1.4.0: it isn't offered again to those who have it
        assertEquals("1.4.0", AppUpdater.parseRelease(RELEASE, "SendTo-ScreenMate-")!!.version)
        assertEquals("1.5.0", AppUpdater.parseRelease(RELEASE, "ScreenMate-Receiver-")!!.version)
    }

    @Test
    fun picksTheProfileForTheVersionOfAndroid() {
        fun profile(assetPrefix: String, sdk: Int) = AppUpdater.parseRelease(RELEASE, assetPrefix, sdk)!!.profileUrl

        assertEquals("https://example.com/receiver-31.dm", profile("ScreenMate-Receiver-", 34))
        assertEquals("https://example.com/receiver-31.dm", profile("ScreenMate-Receiver-", 31))
        assertEquals("https://example.com/receiver-28.dm", profile("ScreenMate-Receiver-", 30))
        assertEquals("https://example.com/receiver-28.dm", profile("ScreenMate-Receiver-", 28))
        assertNull(profile("ScreenMate-Receiver-", 27))
        // A release up to v1.6.0 has the APKs alone
        assertNull(profile("SendTo-ScreenMate-", 34))
    }

    @Test
    fun ignoresAReleaseWithoutTheAppOrThatCantBeRead() {
        assertNull(AppUpdater.parseRelease(RELEASE, "Something-Else-"))
        assertNull(AppUpdater.parseRelease("""{"message": "API rate limit exceeded"}""", "SendTo-ScreenMate-"))
        assertNull(AppUpdater.parseRelease("<html>", "SendTo-ScreenMate-"))
    }

    @Test
    fun comparesVersionsByNumber() {
        assertTrue(AppUpdater.compareVersions("1.10.0", "1.9.0") > 0)
        assertTrue(AppUpdater.compareVersions("v1.5.1", "1.5.0") > 0)
        assertTrue(AppUpdater.compareVersions("1.1.116", "1.2.0") < 0)
        assertEquals(0, AppUpdater.compareVersions("v1.5.0", "1.5.0"))
        assertTrue(AppUpdater.compareVersions("1.6.0-beta.1", "1.6.0") < 0)
    }

    @Test
    fun measuresTheDownload() {
        var now = 1000L
        val updates = mutableListOf<DownloadProgress>()
        val meter = DownloadProgressMeter(expectedSize = 1_000_000, now = { now }) { updates += it }

        meter.onProgress(0, -1) // No Content-Length: the size comes from the release
        now += 100
        meter.onProgress(50_000, -1) // Too soon for another update
        now += 400
        meter.onProgress(250_000, -1)
        now += 1
        meter.onProgress(1_000_000, -1) // The last one always shows

        assertEquals(
            listOf(
                DownloadProgress(0, 1_000_000, 0),
                DownloadProgress(250_000, 1_000_000, 500_000),
                DownloadProgress(1_000_000, 1_000_000, 500_000),
            ),
            updates
        )
    }

    private companion object {
        const val RELEASE = """{
            "tag_name": "v1.5.0",
            "html_url": "https://example.com/v1.5.0",
            "assets": [
                {"name": "ScreenMate-Receiver-v1.5.0.apk.sha256", "size": 64, "browser_download_url": "https://example.com/hash"},
                {"name": "ScreenMate-Receiver-v1.5.0-api28.dm", "size": 5998, "browser_download_url": "https://example.com/receiver-28.dm"},
                {"name": "ScreenMate-Receiver-v1.5.0-api31.dm", "size": 6036, "browser_download_url": "https://example.com/receiver-31.dm"},
                {"name": "ScreenMate-Receiver-v1.5.0.apk", "size": 2652362, "browser_download_url": "https://example.com/receiver.apk"},
                {"name": "SendTo-ScreenMate-v1.4.0.apk", "size": 9890220, "browser_download_url": "https://example.com/sender.apk"}
            ]
        }"""
    }
}
