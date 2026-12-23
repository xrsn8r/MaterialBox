package app.materialbox.desktop

import app.materialbox.data.DownloadStatus.State
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.data.model.StreamOption
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.random.Random
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Downloads against a real local file server that can drop connections, swap files and stall. */
class DesktopDownloadsTest {
    @Volatile private var content = Random(1).nextBytes(3_000_000)
    @Volatile private var etag = "\"one\""
    /** Closes the connection after this many bytes, once. */
    @Volatile private var dropAfter = -1
    @Volatile private var stall = false
    @Volatile private var status = 200
    @Volatile private var type = "video/x-matroska"
    private val ranges = CopyOnWriteArrayList<String?>()

    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        createContext("/") { ex ->
            val range = ex.requestHeaders.getFirst("Range")
            ranges += range
            val from = if (range != null && ex.requestHeaders.getFirst("If-Range") == etag) range.removePrefix("bytes=").removeSuffix("-").toInt() else 0
            ex.responseHeaders.add("ETag", etag)
            ex.responseHeaders.add("Content-Type", type)
            try {
                if (status != 200) { ex.sendResponseHeaders(status, -1); return@createContext }
                val body = content.copyOfRange(from, content.size)
                ex.sendResponseHeaders(if (from > 0) 206 else 200, body.size.toLong())
                val drop = dropAfter
                if (drop >= 0) { dropAfter = -1; ex.responseBody.write(body, 0, drop); ex.responseBody.flush() }
                else if (stall) { ex.responseBody.write(body, 0, 100_000); ex.responseBody.flush(); Thread.sleep(20_000) }
                else ex.responseBody.write(body)
            } catch (_: Exception) { } finally { ex.close() }
        }
        start()
    }
    private val dir = Files.createTempDirectory("mbdl").toFile()
    private val scopes = mutableListOf<CoroutineScope>()
    private fun downloads() = CoroutineScope(SupervisorJob() + Dispatchers.Default).let { s ->
        scopes += s
        DesktopDownloads(OkHttpClient(), Json { ignoreUnknownKeys = true }, s, File(dir, "app"), retryDelayMs = 50) { File(dir, "videos") }
    }

    @AfterTest fun close() { scopes.forEach { it.cancel() }; server.stop(0) }

    private val show = MediaItem("tvdb:1", "series", MediaKind.ANIME, "Re:Zero")
    private val eps = (1..2).map { EpisodeItem("tvdb:1:1:$it", 1, it, "Part $it") }
    private val details = Details(show, "series", null, null, null, "2016", null, emptyList(), null, listOf(Season(1, "Season 1", eps)), null)
    private fun option(path: String = "a.mkv") = StreamOption("Addon", "1080p", null, "http://127.0.0.1:${server.address.port}/$path?token=1", null, emptyMap(), emptyList(), 1080)
    private suspend fun DesktopDownloads.await(id: Long, state: State) = withTimeout(10_000) { statuses.first { it[id]?.state == state }.getValue(id) }

    @Test fun savesTheFileAndPlaysItOffline() = runBlocking {
        val d = downloads()
        val r = d.enqueue(details, eps[0], option())
        d.await(r.id, State.DONE)
        val file = d.fileOf(r)!!
        assertEquals("Re Zero - Episode 1.mkv", file.name)
        assertContentEquals(content, file.readBytes())
        assertEquals(file.path, d.offline(show.id, eps[0].videoId)?.url)
        assertNull(d.offline(show.id, eps[1].videoId))
        // After a restart it's still there, with the details needed to play without a connection.
        val again = downloads()
        assertEquals(State.DONE, again.statuses.value[r.id]?.state)
        assertEquals(details, again.details(show.id))
        // Deleted in Explorer.
        file.delete(); again.refresh()
        assertEquals(State.MISSING, again.statuses.value[r.id]?.state)
        assertNull(again.offline(show.id, eps[0].videoId))
    }

    @Test fun carriesOnAfterALostConnection() = runBlocking {
        dropAfter = 1_000_000
        val d = downloads()
        val r = d.enqueue(details, eps[0], option())
        d.await(r.id, State.DONE)
        assertContentEquals(content, d.fileOf(r)!!.readBytes())
        assertEquals(2, ranges.size)
        assertTrue(ranges[1]!!.startsWith("bytes="), "resumed rather than restarted: $ranges")
    }

    @Test fun startsAgainWhenTheFileChanged() = runBlocking {
        stall = true
        val first = downloads()
        val r = first.enqueue(details, eps[0], option())
        withTimeout(10_000) { while (File(first.fileOf(r)!!.path + ".part").length() < 100_000) kotlinx.coroutines.delay(20) }
        scopes.first().cancel() // the app is closed
        stall = false
        content = Random(2).nextBytes(2_000_000); etag = "\"two\""
        val second = downloads()
        second.await(r.id, State.DONE)
        assertContentEquals(content, second.fileOf(r)!!.readBytes())
    }

    @Test fun reportsDeadLinksAndWebPages() = runBlocking {
        val d = downloads()
        status = 403
        val r = d.enqueue(details, eps[0], option())
        assertTrue("403" in d.await(r.id, State.FAILED).text)
        status = 200
        d.retry(r)
        d.await(r.id, State.DONE)
        type = "text/html"
        val page = d.enqueue(details, eps[1], option("b.mkv"))
        assertTrue("web page" in d.await(page.id, State.FAILED).text)
        assertFailsWith<IllegalArgumentException> { d.enqueue(details, eps[1], option("list.m3u8")) }
        Unit
    }

    /** Retrying the instant it fails used to be ignored now and then. */
    @Test fun retryingAtOnceAlwaysStarts() = runBlocking {
        val d = downloads()
        status = 403
        val r = d.enqueue(details, eps[0], option())
        repeat(300) { d.await(r.id, State.FAILED); d.retry(r); d.statuses.first { it[r.id]?.active == true || it[r.id]?.text?.isNotEmpty() == true } }
        d.await(r.id, State.FAILED)
        status = 200
        d.retry(r)
        d.await(r.id, State.DONE)
        Unit
    }

    @Test fun cancellingRemovesThePartialFileAtOnce() = runBlocking {
        stall = true
        val d = downloads()
        val r = d.enqueue(details, eps[0], option())
        val part = File(d.fileOf(r)!!.path + ".part")
        withTimeout(10_000) { while (part.length() < 100_000) kotlinx.coroutines.delay(20) }
        withTimeout(3_000) { d.delete(r) }
        assertFalse(part.exists())
        assertTrue(d.records.first { it.isEmpty() }.isEmpty())
        assertNull(d.details(show.id))
    }

    /** Two titles whose names clean up to the same file name don't overwrite each other. */
    @Test fun neverOverwritesAnotherFile() = runBlocking {
        val videos = File(dir, "videos").apply { mkdirs() }
        File(videos, "Re Zero - Episode 1.mkv").writeText("mine")
        val d = downloads()
        val r = d.enqueue(details, eps[0], option())
        d.await(r.id, State.DONE)
        assertEquals("Re Zero - Episode 1 (2).mkv", assertNotNull(d.fileOf(r)).name)
        assertEquals("mine", File(videos, "Re Zero - Episode 1.mkv").readText())
    }
}
