package app.materialbox.tv

import app.materialbox.ui.PageLight
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.onFirst
import kotlinx.coroutines.flow.first
import androidx.compose.ui.test.assertIsNotDisplayed
import app.materialbox.data.model.HomeRow
import app.materialbox.data.dataStore
import androidx.datastore.preferences.core.edit
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import app.materialbox.MaterialBoxApp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.ThemeMode
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.SkipSegment
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.TrackInfo
import app.materialbox.player.TrackType
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.MaterialBoxTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The TV app on a 1080p TV (960 × 540 dp at xhdpi, like the onn 4K's interface). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvTest {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String) {
        val dir = System.getenv("MB_SHOTS") ?: return
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun tv(content: @androidx.compose.runtime.Composable () -> Unit) {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        compose.setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                // A TV is in remote (keyboard) input mode, where buttons take D-pad focus.
                val inputMode = androidx.compose.ui.platform.LocalInputModeManager.current
                androidx.compose.runtime.LaunchedEffect(Unit) { inputMode.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard) }
                MaterialBoxTheme(ThemeMode.DARK, pureBlack = true) { content() }
            }
        }
    }

    /** A settings category in the left column (its page repeats the name as a heading). */
    private fun cat(name: String) = compose.onNode(androidx.compose.ui.test.hasClickAction() and hasText(name, substring = true) and androidx.compose.ui.test.hasText(name))

    private fun item(i: Int) = MediaItem("tt$i", "series", MediaKind.SERIES, "Show $i", year = "2024", genres = listOf("Drama", "Comedy"),
        description = "A long description of show $i that runs on for a while to see how the hero wraps text on a television.")

    @Test fun tvActivityLaunches() {
        val controller = Robolectric.buildActivity(TvActivity::class.java).setup()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(controller.get().isFinishing)
        controller.pause().stop().destroy()
    }

    @Test fun firstLaunchAsksToSignIn() {
        tv { TvRoot() }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Welcome to MaterialBox").assertExists() }.isSuccess }
        compose.onNodeWithText("Sign in with a code").assertExists()
        shot("tv-welcome")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun rowsMoveFocusWithTheDpad() {
        val items = (1..8).map(::item)
        var opened: String? = null
        tv {
            Box(Modifier.fillMaxSize()) {
                TvBackdrop(PageLight())
                Column {
                    Spacer(Modifier.height(150.dp))
                    TvRow("Continue watching", items.take(3), key = { it.id }) { m ->
                        TvContinueCard(WatchEntry(m, m.id, "S1 · E3", 600_000, 1_400_000, 0), onFocus = {}, onClick = {})
                    }
                    Spacer(Modifier.height(20.dp))
                    TvRow("Popular shows", items, key = { it.id }) { m -> TvPosterCard(m, onFocus = {}, onClick = { opened = m.id }) }
                }
            }
        }
        compose.onNodeWithText("Show 4").requestFocus()
        compose.onNodeWithText("Show 4").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithText("Show 5").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithText("Show 4").assertIsFocused()
        // OK on the remote opens the focused title.
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals("tt4", opened)
        shot("tv-rows")
    }

    @Test fun playerControlsRender() {
        val request = PlaybackRequest(item(1), "tt1:1:3", "S1 · E3", "Show 1", "https://example.invalid/v.mkv", emptyMap(), emptyList(), PlayerEngine.EXOPLAYER, 0)
        tv {
            Box(Modifier.fillMaxSize()) {
                val focus = remember { FocusRequester() }
                Controls(request, 754_000, seek = TvSeek(754_000, 904_000), segments = listOf(
                    SkipSegment(SkipSegment.Kind.OPENING, 60_000, 150_000), SkipSegment(SkipSegment.Kind.ENDING, 1_290_000, 1_380_000),
                ), duration = 1_420_000, playing = true, engine = PlayerEngine.EXOPLAYER, hasNext = true,
                    playFocus = focus, onToggle = {}, onSeek = { _, _ -> }, onMenu = {}, onNext = {}, onSwitchEngine = {})
            }
        }
        compose.onNodeWithText("Audio & subtitles").assertExists()
        compose.onNodeWithText("Next episode").assertExists()
        compose.onNodeWithText("+2:30").assertExists()
        shot("tv-player")
    }

    @Test fun seekingCountsFromWhereItStarted() {
        var s = TvSeek.step(null, 100_000, 1_000_000, forward = true, repeat = 0)
        assertEquals(TvSeek(100_000, 110_000), s)
        // Playback carries on underneath; the distance still counts from the first press.
        s = TvSeek.step(s, 101_000, 1_000_000, forward = true, repeat = 8)
        assertEquals(TvSeek(100_000, 140_000), s)
        assertEquals("+0:40", s.distance)
        s = TvSeek.step(s.copy(committed = true), 101_000, 1_000_000, forward = false, repeat = 0)
        assertEquals(TvSeek(140_000, 130_000), s)
        assertEquals("−0:10", s.distance)
        assertEquals(0L, TvSeek.step(null, 4_000, 1_000_000, forward = false, repeat = 0).to)
        assertEquals(999_000L, TvSeek.step(null, 998_000, 1_000_000, forward = true, repeat = 0).to)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun trackMenuOpensOnTheSubtitlesInUseAndStaysOpen() {
        var subs by androidx.compose.runtime.mutableStateOf(listOf(
            TrackInfo("1", "English", "English", true), TrackInfo("2", "Signs & Songs · English", "English", false), TrackInfo("3", "Spanish", "Spanish", false),
        ))
        var size by androidx.compose.runtime.mutableIntStateOf(100)
        var delay by androidx.compose.runtime.mutableLongStateOf(0L)
        tv {
            Box(Modifier.fillMaxSize()) {
                TvTrackMenu(listOf(TrackInfo("1", "Japanese", "Japanese", true), TrackInfo("2", "English", "English", false)), subs, size, delay,
                    onPick = { type, t -> if (type == TrackType.SUBTITLE) subs = subs.map { it.copy(selected = it.id == t?.id) } }, onSize = { size = it }, onDelay = { delay = it })
            }
        }
        compose.mainClock.advanceTimeBy(500)
        compose.waitForIdle()
        shot("tv-tracks")
        // One down from English is Signs & Songs.
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals("2", subs.single { it.selected }.id)
        compose.onNodeWithText("Signs & Songs").assertIsDisplayed()
        compose.onNodeWithContentDescription("Bigger").performClick()
        repeat(2) { compose.onNodeWithContentDescription("Earlier").performClick() }
        compose.waitForIdle()
        compose.onNodeWithText("110%").assertIsDisplayed()
        compose.onNodeWithText("0.5 s earlier").assertIsDisplayed()
        assertEquals(-500L, delay)
    }

    @Test fun phoneActivityHandsOverToTheTvAppOnATv() {
        val main = Robolectric.buildActivity(app.materialbox.MainActivity::class.java).setup().get()
        assertTrue(main.isFinishing)
        assertEquals(TvActivity::class.java.name, shadowOf(main).nextStartedActivity.component?.className)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun settingsCanBeReachedAndUsedWithTheRemote() {
        tv { TvRoot() }
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Not now").assertExists() }.isSuccess }
        compose.onNodeWithText("Not now").performClick()
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithContentDescription("Settings").assertExists() }.isSuccess }
        // Move down the side rail to Settings (the rail widens and shows labels while focused), then Right into the page.
        compose.onNodeWithContentDescription("Home").requestFocus()
        compose.waitForIdle()
        // It stays closed until the remote is used.
        compose.onNodeWithText("Library").assertDoesNotExist()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        compose.waitForIdle()
        compose.onNodeWithText("Library").assertExists()
        compose.onRoot().performKeyInput { repeat(3) { pressKey(Key.DirectionDown) } }
        compose.waitUntil(5_000) { runCatching { cat("Accounts").assertExists() }.isSuccess }
        shot("tv-rail")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        cat("Appearance").assertIsFocused()
        // Left and Right again comes back to the category you were in.
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown); pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Settings").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        cat("Home screen").assertIsFocused()
        cat("Accounts").requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        compose.onNode(hasSetTextAction() and hasText("Server")).assertIsFocused()
        shot("tv-settings")
        // Focus landing on the bar from the page (e.g. a focused button vanishing) keeps you on Settings.
        compose.onNodeWithContentDescription("Home").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("Server").assertExists()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun pinPadFitsOnATvScreenAndTakesRemoteDigits() {
        val tried = mutableListOf<String>()
        tv {
            app.materialbox.ui.MaterialBoxTheme(app.materialbox.data.ThemeMode.DARK, pureBlack = true) { androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                app.materialbox.ui.ProfileBackground(listOf(app.materialbox.data.sync.SyncProfile("a", "Alex", 0xFF3B82F6)))
                app.materialbox.ui.PinEntry(
                    app.materialbox.data.sync.SyncProfile("a", "Alex", 0xFF3B82F6, locked = true), isCurrent = false,
                    check = { pin -> tried += pin; app.materialbox.data.sync.SyncManager.PinResult.WRONG },
                    onUnlocked = {}, onCancel = {},
                )
            } }
        }
        // Every key, including the bottom row, is on screen.
        for (k in listOf("1", "5", "9", "0")) compose.onNodeWithText(k).assertIsDisplayed()
        val root = compose.onRoot().fetchSemanticsNode().boundsInRoot
        val zero = compose.onNodeWithText("0").fetchSemanticsNode().boundsInRoot
        assertTrue("0 key cut off: $zero vs $root", zero.bottom <= root.bottom)
        shot("tv-pin")
        compose.onNodeWithText("5").requestFocus()
        compose.onNodeWithText("5").assertIsFocused()
        compose.onRoot().performKeyInput { pressKey(Key.One); pressKey(Key.Two); pressKey(Key.Three); pressKey(Key.Four) }
        compose.waitUntil(3_000) { tried.isNotEmpty() }
        assertEquals("1234", tried.first())
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun profilePickerFollowsTheRemote() {
        val people = listOf("Alex" to 0xFF3B82F6, "Kids" to 0xFFC2410C).mapIndexed { i, (n, c) -> app.materialbox.data.sync.SyncProfile("$i", n, c) }
        var picked: String? = null
        tv {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                app.materialbox.ui.ProfileBackground(people)
                app.materialbox.ui.ProfileGrid(people, "0", null) { picked = it.name }
            }
        }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Alex").requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Kids").assertIsFocused()
        shot("tv-picker")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitForIdle()
        assertEquals("Kids", picked)
    }

    /**
     * The real Home: moving down to the last catalog lands its title right under the hero, with no
     * half-hidden row above it, and the artwork stays above the rows.
     */
    @Test fun homeRowsLandUnderTheHeroWithNothingCutOff() {
        val app = ApplicationProvider.getApplicationContext<MaterialBoxApp>()
        val url = "https://example.invalid/manifest.json"
        kotlinx.coroutines.runBlocking {
            app.dataStore.edit {
                it[androidx.datastore.preferences.core.stringSetPreferencesKey("addon_urls")] = setOf(url)
                it[androidx.datastore.preferences.core.stringPreferencesKey("manifest:$url")] =
                    """{"id":"t","version":"1.0.0","name":"Test","resources":["catalog"],"types":["movie"],"catalogs":[{"type":"movie","id":"top","name":"Top"}]}"""
            }
            val rows = (1..4).map { r -> HomeRow("Catalog $r", (1..8).map { MediaItem("r${r}i$it", "movie", MediaKind.MOVIE, "Row $r title $it") }, "k$r") }
            app.container.homeCache.write(listOf(url), rows)
        }
        tv { TvHome(onOpen = {}, onPlay = {}) }
        val ok = runCatching { compose.waitUntil(10_000) { runCatching { compose.onNodeWithText("Catalog 1").assertExists() }.isSuccess } }
        if (ok.isFailure) {
            val texts = compose.onAllNodes(androidx.compose.ui.test.isRoot().not().or(androidx.compose.ui.test.isRoot()), useUnmergedTree = true)
                .fetchSemanticsNodes().mapNotNull { it.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString() }
            throw AssertionError("Home never showed rows; on screen: $texts", ok.exceptionOrNull())
        }
        compose.waitForIdle()
        compose.onNode(hasText("Row 1 title 3") and androidx.compose.ui.test.isFocusable()).requestFocus()
        repeat(3) {
            compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
            compose.mainClock.advanceTimeBy(1_000)
            compose.waitForIdle()
        }
        compose.onNode(hasText("Row 4 title 3") and androidx.compose.ui.test.isFocusable()).assertIsFocused()
        val title = compose.onNodeWithText("Catalog 4").fetchSemanticsNode().boundsInRoot
        val density = compose.onRoot().fetchSemanticsNode().layoutInfo.density.density
        // The list starts right below the hero; the focused row's title sits at its top.
        assertTrue("title at ${title.top / density}dp", kotlin.math.abs(title.top / density - HeroHeight.value) < 4f)
        // Nothing of the row above is left peeking out.
        compose.onNode(hasText("Row 3 title 3") and androidx.compose.ui.test.isFocusable()).assertIsNotDisplayed()
        shot("tv-home")
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun settingsCategoriesWorkWithTheRemote() {
        val container = ApplicationProvider.getApplicationContext<MaterialBoxApp>().container
        tv { androidx.compose.material3.Surface(color = androidx.compose.material3.MaterialTheme.colorScheme.background) { TvSettings() } }
        compose.waitForIdle()
        // Every phone category except what a TV doesn't use is here.
        for (c in listOf("Appearance", "Home screen", "Playback", "Subtitles", "Addons", "Accounts", "Advanced", "About & updates")) {
            cat(c).assertExists()
        }
        // Moving onto a category shows it; OK moves into it.
        cat("Playback").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("One-tap play").assertExists()
        compose.onNodeWithText("Ambient mode").assertDoesNotExist()
        // The phone's own switches answer the remote's OK button.
        val before = kotlinx.coroutines.runBlocking { container.settings.streamPrefs.first().oneTap }
        compose.onAllNodes(androidx.compose.ui.test.isToggleable()).onFirst().requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(5_000) { kotlinx.coroutines.runBlocking { container.settings.streamPrefs.first().oneTap } != before }
        shot("tv-settings-playback")
        // Back to the category list with Left, then Down to the next category.
        cat("Playback").requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNodeWithText("Size, colour, edge and position").assertExists()
        compose.onNodeWithText("Edge").assertExists()
        shot("tv-settings-subtitles")
        cat("Accounts").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("Simkl").assertExists()
        compose.onNodeWithText("TMDB enrichment").assertExists()
        shot("tv-settings-accounts")
        // A chosen option is white: the ring shows which one the remote is on.
        cat("Subtitles").requestFocus(); compose.waitForIdle()
        compose.onNodeWithText("Outline").requestFocus(); compose.waitForIdle(); shot("tv-settings-focus")
        compose.onNodeWithText("Outline").assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun suggestionsAreOnHomeSearchAndSettings() {
        val mb = ApplicationProvider.getApplicationContext<MaterialBoxApp>()
        val url = "https://example.invalid/manifest.json"
        val picks = (1..6).map { app.materialbox.data.ai.Pick(item(it), "Slow and strange, like the shows you finish.") }
        val saved = app.materialbox.data.ai.SuggestionsRepository.Saved(listOf(app.materialbox.data.ai.PickRow("For you", picks)), System.currentTimeMillis(), "Some model")
        kotlinx.coroutines.runBlocking {
            mb.container.homeCache.write(listOf(url), listOf(HomeRow("Catalog 1", (1..8).map { MediaItem("i$it", "movie", MediaKind.MOVIE, "Title $it") }, "k1")))
            app.materialbox.data.DataStorePrefStore(mb.dataStore).edit {
                it["addon_urls"] = setOf(url)
                it["manifest:$url"] = """{"id":"t","version":"1.0.0","name":"Test","resources":["catalog"],"types":["movie"],"catalogs":[{"type":"movie","id":"top","name":"Top"}]}"""
                it["openrouter_key"] = "sk-test"
                it["ai_auto_refresh"] = false
            }
            mb.container.suggestions.setModel(app.materialbox.data.ai.AiModel("~a/one-latest", "Maker: One Latest", 1e-7, 5e-7))
        }
        var page by androidx.compose.runtime.mutableStateOf(0)
        tv {
            androidx.compose.material3.Surface(Modifier.fillMaxSize()) {
                when (page) {
                    0 -> TvHome(onOpen = {}, onPlay = {})
                    1 -> TvSearch(onOpen = {})
                    2 -> TvSettings()
                    else -> Column { picks.take(4).forEach { TvPickCard(it) {}; Spacer(Modifier.height(12.dp)) } }
                }
            }
        }
        // Suggestions that arrive after the catalogs still show, above them.
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithText("Title 2").assertExists() }.isSuccess }
        kotlinx.coroutines.runBlocking {
            app.materialbox.data.DataStorePrefStore(mb.dataStore).edit { it["ai_suggestions"] = mb.container.stremio.json.encodeToString(app.materialbox.data.ai.SuggestionsRepository.Saved.serializer(), saved) }
        }
        compose.waitUntil(10_000) { runCatching { compose.onNodeWithText("Show 2").assertIsDisplayed() }.isSuccess }
        compose.onNode(hasText("Show 2") and androidx.compose.ui.test.isFocusable()).requestFocus()
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        // The hero says why it was picked, and Down moves on to the catalogs.
        compose.onNodeWithText("Slow and strange, like the shows you finish.").assertExists()
        shot("tv-ai-home")
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(androidx.compose.ui.test.isFocused() and hasText("Title", substring = true)).assertExists()

        page = 1
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).performTextInput("something cosy")
        compose.waitUntil(5_000) { runCatching { compose.onNodeWithText("Ask AI", substring = true).assertExists() }.isSuccess }
        compose.onNode(hasSetTextAction()).requestFocus()
        compose.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        compose.waitForIdle()
        compose.onNode(hasText("Ask AI", substring = true) and androidx.compose.ui.test.isFocusable()).assertIsFocused()
        shot("tv-ai-search")

        page = 2
        compose.waitForIdle()
        cat("Appearance").requestFocus()
        cat("Suggestions").requestFocus()
        compose.waitForIdle()
        compose.onNodeWithText("Show on Home").assertExists()
        shot("tv-ai-settings")
        page = 3
        compose.waitForIdle()
        shot("tv-ai-picks")
    }
}
