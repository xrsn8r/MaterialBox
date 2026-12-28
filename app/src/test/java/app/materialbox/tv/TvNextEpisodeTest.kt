package app.materialbox.tv

import android.graphics.SurfaceTexture
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.core.view.children
import androidx.test.core.app.ApplicationProvider
import app.materialbox.data.StreamRepository
import app.materialbox.data.model.StreamOption
import app.materialbox.MaterialBoxApp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.player.DrawsOnSurface
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.PlaybackState
import app.materialbox.player.TrackInfo
import app.materialbox.player.TrackType
import app.materialbox.player.VideoController
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.MaterialBoxTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Starting the next episode with the remote, from every state the player can be in. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w960dp-h540dp-land-television-xhdpi")
class TvNextEpisodeTest {
    @get:Rule val compose = createComposeRule()

    /** Like mpv: it loads its video when it gets a surface. */
    private class Fake : VideoController, DrawsOnSurface {
        var loaded = false
        override fun attachSurface(surface: Surface) { loaded = true }
        override fun surfaceSizeChanged(width: Int, height: Int) {}
        override fun detachSurface() {}
        override val state = MutableStateFlow(PlaybackState(isPlaying = true, isBuffering = false, positionMs = 60_000, durationMs = LENGTH))
        override val engineName = "fake"
        override fun togglePlay() { state.value = state.value.copy(isPlaying = !state.value.isPlaying) }
        override fun seekTo(positionMs: Long) { state.value = state.value.copy(positionMs = positionMs) }
        override fun tracks(type: TrackType) = emptyList<TrackInfo>()
        override fun selectTrack(type: TrackType, id: String?) {}
        override fun pause() { state.value = state.value.copy(isPlaying = false) }
        override fun release() {}
    }

    private val item = MediaItem("tt1", "series", MediaKind.SERIES, "Saltwind")
    private val episodes = (1..3).map { EpisodeItem("tt1:1:$it", 1, it, "Part $it") }
    private val details = Details(item, "series", null, null, null, null, null, emptyList(), null, listOf(Season(1, "Season 1", episodes)), null)
    private fun request(e: EpisodeItem) = PlaybackRequest(item, e.videoId, "S1 · E${e.number}", "Saltwind", "https://example.invalid/${e.number}", emptyMap(), emptyList(), PlayerEngine.EXOPLAYER, 0, details, e)

    private val playing = mutableListOf<String>()
    private lateinit var player: Fake
    private val played = mutableListOf<PlaybackRequest>()
    private var asked = 0
    private lateinit var back: androidx.activity.OnBackPressedDispatcher
    private fun stream(label: String, n: Int) = StreamOption("Addon", label, "File $n", "https://example.invalid/file$n", null, emptyMap(), emptyList(), null)

    private fun show() {
        val app = ApplicationProvider.getApplicationContext<MaterialBoxApp>()
        compose.setContent { back = androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher; CompositionLocalProvider(LocalAppContainer provides app.container) { MaterialBoxTheme { TvPlayer(
            request(episodes[0]), {},
            start = { _, _, r, _ -> playing += r.videoId; played += r; Fake().also { player = it } },
            findStreams = { _, _, _ -> asked++; StreamRepository.Result(listOf(stream("FHD", 1), stream("HD", 2)), emptyList()) },
            findNext = { _, r -> episodes.getOrNull(r.episode!!.number)?.let(::request) },
        ) } } }
        pass(500)
    }
    private fun pass(ms: Long) { compose.mainClock.advanceTimeBy(ms); compose.waitForIdle() }
    private fun press(key: Key) { compose.onRoot().performKeyInput { pressKey(key) }; pass(400) }
    /** Android gives a surface to a view once it's on screen; here that's done by hand, once per view. */
    private val given = mutableSetOf<SurfaceView>()
    private fun holder(real: SurfaceHolder) = object : SurfaceHolder by real { override fun getSurface() = Surface(SurfaceTexture(0)) }
    private fun giveSurfaces() = compose.runOnIdle {
        fun views(v: View): List<View> = listOf(v) + if (v is ViewGroup) v.children.flatMap(::views) else emptySequence()
        WindowInspector.getGlobalWindowViews().flatMap(::views).filterIsInstance<SurfaceView>().filter(given::add).forEach { v ->
            (shadowOf(v).fakeSurfaceHolder).callbacks.forEach { it.surfaceCreated(holder(v.holder)) }
        }
    }

