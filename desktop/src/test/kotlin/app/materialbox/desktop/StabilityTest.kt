package app.materialbox.desktop

import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.ImageComposeScene
import app.materialbox.data.ThemeMode
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import app.materialbox.desktop.ui.HomeState
import app.materialbox.desktop.ui.LocalContainer
import app.materialbox.desktop.ui.MaterialBoxTheme
import app.materialbox.desktop.ui.ScrollRow
import app.materialbox.player.ShowTracks
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Things that go wrong in real life: slow addons, lists with repeats, dead links. */
class StabilityTest {
    private fun tmp() = Files.createTempDirectory("mbstable").toFile()

    private fun server(vararg pages: Pair<String, (com.sun.net.httpserver.HttpExchange) -> Unit>) = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = Executors.newCachedThreadPool()
        pages.forEach { (path, answer) -> createContext(path) { x -> x.use { answer(it) } } }
        start()
    }
    private fun com.sun.net.httpserver.HttpExchange.say(text: String) { val b = text.toByteArray(); sendResponseHeaders(200, b.size.toLong()); responseBody.write(b) }

    @Test fun homeFinishesLoadingWhenYouLeaveItAndRefreshAsksAgain() = runBlocking {
        val asked = AtomicInteger()
        val s = server(
            "/manifest.json" to { it.say("""{"id":"a","name":"A","version":"1","types":["series"],"resources":["catalog"],"catalogs":[{"type":"series","id":"c","name":"Row"}]}""") },
            "/catalog" to { asked.incrementAndGet(); Thread.sleep(700); it.say("""{"metas":[{"id":"tt1","type":"series","name":"Saltwind"},{"id":"tt1","type":"series","name":"Saltwind"},{"id":"tt2","type":"series","name":"Night Ferry"}]}""") },
        )
        try {
            val c = AppContainer(tmp())
            val url = "http://127.0.0.1:${s.address.port}/manifest.json"
            c.addons.add(url)
            // Nothing here belongs to a page, so closing one can't leave it "loading" for good.
            HomeState.load(c, listOf(url))
            assertTrue(HomeState.loading)
            HomeState.load(c, listOf(url))
            withTimeout(10_000) { while (HomeState.loading) delay(20) }
            assertEquals(listOf("tt1", "tt2"), HomeState.rows!!.single().items.map { it.id })
            assertEquals(1, asked.get(), "coming back while it loads doesn't ask twice")
            HomeState.load(c, listOf(url))
            withTimeout(10_000) { while (HomeState.loading) delay(20) }
            assertEquals(1, asked.get(), "what's saved is used")
            HomeState.asked++
            HomeState.load(c, listOf(url))
            withTimeout(10_000) { while (HomeState.loading) delay(20) }
            assertEquals(2, asked.get(), "the refresh button asks the addon")
        } finally { s.stop(0) }
    }

    @Test fun aRowWithTheSameTitleTwiceIsDrawn() {
        val item = MediaItem("tt1", "series", MediaKind.SERIES, "Saltwind")
        val scene = ImageComposeScene(900, 500) {
            CompositionLocalProvider(LocalContainer provides AppContainer(tmp())) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { Surface { ScrollRow("Row", listOf(item, item, item.copy(id = "tt2")), key = { it.id }) { androidx.compose.material3.Text(it.title) } } }
            }
        }
        scene.render(); scene.close()
    }

    @Test fun headersKeepTheirCommasAndQuotes() {
        assertEquals("", MpvSession.headerConfig(emptyMap()))
        assertEquals("http-header-fields-append=%20%Accept: a, b;q=\"0.5\"\n", MpvSession.headerConfig(mapOf("Accept" to "a, b;q=\"0.5\"")))
    }

    /** Real mpv: a dead link is reported, and headers reach the site as they were given, also for the next episode. */
    @Test fun mpvReportsADeadLinkAndSendsHeaders() = runBlocking {
        val mpv = MpvLocator.find("") ?: return@runBlocking
        val seen = CopyOnWriteArrayList<String>()
        val s = server("/" to { x ->
            seen += x.requestURI.path + " " + x.requestHeaders.getFirst("X-Test")
            x.sendResponseHeaders(404, -1)
        })
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val value = "one, two \"three\""
            val end = CompletableFuture<MpvState>()
            MpvSession(mpv, scope).start(
                "http://127.0.0.1:${s.address.port}/dead.mkv", "Test", 0, emptyList(), ShowTracks(),
                "vo=null\nao=null\nforce-window=no\n" + MpvSession.headerConfig(mapOf("X-Test" to value, "X-Other" to "y")), fullscreen = false,
            ) { end.complete(it) }
            assertTrue(end.get(30, TimeUnit.SECONDS).failed)
            assertTrue("/dead.mkv $value" in seen, "$seen")

            val second = MpvSession(mpv, scope)
            val over = CompletableFuture<MpvState>()
            second.start(
                "av://lavfi:testsrc=duration=60:size=320x240:rate=25,format=yuv420p", "Test", 0, emptyList(), ShowTracks(),
                "vo=null\nao=null\nforce-window=no\n", fullscreen = false,
            ) { over.complete(it) }
            withTimeout(20_000) { while (second.state.value.durationMs <= 0) delay(50) }
            second.load("http://127.0.0.1:${s.address.port}/next.mkv", "Test 2", 0, emptyList(), ShowTracks(), mapOf("X-Test" to value), PlayerInfo("T", "2", false, true, "D0BCFF"))
            val last = over.get(30, TimeUnit.SECONDS)
            assertTrue("/next.mkv $value" in seen, "$seen")
            assertTrue(last.failed && last.durationMs == 0L, "the times of the video before aren't taken for the new one: $last")

            // Closing it yourself isn't a failure.
            val third = MpvSession(mpv, scope)
            val closed = CompletableFuture<MpvState>()
            third.start("av://lavfi:testsrc=duration=60:size=320x240:rate=25,format=yuv420p", "Test", 0, emptyList(), ShowTracks(), "vo=null\nao=null\nforce-window=no\n", fullscreen = false) { closed.complete(it) }
            withTimeout(20_000) { while (third.state.value.durationMs <= 0) delay(50) }
            third.stop()
            assertFalse(closed.get(20, TimeUnit.SECONDS).failed)
        } finally { s.stop(0); scope.cancel() }
    }

    /** Pressing Play twice opens one player, and a dead link leaves a message. */
    @Test fun twoQuickPressesOpenOnePlayer() = runBlocking {
        if (MpvLocator.find("") == null) return@runBlocking
        val gets = CopyOnWriteArrayList<String>()
        val s = server("/" to { x -> gets += x.requestURI.path; Thread.sleep(300); x.sendResponseHeaders(404, -1) })
        try {
            val c = AppContainer(tmp())
            c.settings.setMpvConfig("vo=null\nao=null\nforce-window=no")
            val item = MediaItem("tt9", "movie", MediaKind.MOVIE, "Saltwind")
            val film = EpisodeItem(videoId = "tt9", season = 0, number = 1, title = "Saltwind", thumbnail = null)
            val details = Details(item, "movie", null, null, null, null, null, emptyList(), null, emptyList(), film)
            val option = StreamOption("A", "1080p", null, "http://127.0.0.1:${s.address.port}/film.mkv", null, emptyMap(), emptyList(), 1080)
            c.player.play(details, film, option); c.player.play(details, film, option)
            withTimeout(40_000) { while (c.player.error.value == null) delay(50) }
            assertNotNull(c.player.error.value)
            assertFalse(c.player.playing)
        } finally { s.stop(0) }
    }
}
