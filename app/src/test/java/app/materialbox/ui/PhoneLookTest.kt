package app.materialbox.ui

import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.longClick
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import androidx.compose.ui.test.isDialog
import app.materialbox.common.Family
import org.robolectric.Shadows.shadowOf
import org.robolectric.Robolectric
import android.os.Bundle
import android.net.Uri
import android.content.pm.SigningInfo
import android.content.pm.Signature
import android.content.pm.PackageInfo
import android.content.pm.ApplicationInfo
import android.content.ContentValues
import android.content.ContentProvider
import app.materialbox.common.LocalSheetBackdrop
import app.materialbox.common.SheetBackdrop
import app.materialbox.common.pureBlack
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
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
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
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.SuccessResult
import kotlinx.coroutines.runBlocking
import org.junit.After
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
import java.net.URLDecoder
import kotlin.concurrent.thread

/** The whole phone app, with pictures in it and a small addon behind it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w412dp-h892dp-night-xxhdpi")
class PhoneLookTest {
    @get:Rule val compose = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<MaterialBoxApp>()
    private val addon = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))

    private val names = listOf("Saltwind", "Paper Crown", "The Long Orchard", "Kestrel", "Low Tide", "Night Ferry", "Glasshouse", "Embers", "North Line", "Small Hours")
    private val genres = listOf("Drama", "Mystery", "Fantasy", "Horror", "Action", "Romance", "Sci-Fi", "Animation")
    /** Pictures to look at the pages with, if there's a folder of them. */
    private val folder = System.getenv("MB_ART")?.let(::File)?.takeIf { it.isDirectory }
    private val art = folder?.list().orEmpty().map { it.substringBeforeLast('-') }.distinct().sorted()
    private fun picture(i: Int, kind: String) = "art://${art.getOrNull(i % art.size.coerceAtLeast(1)) ?: i}-$kind"
    private val items = names.mapIndexed { i, n ->
        MediaItem("tt$i", "series", if (i % 3 == 2) MediaKind.MOVIE else MediaKind.SERIES, n, picture(i, "poster"), picture(i, "background"),
            "Two sisters come home to run the last ferry on the coast, and find that the harbour has kept more of the family's secrets than they have.",
            "2024", logo = if (art.isEmpty()) null else picture(i, "logo"), genres = listOf(genres[i % 8], genres[(i + 3) % 8]), rating = "8.4")
    }
    private val meta = """{"meta":{"id":"tt1","type":"series","name":"Paper Crown","description":"${items[1].description}","background":"${items[1].background}","poster":"${items[1].poster}",
        ${items[1].logo?.let { "\"logo\":\"$it\"," }.orEmpty()}"releaseInfo":"2024","runtime":"52 min","imdbRating":"8.4","genres":["Drama","Mystery"],
        "videos":[${(1..9).joinToString { """{"id":"tt1:1:$it","season":1,"episode":$it,"title":"Part $it","thumbnail":"${picture(it + 1, "background")}"}""" }},
        ${(1..2).joinToString { """{"id":"tt1:2:$it","season":2,"episode":$it,"title":"Return $it","thumbnail":"${picture(it + 3, "background")}"}""" }}]}}"""
    private val streams = listOf(
        "4K" to "🎥 BluRay Remux HEVC DV 🎧 TrueHD Atmos 7.1 📦 58.2 GB", "4K" to "🎥 WEB-DL HEVC DV 🎧 Atmos 5.1 📦 8.2 GB ⚡", "1080p" to "🎥 BluRay HEVC 10-bit 🎧 DTS 5.1 📦 3.4 GB ⚡",
        "1080p" to "🎥 WEB-DL AVC 🎧 AAC 📦 2.1 GB", "720p" to "🎥 WEB-DL AVC 🎧 AAC 📦 900 MB ⚡",
    ).joinToString { (q, d) -> """{"name":"$q","description":"🎬 Paper Crown $q\n$d","url":"http://127.0.0.1:1/$q.mkv"}""" }

    private fun answer(path: String) = when {
        "/meta/" in path -> meta
        "/stream/" in path -> """{"streams":[$streams]}"""
        "search=" in path -> """{"metas":[${items.filter { it.title.contains(path.substringAfter("search=").substringBefore(".json"), true) || it.genres[0] == "Drama" }.joinToString { m ->
            """{"id":"${m.id}","type":"series","name":"${m.title}","poster":"${m.poster}","background":"${m.background}","description":"${m.description}","releaseInfo":"2024","imdbRating":"8.4","genres":["${m.genres[0]}"]${m.logo?.let { ",\"logo\":\"$it\"" }.orEmpty()}}"""
        }}]}"""
        else -> MANIFEST
    }

    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before fun start() {
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(app).components {
            add(coil3.intercept.Interceptor { chain ->
                val name = chain.request.data.toString().substringAfter("//")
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
                    val body = answer(URLDecoder.decode(path, "UTF-8")).toByteArray()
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
            app.container.library.record(WatchEntry(items[1], "tt1:1:4", "S1 · E4", 900_000, 1_440_000, 3L))
            app.container.library.setWatchlisted(items[4], true); app.container.library.setWatchlisted(items[5], true); app.container.library.setWatchlisted(items[2], true)
        }
    }

    /** Settings stay in memory from one test to the next, so nothing is left in them. */
    @After fun stop() { addon.close(); runBlocking { app.dataStore.edit { it.clear() } } }

    private var tag = ""
    private fun shot(name: String) = System.getenv("MB_SHOTS")?.let { dir ->
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "p-$name$tag.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun pass(ms: Long = 1_500) = repeat(4) { compose.mainClock.advanceTimeBy(ms / 4); compose.waitForIdle(); Thread.sleep(60) }
    private fun until(what: androidx.compose.ui.test.SemanticsMatcher) = try {
        compose.waitUntil(15_000) { compose.onAllNodes(what).fetchSemanticsNodes().isNotEmpty() }
    } catch (e: androidx.compose.ui.test.ComposeTimeoutException) {
        val seen = compose.onAllNodes(hasText("", substring = true)).fetchSemanticsNodes().map { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString() }
        throw AssertionError("No ${what.description} on screen: $seen", e)
    }
    private fun back() { compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }; pass() }

    private fun show(mode: ThemeMode, black: Boolean, glass: Boolean = false) {
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container, LocalSheetBackdrop provides androidx.compose.runtime.remember { SheetBackdrop() }) {
                MaterialBoxTheme(mode, pureBlack = black, glass = glass) { AppRoot(null, {}) }
            }
        }
        until(hasContentDescription("Continue Paper Crown"))
        pass()
    }

    private fun tour() {
        shot("home")
        compose.onNodeWithContentDescription("Show Saltwind").performClick(); pass()
        if (compose.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) { compose.onNodeWithText("Not now").performClick(); pass() }
        shot("home-2")
        compose.onNodeWithContentDescription("Continue Saltwind").assertExists()
        compose.onNodeWithContentDescription("Show Paper Crown").performClick(); pass()
        compose.onNodeWithContentDescription("Library").performClick(); pass()
        until(hasContentDescription("Low Tide")); shot("library")
        compose.onNodeWithText("History").performClick(); pass(); shot("history")
        compose.onNodeWithContentDescription("Search").performClick(); pass()
        until(hasText("Browse by genre")); shot("search")
        compose.onAllNodesWithText("Titles", substring = true).fetchSemanticsNodes()
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("kestrel")
        until(hasText("Best match", substring = true)); pass(); shot("found")
        compose.onNodeWithContentDescription("Settings").performClick(); pass(); shot("settings")
        for (page in listOf("Appearance", "Subtitles", "Playback")) {
            compose.onNodeWithText(page).performClick(); pass(); shot("settings-" + page.lowercase())
            compose.onNodeWithContentDescription("Back").performClick(); pass()
        }
        compose.onNodeWithContentDescription("Home").performClick(); pass()
        compose.onNodeWithText("Two sisters", substring = true).performClick(); pass()
        until(hasText("Resume S1", substring = true)); pass(); shot("title")
        compose.onRoot().performTouchInput { swipeUp(endY = height * 0.45f) }; pass(); shot("title-2")
        compose.onNodeWithText("Details").performClick(); pass(); shot("title-details")
        compose.onNodeWithText("Season 1").performClick(); pass()
        compose.onNodeWithText("2. Part 2", useUnmergedTree = true).performClick()
        until(hasText("Which quality?")); pass(); shot("quality")
        compose.onNodeWithText("Good", useUnmergedTree = true).performClick(); pass(); shot("quality-2")
        compose.onNodeWithText("3.4 GB", substring = true).assertExists()
    }

    @Test fun dark() { show(ThemeMode.DARK, false); tour() }
    @Test fun black() { tag = "-black"; show(ThemeMode.DARK, true); tour() }
    @Test @Config(qualifiers = "w412dp-h892dp-notnight-xxhdpi") fun light() { tag = "-light"; show(ThemeMode.LIGHT, false); tour() }

    /** The Liquid glass style, which has a Home, a bar and Settings of its own. */
    @Test fun glass() {
        tag = "-glass"; show(ThemeMode.LIGHT, false, glass = true)
        if (compose.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) { compose.onNodeWithText("Not now").performClick(); pass() }
        shot("home")
        // The bar folds as the page moves down, and unfolds on the way back.
        compose.onRoot().performTouchInput { swipeUp(startY = height * 0.7f, endY = height * 0.4f) }; pass()
        if (compose.onAllNodesWithText("Not now").fetchSemanticsNodes().isNotEmpty()) { compose.onNodeWithText("Not now").performClick(); pass() }
        shot("home-2")
        compose.onNodeWithContentDescription("Show tabs").performClick(); pass()
        compose.onNodeWithContentDescription("Library").performClick(); pass()
        until(hasContentDescription("Low Tide")); shot("library")
        compose.onNodeWithContentDescription("Sort and filter").performClick(); pass()
        compose.onNodeWithText("Not started").assertExists(); compose.onNodeWithText("Not started").performClick(); pass()
        compose.onNodeWithContentDescription("Search").performClick(); pass()
        until(hasText("Browse by genre")); shot("search")
        compose.onNode(androidx.compose.ui.test.hasSetTextAction()).performTextInput("kestrel")
        until(hasText("Best match", substring = true)); pass(); shot("found")
        // Beside the field, the button leads back to the tab before Search.
        compose.onNodeWithContentDescription("Library").performClick(); pass()
        until(hasContentDescription("Low Tide"))
        compose.onNodeWithContentDescription("Settings").performClick(); pass(); shot("settings")
        for (page in listOf("Appearance", "Subtitles", "Playback")) {
            compose.onNodeWithText(page).performClick(); pass(); shot("settings-" + page.lowercase())
            compose.onNodeWithContentDescription("Back").performClick(); pass()
        }
        compose.onNodeWithContentDescription("Home").performClick(); pass()
        compose.onRoot().performTouchInput { swipeDown(startY = height * 0.4f, endY = height * 0.8f) }; pass()
        compose.onAllNodes(hasContentDescription("Add to watchlist") or hasContentDescription("Remove from watchlist")).fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        compose.onNodeWithContentDescription("Continue Paper Crown").performTouchInput { longClick() }; pass(); sheet("continue-glass")
        compose.onNodeWithText("Details and episodes").performClick(); pass()
        until(hasText("Resume S1", substring = true)); pass(); shot("title")
        compose.onRoot().performTouchInput { swipeUp(endY = height * 0.35f) }; pass(); shot("title-2")
    }

    private companion object {
        const val MANIFEST = """{"id":"t","name":"Test","version":"1.0.0","resources":["catalog","meta","stream"],"types":["series"],"idPrefixes":["tt"],
            "catalogs":[{"type":"series","id":"top","name":"Popular","genres":["Drama","Mystery","Fantasy","Horror","Action","Romance","Sci-Fi","Animation"],"extra":[{"name":"search"},{"name":"genre","options":["Drama","Mystery","Fantasy","Horror","Action","Romance","Sci-Fi","Animation"]}]}]}"""
    }

    /** Puts MB Music on the phone, signed in to nothing I can reach. */
    private fun withMusic() {
        for (id in listOf(app.packageName, "app.materialbox.music", "app.materialbox.books")) shadowOf(app.packageManager).installPackage(PackageInfo().apply {
            packageName = id; applicationInfo = ApplicationInfo().apply { packageName = id }
            signingInfo = SigningInfo(1, listOf(Signature(byteArrayOf(7))), null, null); @Suppress("DEPRECATION") signatures = arrayOf(Signature(byteArrayOf(7)))
        })
        Robolectric.buildContentProvider(MusicApp::class.java).create("app.materialbox.music.family")
        Robolectric.buildContentProvider(BooksApp::class.java).create("app.materialbox.books.family")
    }
    class BooksApp : ContentProvider() {
        override fun call(method: String, arg: String?, extras: Bundle?) = if (method == Family.BOOK && arg == "Paper Crown") Bundle().apply { putString("book", "The Paper Crown") } else null
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }
    class MusicApp : ContentProvider() {
        override fun call(method: String, arg: String?, extras: Bundle?) =
            if (method == Family.ACCOUNT) Bundle().apply { putString("server", "http://127.0.0.1:1"); putString("profile", "me"); putString("name", "Alex"); putLong("color", 0xFF2563EB); putString("avatar", "fox"); putBoolean("aiKey", true) } else null
        override fun onCreate() = true
        override fun query(uri: Uri, p: Array<String>?, s: String?, a: Array<String>?, o: String?) = null
        override fun getType(uri: Uri) = null
        override fun insert(uri: Uri, values: ContentValues?) = null
        override fun delete(uri: Uri, s: String?, a: Array<String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, s: String?, a: Array<String>?) = 0
    }
    private fun sheet(name: String) = System.getenv("MB_SHOTS")?.let { dir ->
        val bmp = compose.onNode(isDialog()).captureToImage().asAndroidBitmap()
        File(dir, "p-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** The offer to continue, the way to MB Music from Settings, and a title's soundtrack. */
    @Test fun withMusicNextToIt() {
        withMusic(); show(ThemeMode.DARK, false)
        until(hasText("Continue as Alex?")); pass(); sheet("family-offer")
        compose.onNodeWithText("Not now").performClick(); pass()
        compose.onNodeWithText("Continue as Alex?").assertDoesNotExist()
        // The next one had to wait for it.
        until(hasText("Keep playback and downloads running")); compose.onNodeWithText("Not now").performClick(); pass()
        compose.onNodeWithContentDescription("Settings").performClick(); pass(); shot("family-settings")
        compose.onNodeWithContentDescription("Your apps").performClick(); pass(); until(hasText("You're here")); sheet("family-apps")
        compose.onNodeWithText("MB Music").performClick(); pass()
        shadowOf(app).nextStartedActivity.let { assertEquals("app.materialbox.music", it.component?.packageName) }
        compose.onNodeWithContentDescription("Home").performClick(); pass()
        // Every title has this text, and the addon calls all of them Paper Crown.
        if (compose.onAllNodes(hasContentDescription("Show Paper Crown")).fetchSemanticsNodes().isNotEmpty()) { compose.onNodeWithContentDescription("Show Paper Crown").performClick(); pass() }
        until(hasContentDescription("Continue Paper Crown"))
        compose.onNodeWithText("Two sisters", substring = true).performClick(); pass()
        until(hasText("Soundtrack")); until(hasText("Read the book")); shot("family-title")
        compose.onNodeWithText("Read the book").performClick(); pass()
        shadowOf(app).nextStartedActivity.let { assertEquals("app.materialbox.books", it.component?.packageName); assertEquals("Paper Crown", it.getStringExtra(Family.TITLE)) }
        compose.onNodeWithText("Soundtrack").performClick(); pass()
        shadowOf(app).nextStartedActivity.let {
            assertEquals(Family.OPEN, it.action); assertEquals("Paper Crown", it.getStringExtra(Family.TITLE)); assertTrue(it.getBooleanExtra(Family.SHOW, false))
            assertTrue(it.getStringExtra(Family.ITEM), "tt1" in it.getStringExtra(Family.ITEM)!!)
        }
    }
}
