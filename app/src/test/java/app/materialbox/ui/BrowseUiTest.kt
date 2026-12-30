package app.materialbox.ui

import app.materialbox.common.NavBarItem
import app.materialbox.common.pureBlack
import app.materialbox.ui.screens.suggestionRows
import app.materialbox.ui.screens.NoteCard
import app.materialbox.ui.screens.ModelList
import app.materialbox.ui.screens.ForYouPage
import app.materialbox.ui.screens.AnswerPage
import app.materialbox.ui.components.UiState
import app.materialbox.data.ai.SuggestionsRepository
import app.materialbox.data.ai.PickRow
import app.materialbox.data.ai.Pick
import app.materialbox.data.ai.AiModel
import androidx.compose.foundation.lazy.LazyColumn
import kotlinx.coroutines.runBlocking
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import app.materialbox.ui.screens.SettingsScreen
import app.materialbox.ui.screens.SettingsCategory
import app.materialbox.ui.screens.LibraryScreen
import app.materialbox.ui.components.ScreenTitle
import app.materialbox.ui.components.Deck
import app.materialbox.ui.components.deckOf
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.Alignment
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.test.onAllNodesWithContentDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.screens.BrowsePage
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.request.SuccessResult
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xxhdpi")
class BrowseUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<MaterialBoxApp>()

    /** Stands in for artwork: a gradient whose colours come from the address. */
    @OptIn(coil3.annotation.DelicateCoilApi::class)
    @Before fun fakeArtwork() {
        SingletonImageLoader.setUnsafe(
            ImageLoader.Builder(app).components {
                add(coil3.intercept.Interceptor { chain ->
                    val h = (chain.request.data.hashCode() and 0xFFFF) % 360f
                    val bmp = Bitmap.createBitmap(320, 320, Bitmap.Config.ARGB_8888)
                    fun c(d: Float) = androidx.compose.ui.graphics.Color.hsv((h + d) % 360, 0.6f, 0.75f).toArgb()
                    Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 320f, 320f, c(0f), c(70f), Shader.TileMode.CLAMP) })
                    SuccessResult(bmp.asImage(), chain.request, DataSource.MEMORY)
                })
            }.build()
        )
    }

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private val names = listOf("The Apothecary Diaries", "Frieren", "Dandadan", "Spy x Family", "Severance", "Shogun", "Arcane", "Vinland Saga", "Fallout", "Andor", "Silo", "Pluto")
    private val items = names.mapIndexed { i, n -> MediaItem("tt$i", "series", MediaKind.SERIES, n, poster = "p$n", background = "b$n", year = "2024", genres = listOf("Drama", "Fantasy")) }

    @Test fun homeRowsArePostersWithARankedChart() {
        var opened: String? = null
        var menu = false
        var played = false
        val entry = WatchEntry(items[0], "v", "S1 · E3", 600_000, 1_440_000, 1L)
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                MaterialBoxTheme(ThemeMode.DARK) {
                    Surface {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Deck(deckOf(listOf(entry), items.drop(1).take(3)), onOpen = { opened = it.id }, onPlay = { played = true }, onMore = { menu = true })
                            MediaRow(HomeRow("Popular", items), { opened = it.id }, ranked = true)
                            MediaRow(HomeRow("New this week", items), { opened = it.id })
                        }
                    }
                }
            }
        }
        compose.waitForIdle()
        shot("home-rows")
        compose.onNodeWithContentDescription("Continue The Apothecary Diaries").performTouchInput { longClick() }
        assertEquals(true, menu)
        compose.onNodeWithContentDescription("Continue The Apothecary Diaries").performClick()
        assertEquals(true, played)
        compose.onAllNodesWithContentDescription("Frieren")[0].performClick()
        assertEquals("tt1", opened)
    }

    /** 2.3.0 crashed when Home got more or fewer cards while it was open. */
    @Test fun theDeckMayGrowAndShrinkWhileItsOpen() {
        val shown = androidx.compose.runtime.mutableStateOf(items.take(3))
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                MaterialBoxTheme(ThemeMode.DARK) { Surface { Deck(deckOf(emptyList(), shown.value), {}, {}, {}) } }
            }
        }
        compose.waitForIdle()
        for (n in listOf(4, 8, 2, 12, 1, 5)) { compose.runOnIdle { shown.value = items.takeLast(n) }; compose.waitForIdle() }
        compose.onAllNodes(androidx.compose.ui.test.isRoot())[0].assertExists()
    }

    @Test fun searchOpensAsABrowsePage() {
        var genre: String? = null
        compose.setContent {
            MaterialBoxTheme(ThemeMode.DARK) {
                Surface {
                    Column(Modifier.statusBarsPadding()) {
                        BrowsePage(
                            listOf("frieren", "one piece"), HomeRow("Popular now", items.take(10)),
                            listOf("Action", "Comedy", "Drama", "Fantasy", "Horror", "Romance", "Science fiction", "Sports", "Mystery"),
                            emptyMap(), 80.dp, {}, {}, {}, { genre = it }, {},
                        )
                    }
                }
            }
        }
        compose.waitForIdle()
        shot("browse")
        compose.onNodeWithText("Comedy").performClick()
        assertEquals("Comedy", genre)
    }

    /** Every tab side by side, to check they look like one app. */
    @Test fun allTabsShareOneDesign() {
        val tab = mutableIntStateOf(0)
        val mode = mutableStateOf(ThemeMode.DARK)
        runBlocking {
            app.container.library.record(WatchEntry(items[0], "v", "S1 · E3", 600_000, 1_440_000, 1L))
            items.drop(1).forEach { app.container.library.setWatchlisted(it, true) }
        }
        val nav = listOf("Home" to Icons.Rounded.Home, "Search" to Icons.Rounded.Search, "Library" to Icons.Rounded.VideoLibrary, "Settings" to Icons.Rounded.Settings).map { (n, i) -> NavBarItem(n, i, i) }
        val room = PaddingValues(bottom = 90.dp)
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                MaterialBoxTheme(mode.value, pureBlack = true) {
                    Surface(Modifier.fillMaxSize()) {
                        val haze = rememberHazeState()
                        Box {
                            Box(Modifier.fillMaxSize().hazeSource(haze)) {
                                when (tab.intValue) {
                                    0 -> Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                        Deck(deckOf(listOf(WatchEntry(items[0], "v", "S1 · E3", 600_000, 1_440_000, 1L)), items.take(3)), {}, {}, {})
                                        MediaRow(HomeRow("New this week", items), {})
                                    }
                                    1 -> Column(Modifier.statusBarsPadding()) {
                                        ScreenTitle("Search", Modifier.padding(horizontal = 16.dp))
                                        BrowsePage(
                                            listOf("frieren", "one piece"), HomeRow("Popular now", items.take(10)),
                                            listOf("Action", "Comedy", "Drama", "Fantasy", "Horror", "Romance", "Science fiction", "Sports", "Mystery"),
                                            emptyMap(), 80.dp, {}, {}, {}, {}, {},
                                        )
                                    }
                                    2 -> LibraryScreen(room, {}, {})
                                    3 -> SettingsScreen(room)
                                    else -> SettingsScreen(room, SettingsCategory.PLAYBACK)
                                }
                            }
                            FloatingNavBar(nav, listOf(0, 1, 2, 3, 3)[tab.intValue], {}, haze, Modifier.align(Alignment.BottomCenter))
                        }
                    }
                }
            }
        }
        for (m in listOf(ThemeMode.DARK, ThemeMode.LIGHT)) for (t in 0..4) {
            compose.runOnIdle { mode.value = m; tab.intValue = t }
            compose.waitForIdle()
            shot("all-${m.name.lowercase()}-$t")
            // Every page but Home (which opens on its artwork) starts with the same title.
            listOf(null, "Search", "Library", "Settings", "Playback")[t]?.let { title ->
                val at = compose.onAllNodesWithText(title)[0].fetchSemanticsNode().boundsInRoot
                if (t != 4) assertEquals("$title starts at the page margin", 16 * 3f, at.left, 1f)
            }
        }
    }

    @Test fun suggestionsShowReasonsAndCanBeTurnedDown() {
        val page = mutableIntStateOf(0)
        val saved = SuggestionsRepository.Saved(
            listOf(
                PickRow("For you", items.drop(1).take(4).map { Pick(it, "Quiet, bittersweet fantasy with the same patient storytelling you keep finishing.") }),
                PickRow("Because you liked Silo", items.takeLast(4).map { Pick(it, "Another slow-burn mystery.") }),
            ),
            System.currentTimeMillis() - 7_200_000, "Anthropic: Claude Haiku Latest", 0.0021,
        )
        val models = listOf(
            AiModel("~a/one-latest", "Maker: One Latest", 1e-7, 5e-7), AiModel("~b/two-latest", "Maker: Two Latest", 2e-6, 1e-5),
            AiModel("c/free", "Maker: Free", 0.0, 0.0), AiModel("d/auto", "Auto Router"),
        )
        var declined: String? = null
        var picked: String? = null
        var more = false
        runBlocking { app.container.suggestions.setModel(models[0]) }
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides app.container) {
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) {
                    Surface(Modifier.fillMaxSize()) {
                        when (page.intValue) {
                            0 -> ForYouPage(saved, SuggestionsRepository.Status.Idle, PaddingValues(), {}, {}, {}, { declined = it.title })
                            1 -> LazyColumn(Modifier.statusBarsPadding(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                item { ScreenTitle("Home", Modifier.padding(horizontal = 16.dp)) }
                                suggestionRows(saved, SuggestionsRepository.Status.Idle, {}) { more = true }
                            }
                            2 -> Column(Modifier.statusBarsPadding()) {
                                NoteCard("Ask AI", "“something cosy but a bit sad”", Modifier.padding(16.dp)) {}
                                AnswerPage(UiState.Ready(saved.rows[0].picks), 0.dp, {}, {})
                            }
                            3 -> SettingsScreen(PaddingValues(), SettingsCategory.SUGGESTIONS)
                            else -> Column(Modifier.statusBarsPadding()) { ModelList(models, "~a/one-latest") { picked = it.id } }
                        }
                    }
                }
            }
        }
        for (i in 0..4) { compose.runOnIdle { page.intValue = i }; compose.waitForIdle(); shot("ai-$i") }
        compose.onNodeWithText("Maker: Free").performClick()
        assertEquals("c/free", picked)
        compose.runOnIdle { page.intValue = 1 }
        compose.onNodeWithText("For you").performClick()
        assertEquals(true, more)
        compose.runOnIdle { page.intValue = 0 }
        compose.onNodeWithContentDescription("Show Dandadan").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Not interested in Dandadan").performClick()
        assertEquals("Dandadan", declined)
    }
}
