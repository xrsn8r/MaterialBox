package app.materialbox.desktop

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.Surface
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.LinearGradientShader
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.runDesktopComposeUiTest
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Person
import app.materialbox.data.model.RelatedTitle
import app.materialbox.desktop.ui.HomeState
import app.materialbox.desktop.ui.LocalContainer
import app.materialbox.desktop.ui.Main
import app.materialbox.desktop.ui.MaterialBoxTheme
import app.materialbox.desktop.ui.MoreAbout
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.minutes

/** The whole Windows app, with pictures in it and a small addon behind it. Pictures of it go to MB_SHOTS. */
@OptIn(ExperimentalTestApi::class)
class DesktopLookTest {
    private val names = listOf("Saltwind", "Paper Crown", "The Long Orchard", "Kestrel", "Low Tide", "Night Ferry", "Glasshouse", "Embers", "North Line", "Small Hours")
    private val about = "Two sisters come home to run the last ferry on the coast, and find that the harbour has kept more of the family's secrets than they have."
    /** Pictures to look at the pages with, if there's a folder of them. */
    private val folder = System.getenv("MB_ART")?.let(::File)?.takeIf { it.isDirectory }
    private val art = folder?.list().orEmpty().map { it.substringBeforeLast('-') }.distinct().sorted()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0).apply {
        executor = Executors.newCachedThreadPool { Thread(it).apply { isDaemon = true } }
        createContext("/") { x ->
            val path = x.requestURI.toString()
            val body = if ("/art/" in path) picture(path.substringAfter("/art/")) else answer(java.net.URLDecoder.decode(path, "UTF-8")).toByteArray()
            x.responseHeaders.add("Content-Type", if ("/art/" in path) "image/png" else "application/json")
            x.sendResponseHeaders(200, body.size.toLong()); x.responseBody.use { it.write(body) }
        }
        start()
    }
    private val base = "http://127.0.0.1:${server.address.port}"
    private fun link(i: Int, kind: String) = "$base/art/${art.getOrNull(i % art.size.coerceAtLeast(1)) ?: i}-$kind"
    private val items = names.mapIndexed { i, n ->
        MediaItem("tt$i", "series", if (i % 3 == 2) MediaKind.MOVIE else MediaKind.SERIES, n, link(i, "poster"), link(i, "background"), about,
            "2024", logo = if (art.isEmpty()) null else link(i, "logo"), genres = listOf("Drama", "Mystery"), rating = "8.4")
    }

    private fun picture(name: String): ByteArray {
        folder?.let { File(it, name) }?.takeIf { it.exists() }?.let { return it.readBytes() }
        val hue = (name.substringBefore('-').toIntOrNull() ?: 0) * 47f
        val picture = ImageBitmap(320, 200)
        Canvas(picture).drawRect(0f, 0f, 320f, 200f, Paint().apply {
            shader = LinearGradientShader(Offset.Zero, Offset(320f, 200f), listOf(Color.hsv(hue % 360, 0.7f, 0.8f), Color.hsv((hue + 30) % 360, 0.7f, 0.8f)))
        })
        return Image.makeFromBitmap(picture.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes
    }

    private fun answer(path: String): String {
        val streams = listOf(
            "4K" to "🎥 BluRay Remux HEVC DV 🎧 TrueHD Atmos 7.1 📦 58.2 GB", "4K" to "🎥 WEB-DL HEVC DV 🎧 Atmos 5.1 📦 8.2 GB ⚡", "1080p" to "🎥 BluRay HEVC 10-bit 🎧 DTS 5.1 📦 3.4 GB ⚡",
            "1080p" to "🎥 WEB-DL AVC 🎧 AAC 📦 2.1 GB", "720p" to "🎥 WEB-DL AVC 🎧 AAC 📦 900 MB ⚡",
        ).joinToString { (q, d) -> """{"name":"$q","description":"🎬 Paper Crown $q\n$d","url":"http://127.0.0.1:1/$q.mkv"}""" }
        fun list(of: List<MediaItem>) = """{"metas":[${of.joinToString { m -> """{"id":"${m.id}","type":"series","name":"${m.title}","poster":"${m.poster}","background":"${m.background}","description":"$about","releaseInfo":"2024","imdbRating":"8.4","genres":["Drama","Mystery"]${m.logo?.let { ",\"logo\":\"$it\"" }.orEmpty()}}""" }}]}"""
        return when {
            "/meta/" in path -> {
                val i = path.substringAfter("/tt").substringBefore(".json").toIntOrNull() ?: 1
                val m = items[i]
                """{"meta":{"id":"${m.id}","type":"series","name":"${m.title}","description":"$about","background":"${m.background}","poster":"${m.poster}",${m.logo?.let { "\"logo\":\"$it\"," }.orEmpty()}
                "releaseInfo":"2024","runtime":"52 min","imdbRating":"8.4","genres":["Drama","Mystery"],
                "videos":[${(1..9).joinToString { """{"id":"${m.id}:1:$it","season":1,"episode":$it,"title":"Part $it","overview":"$about","thumbnail":"${link(it + 1, "background")}"}""" }},
                ${(1..2).joinToString { """{"id":"${m.id}:2:$it","season":2,"episode":$it,"title":"Return $it","thumbnail":"${link(it + 3, "background")}"}""" }}]}}"""
            }
            "/stream/" in path -> """{"streams":[$streams]}"""
            "search=" in path -> list(items.filter { it.title.contains(path.substringAfter("search=").substringBefore(".json"), true) })
            "/catalog/" in path -> list(if ("/b" in path.substringAfter("/catalog/")) items.reversed() else items)
            else -> """{"id":"org.example.addon","version":"1.0.0","name":"Example","resources":["catalog","meta","stream"],"types":["series"],"idPrefixes":["tt"],
                "catalogs":[{"type":"series","id":"a","name":"Popular","extra":[{"name":"search"}]},{"type":"series","id":"b","name":"New this week"}]}"""
        }
    }

    @AfterTest fun stop() { server.stop(0); HomeState.rows = null; HomeState.picked = null; HomeState.heroId = null; HomeState.error = null }

    private var tag = ""
    private fun DesktopComposeUiTest.shot(name: String) {
        val to = System.getenv("MB_SHOTS") ?: return
        val image = onAllNodes(isRoot()).onFirst().captureToImage()
        File(to, "w-$name$tag.png").writeBytes(Image.makeFromBitmap(image.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
    }

    /** Lets time go by for animations, and pictures arrive. */
    private fun DesktopComposeUiTest.pass(ms: Long = 640) = repeat(2) { mainClock.advanceTimeBy(ms / 2); waitForIdle(); Thread.sleep(120) }
    private fun DesktopComposeUiTest.until(what: SemanticsMatcher) = try { waitUntil(what.description, 15_000) { onAllNodes(what).fetchSemanticsNodes().isNotEmpty() } } catch (e: androidx.compose.ui.test.ComposeTimeoutException) { shot("stuck"); throw e }
    private fun SemanticsNodeInteraction.tap(t: DesktopComposeUiTest) { performMouseInput { moveTo(center); press(); release() }; t.pass() }
    private fun DesktopComposeUiTest.away() { onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(width - 5f, height - 5f)) }; pass() }

    private fun app(mode: ThemeMode = ThemeMode.DARK, black: Boolean = false, width: Int = 1360, height: Int = 860, block: DesktopComposeUiTest.(AppContainer) -> Unit) {
        val c = AppContainer(Files.createTempDirectory("mblook").toFile())
        runBlocking {
            c.addons.add("$base/manifest.json")
            c.library.record(WatchEntry(items[0], "tt0:1:3", "S1 · E3", 600_000, 1_440_000, 2L))
            c.library.record(WatchEntry(items[1], "tt1:1:4", "S1 · E4", 900_000, 1_440_000, 3L))
            listOf(4, 5, 2).forEach { c.library.toggleWatchlist(items[it]) }
        }
        runDesktopComposeUiTest(width, height, testTimeout = 3.minutes) {
            setContent { CompositionLocalProvider(LocalContainer provides c) { MaterialBoxTheme(mode, black) { Surface { Main() } } } }
            until(hasText("Popular", substring = true))
            pass()
            block(c)
        }
    }

    private fun DesktopComposeUiTest.pixel(x: Int, y: Int) = onAllNodes(isRoot()).onFirst().captureToImage().toPixelMap()[x, y]

    /** Every page, as in the TV app: the title you're on gives the page its picture and colour. */
    private fun DesktopComposeUiTest.tour() {
        shot("home")
        val before = pixel(98, 500)
        onAllNodes(hasContentDescription("Low Tide")).onFirst().performMouseInput { moveTo(center) }; pass()
        assertEquals("Low Tide", HomeState.picked?.item?.title)
        shot("home-hover")
        assertTrue(pixel(98, 500) != before, "the page keeps the last title's colour")
        onNodeWithContentDescription("Home").performMouseInput { moveTo(center) }; pass()
        shot("rail")
        onNodeWithText("Library").tap(this); away(); until(hasText("Watchlist · Shows")); shot("library")
        onNodeWithText("History").tap(this); away(); shot("history")
        onNodeWithContentDescription("Search").tap(this); away(); shot("search")
        onNode(hasSetTextAction()).performTextReplacement("t"); onNode(hasSetTextAction()).performKeyInput { pressKey(Key.Enter) }; until(hasText("Kestrel")); pass(); shot("found")
        onNodeWithContentDescription("Settings").tap(this); away(); shot("settings")
        onNodeWithText("Playback").tap(this); away(); shot("settings-playback")
        onNodeWithContentDescription("Home").tap(this); away()
        onAllNodes(hasContentDescription("Paper Crown") and hasClickAction()).onFirst().tap(this)
        until(hasText("4. Part 4")); away(); shot("title")
        onNodeWithText("Resume S1 · E4").tap(this); until(hasText("58.2 GB", substring = true)); away(); shot("streams")
    }

    @Test fun dark() = app { tag = ""; tour()
        // Esc closes the streams first, then the page.
        onRoot().performKeyInput { pressKey(Key.Escape) }; pass()
        assertEquals(0, onAllNodesWithText("58.2 GB", substring = true).fetchSemanticsNodes().size)
        onNodeWithText("Season 2").tap(this); until(hasText("1. Return 1"))
        onRoot().performKeyInput { pressKey(Key.Escape) }; pass(); until(hasText("Popular", substring = true))
    }

    /** The other looks are slow to draw without a graphics card, so they're only walked through for pictures. */
    private val forPictures = System.getenv("MB_SHOTS") != null
    @Test fun black() = if (!forPictures) Unit else app(black = true) { tag = "-black"; tour() }
    @Test fun light() = if (!forPictures) Unit else app(ThemeMode.LIGHT) { tag = "-light"; tour() }
    @Test fun small() = if (!forPictures) Unit else app(width = 960, height = 640) { tag = "-small"; tour() }
    @Test fun large() = if (!forPictures) Unit else app(width = 1920, height = 1080) { tag = "-large"; tour() }

    /** A click beside the streams closes them; one between two streams doesn't. */
    @Test fun clickingBesideTheStreams() = app {
        onAllNodes(hasContentDescription("Paper Crown") and hasClickAction()).onFirst().tap(this)
        until(hasText("Resume S1 · E4")); onNodeWithText("Resume S1 · E4").tap(this); until(hasText("58.2 GB", substring = true))
        onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(width - 300f, height - 12f)); press(); release() }; pass()
        assertTrue(onAllNodesWithText("58.2 GB", substring = true).fetchSemanticsNodes().isNotEmpty())
        onAllNodes(isRoot()).onFirst().performMouseInput { moveTo(Offset(240f, height - 60f)); press(); release() }; pass()
        assertEquals(0, onAllNodesWithText("58.2 GB", substring = true).fetchSemanticsNodes().size)
        until(hasText("4. Part 4"))
    }

    /** The banner goes back to its own titles some time after the mouse has left the cards. */
    @Test fun theBannerCarriesOn() = app {
        onAllNodes(hasContentDescription("Low Tide")).onFirst().performMouseInput { moveTo(center) }; pass()
        mainClock.advanceTimeBy(8_000); waitForIdle()
        assertEquals("Low Tide", HomeState.picked?.item?.title)
        away(); mainClock.advanceTimeBy(8_000); waitForIdle()
        assertEquals(null, HomeState.picked)
    }

    @Test fun castAndSimilarTitles() = runDesktopComposeUiTest(1200, 1000) {
        val opened = mutableListOf<String>()
        val extra = ExtraInfo(
            cast = names.take(8).mapIndexed { i, n -> Person("$n Lane", "Captain $i", if (i % 3 == 1) null else link(i, "poster")) },
            similar = names.mapIndexed { i, n -> RelatedTitle(i, false, n, link(i, "poster"), null, "2020", false) },
            directors = listOf("Moss Ferry"), facts = listOf("Status" to "Returning series", "First aired" to "4 March 2024"),
        )
        val c = AppContainer(Files.createTempDirectory("mblook").toFile())
        setContent { CompositionLocalProvider(LocalContainer provides c) { MaterialBoxTheme(ThemeMode.DARK, false) { Surface {
            androidx.compose.foundation.layout.Column { MoreAbout(Details(items[2], "movie", null, null, null, null, null, emptyList(), null, emptyList(), null), extra) { opened += it.title } }
        } } } }
        pass(); shot("about")
        onNodeWithContentDescription("Kestrel").tap(this)
        assertEquals(listOf("Kestrel"), opened)
    }
}