    @Test fun theNextEpisodesVideoIsLoadedToo() {
        show(); giveSurfaces(); assertTrue(player.loaded)
        press(Key.MediaNext); giveSurfaces(); assertEquals("tt1:1:2", playing.last()); assertTrue("Episode 2 loads", player.loaded)
        press(Key.MediaNext); giveSurfaces(); assertEquals("tt1:1:3", playing.last()); assertTrue("Episode 3 loads", player.loaded)
    }

    private fun credits() { player.seekTo(LENGTH - 20_000); pass(500) }

    @Test fun okStartsItWhenTheButtonCameWhileControlsWereShowing() {
        show(); credits(); pass(6_000) // the controls have left by themselves
        compose.onNodeWithText("Up next · S1 · E2").assertIsFocused()
        press(Key.DirectionCenter); assertEquals(listOf("tt1:1:1", "tt1:1:2"), playing)
        // The remote still works in the new episode, and again at its end.
        pass(6_000); press(Key.DirectionCenter); assertFalse(player.state.value.isPlaying); press(Key.DirectionCenter); assertTrue(player.state.value.isPlaying)
        pass(6_000); credits(); press(Key.DirectionCenter); assertEquals("tt1:1:3", playing.last())
    }

    @Test fun okStartsItAfterTheControlsWereOpenedAndClosed() {
        show(); pass(6_000); credits(); press(Key.DirectionUp); compose.onNodeWithContentDescription("Pause").assertIsFocused()
        pass(6_000); press(Key.DirectionCenter); assertEquals("tt1:1:2", playing.last())
    }

    @Test fun theButtonAmongTheControlsWorksAnyTime() {
        show(); repeat(4) { press(Key.DirectionRight) }
        compose.onNodeWithText("Next episode").assertIsFocused(); press(Key.DirectionCenter); assertEquals("tt1:1:2", playing.last())
        // The last episode has no such button.
        compose.onNodeWithContentDescription("Pause").assertIsFocused()
        repeat(4) { press(Key.DirectionRight) }; press(Key.DirectionCenter); assertEquals("tt1:1:3", playing.last())
        compose.onNodeWithText("Next episode").assertDoesNotExist(); compose.onNodeWithContentDescription("Pause").assertIsFocused()
    }

    @Test fun upNextCanBeReachedWithTheControlsShowing() {
        show(); credits(); press(Key.DirectionUp); press(Key.DirectionUp)
        compose.onNodeWithText("Up next · S1 · E2").assertIsFocused(); press(Key.DirectionCenter); assertEquals("tt1:1:2", playing.last())
    }

    @Test fun theNextKeyWorksBeforeTheCredits() { show(); press(Key.MediaNext); assertEquals("tt1:1:2", playing.last()) }

    /** The Streams button lists the others, and picking one goes on from the same spot. */
    @Test fun anotherStreamCanBePickedWithTheRemote() {
        show(); repeat(5) { press(Key.DirectionRight) }
        compose.onNodeWithText("Streams").assertIsFocused(); press(Key.DirectionCenter)
        compose.onNodeWithText("File 1").assertExists(); press(Key.DirectionDown); press(Key.DirectionCenter)
        assertEquals("https://example.invalid/file2" to 60_000L, played.last().run { url to startPositionMs })
        // Opened again, the list is still there, with the new one marked. Back closes it.
        compose.onNodeWithText("Streams").assertIsFocused(); press(Key.DirectionCenter)
        compose.onNodeWithText("Playing now", substring = true).assertExists(); assertEquals("Asked once", 1, asked)
        compose.runOnIdle { back.onBackPressed() }; pass(400); compose.onNodeWithText("File 1").assertDoesNotExist(); compose.onNodeWithText("Streams").assertIsFocused()
    }

    @Test fun aBrokenStreamOffersTheOthers() {
        show(); pass(6_000); player.state.value = player.state.value.copy(error = "Source error", isPlaying = false, positionMs = 0); pass(500)
        compose.onNodeWithText("Switch stream").assertIsFocused(); press(Key.DirectionCenter)
        press(Key.DirectionCenter); assertEquals("https://example.invalid/file1", played.last().url)
        compose.onNodeWithText("Playback failed").assertDoesNotExist()
        // The remote works as usual again.
        pass(6_000); press(Key.DirectionCenter); assertFalse(player.state.value.isPlaying)
    }

    private companion object { const val LENGTH = 1_400_000L }
}
