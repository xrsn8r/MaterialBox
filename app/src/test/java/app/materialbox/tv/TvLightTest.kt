package app.materialbox.tv

import app.materialbox.ui.PageLight
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsFocused
import org.junit.Assert.assertEquals
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocusable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.dataStore
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.MaterialBoxTheme
import app.materialbox.ui.components.isInk
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/** The TV app with pictures in it, and a small addon behind it. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvLightTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<MaterialBoxApp>()
    private val addon = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    private val names = listOf("Saltwind", "Paper Crown", "The Long Orchard", "Kestrel", "Low Tide", "Night Ferry", "Glasshouse", "Embers", "North Line", "Small Hours")
    /** Pictures to look at the pages with, if there's a folder of them. */
    private val folder = System.getenv("MB_ART")?.let(::File)?.takeIf { it.isDirectory }
    private val art = folder?.list().orEmpty().map { it.substringBeforeLast('-') }.distinct().sorted()
    private fun picture(i: Int, kind: String) = "art://${art.getOrNull(i % art.size.coerceAtLeast(1)) ?: i}-$kind"
    private val items = names.mapIndexed { i, n ->
        MediaItem("tt$i", "series", MediaKind.SERIES, n, picture(i, "poster"), picture(i, "background"),
            "Two sisters come home to run the last ferry on the coast, and find that the harbour has kept more of the family's secrets than they have.",
            "2024", logo = if (art.isEmpty()) null else picture(i, "logo"), genres = listOf("Drama", "Mystery"), rating = "8.4")
    }
    private val meta = """{"meta":{"id":"tt1","type":"series","name":"Paper Crown","description":"${items[1].description}","background":"${items[1].background}",
        ${items[1].logo?.let { "\"logo\":\"$it\"," }.orEmpty()}"releaseInfo":"2024","runtime":"52 min","imdbRating":"8.4","genres":["Drama","Mystery"],
        "videos":[${(1..6).joinToString { """{"id":"tt1:1:$it","season":1,"episode":$it,"title":"Part $it","thumbnail":"${picture(it + 1, "background")}"}""" }}]}}"""

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before fun start() {
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(app).components {
            add(coil3.intercept.Interceptor { chain ->
                val name = chain.request.data.toString().substringAfter("//")
                if (slow && "background" in name) kotlinx.coroutines.awaitCancellation()
                val bmp = folder?.let { BitmapFactory.decodeFile(File(it, name).path) } ?: Bitmap.createBitmap(320, 200, Bitmap.Config.ARGB_8888).also {
                    val hue = (name.substringBefore('-').toIntOrNull() ?: 0) * 47f
                    fun c(d: Float) = Color.hsv((hue + d) % 360, 0.7f, 0.8f).toArgb()
                    Canvas(it).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 320f, 200f, c(0f), c(30f), Shader.TileMode.CLAMP) })
                }
                SuccessResult(bmp.asImage(), chain.request, DataSource.MEMORY)
            })
        }.build())
        thread(isDaemon = true) {
            while (!addon.isClosed) runCatching {
                addon.accept().use { s ->
                    val path = s.getInputStream().bufferedReader().run { val first = readLine(); while (!readLine().isNullOrEmpty()) Unit; first }.split(' ')[1]
                    val body = (if ("/meta/" in path) meta else MANIFEST).toByteArray()
                    s.getOutputStream().run { write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray()); write(body); flush() }
                }
            }
        }
        val url = "http://127.0.0.1:${addon.localPort}/manifest.json"
        runBlocking {
            app.dataStore.edit {
                it.clear()
                it[stringSetPreferencesKey("addon_urls")] = setOf(url)
                it[stringPreferencesKey("manifest:$url")] = MANIFEST
            }
            app.container.homeCache.write(listOf(url), listOf(HomeRow("Popular", items, "a"), HomeRow("New this week", items.reversed(), "b")))
            app.container.library.record(WatchEntry(items[0], "v0", "S1 · E3", 600_000, 1_440_000, 2L))
            app.container.library.record(WatchEntry(items[2], "v2", "S2 · E1", 900_000, 1_440_000, 1L))
            app.container.library.setWatchlisted(items[4], true); app.container.library.setWatchlisted(items[5], true)
        }
    }

    /** Settings stay in memory from one test to the next, so nothing is left in them. */
    @After fun stop() { addon.close(); runBlocking { app.dataStore.edit { it.clear() } } }

    private fun shot(name: String) = compose.onRoot().captureToImage().asAndroidBitmap().also { bmp ->
        System.getenv("MB_SHOTS")?.let { dir -> File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun pass(ms: Long = 1_500) = repeat(4) { compose.mainClock.advanceTimeBy(ms / 4); compose.waitForIdle(); Thread.sleep(60) }
    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; pass() }
    private fun until(text: String) = try {
        compose.waitUntil(15_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        val seen = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString() }
        throw AssertionError("No \"$text\" on screen: $seen", e)
    }

    /** Wide pictures never arrive. */
    @Volatile private var slow = false
    private val light = PageLight()
    private lateinit var back: androidx.activity.OnBackPressedDispatcher

    private fun show(black: Boolean) {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                val input = androidx.compose.ui.platform.LocalInputModeManager.current
                androidx.compose.runtime.LaunchedEffect(Unit) { input.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = black) { TvRoot(light) }
            }
        }
        until("Popular")
        // The app puts focus on a card by itself first.
        compose.waitUntil(15_000) { compose.onAllNodes(isFocused() and hasText("·", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        pass()
    }

    @Test fun thePageWearsTheColourOfTheTitle() {
        show(black = false)
        compose.onNode(hasText("S1 · E3", substring = true) and isFocusable()).requestFocus(); pass()
        val first = shot("lit-home")
        val old = compose.runOnIdle { light.now.page }
        compose.onNode(hasText("S2 · E1", substring = true) and isFocusable()).requestFocus(); pass()
        // The colour is read from the poster on another thread, which can take a while on a busy machine.
        compose.waitUntil(20_000) { compose.mainClock.advanceTimeByFrame(); light.now.page != old && light.now.page == light.tones.page }
        val second = shot("lit-home-2")
        // Beside the text, where there's only the page.
        assertNotEquals(first.getPixel(150, 40), second.getPixel(150, 40))
        press(Key.DirectionDown); shot("lit-home-3")
        press(Key.DirectionRight); press(Key.DirectionCenter)
        until("Part 1"); pass(); shot("lit-details")
        press(Key.DirectionDown); shot("lit-episodes")
        // As if another title had been opened from there: Home goes back to its own.
        val other = compose.runOnIdle { light.also { it.item = items[7] } }; pass()
        compose.runOnIdle { back.onBackPressed() }; until("Popular"); pass(3_000); shot("lit-back")
        compose.runOnIdle { assertTrue("Home shows ${other.item?.title}", other.item?.title in listOf("Saltwind", "The Long Orchard", "Paper Crown")) }
    }

    /** It used to wait for the artwork, about a second on a TV box. */
    @Test fun theColourDoesNotWaitForTheArtwork() {
        slow = true
        show(black = false)
        compose.onNode(hasText("S1 · E3", substring = true) and isFocusable()).requestFocus(); pass()
        val before = compose.runOnIdle { light.now.page }
        compose.mainClock.autoAdvance = false
        compose.onNode(hasText("S2 · E1", substring = true) and isFocusable()).requestFocus()
        repeat(20) { compose.mainClock.advanceTimeByFrame() } // about a third of a second
        assertNotEquals(before, light.now.page)
        assertEquals("It has got there", light.tones.page, light.now.page)
        compose.mainClock.autoAdvance = true
    }

    @Test fun theAppStartsOnTheTitleToContinueAndComesBackToWhereYouWere() {
        show(black = false)
        // The first one, with the side bar closed.
        compose.onNode(hasText("S2 · E1", substring = true) and isFocusable()).assertIsFocused()
        compose.onAllNodesWithText("Library").assertCountEquals(0)
        shot("lit-start")
        press(Key.DirectionDown); press(Key.DirectionDown); press(Key.DirectionRight)
        val there = compose.runOnIdle { light.item!!.title }
        press(Key.DirectionCenter); until("Part 1"); pass()
        compose.runOnIdle { back.onBackPressed() }; until("New this week"); pass(3_000); shot("lit-return")
        assertEquals(there, compose.runOnIdle { light.item!!.title })
        compose.onAllNodesWithText("Library").assertCountEquals(0)
        assertEquals("A card has focus", 1, compose.onAllNodes(isFocused()).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("Home").assertIsNotFocused()
        press(Key.DirectionRight)
        assertNotEquals(there, compose.runOnIdle { light.item!!.title })
    }

    @Test fun pureBlackStaysBlackAtTheFoot() {
        show(black = true)
        compose.onNode(hasText("S1 · E3", substring = true) and isFocusable()).requestFocus(); pass()
        val page = shot("lit-black")
        assertTrue("The page ends in black", Color(page.getPixel(4, page.height - 2)).let { maxOf(it.red, it.green, it.blue) } < 0.03f)
        repeat(2) { press(Key.DirectionLeft) }; repeat(2) { press(Key.DirectionDown) }; shot("lit-rail")
        press(Key.DirectionRight); shot("lit-library")
    }

    @Test fun onlyBlackLogosAreDrawnInWhite() {
        fun logo(vararg colours: Long) = IntArray(100) { if (it % 2 == 0) 0 else colours[it / 2 % colours.size].toInt() }
        assertTrue(isInk(logo(0xFF000000, 0xFF202020)))
        assertFalse(isInk(logo(0xFFFFFFFF, 0xFF000000)))
        assertFalse(isInk(logo(0xFF600010)))
        assertFalse(isInk(IntArray(10)))
    }

    private companion object {
        const val MANIFEST = """{"id":"t","version":"1.0.0","name":"Test","resources":["catalog","meta"],"types":["series"],"idPrefixes":["tt"],"catalogs":[{"type":"series","id":"top","name":"Top"}]}"""
    }
}
