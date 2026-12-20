package app.materialbox.player

import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import app.materialbox.MaterialBoxApp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The mini-player: shrink from the watch view, the app stays usable around it, expand, close. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-port")
class PlayerMiniTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val title = "Mini Player Test Show"
    private var underClicks = 0
    private var exited = false

    @Before fun setUp() {
        PlaybackHandoff.current = PlaybackRequest(
            item = MediaItem(id = "tt0000002", type = "series", kind = MediaKind.SERIES, title = title),
            videoId = "tt0000002:1:1",
            episodeLabel = "S1 · E1",
            title = title,
            url = "file:///nonexistent/video.mp4",
            headers = emptyMap(),
            subtitles = emptyList(),
            engine = PlayerEngine.EXOPLAYER,
            startPositionMs = 0,
        )
        compose.setContent {
            val container = (compose.activity.application as MaterialBoxApp).container
            CompositionLocalProvider(LocalAppContainer provides container) {
                // Stands in for the app under the player.
                Box(Modifier.fillMaxSize().clickable { underClicks++ })
                PlayerScreen(onExit = { exited = true }, miniBottom = 16.dp)
            }
        }
        compose.waitForIdle()
    }

    private fun swipeFraction(from: Offset, to: Offset, durationMs: Long = 250) {
        compose.onRoot().performTouchInput {
            swipe(Offset(width * from.x, height * from.y), Offset(width * to.x, height * to.y), durationMs)
        }
        settle()
    }

    private fun settle() {
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
    }

    private fun tapAt(x: Float, y: Float) {
        compose.onRoot().performTouchInput { click(Offset(width * x, height * y)) }
        settle()
    }

    private fun miniShown() = compose.onAllNodesWithContentDescription("Close player").fetchSemanticsNodes().isNotEmpty()

    private fun toMini() {
        // Fullscreen -> watch view -> mini-player.
        swipeFraction(Offset(0.35f, 0.25f), Offset(0.35f, 0.95f))
        val root = compose.onRoot().fetchSemanticsNode().size
        val playerBottom = root.width * 9f / 16f / root.height
        swipeFraction(Offset(0.5f, playerBottom * 0.3f), Offset(0.5f, 0.9f))
    }

    @Test fun fullscreenAndWatchViewBlockTheAppBelow() {
        tapAt(0.5f, 0.3f)
        swipeFraction(Offset(0.35f, 0.25f), Offset(0.35f, 0.95f))
        tapAt(0.5f, 0.6f)
        assertEquals(0, underClicks)
    }

    @Test fun swipeDownInWatchViewShrinksToMiniAndAppStaysUsable() {
        toMini()
        assertTrue(miniShown())
        // The watch view's details are gone, and a tap above the mini-player reaches the app.
        assertTrue(compose.onAllNodesWithText(title).fetchSemanticsNodes().size <= 1)
        tapAt(0.5f, 0.3f)
        assertEquals(1, underClicks)
    }

    @Test fun tappingMiniExpandsToWatchView() {
        toMini()
        // The mini-player sits 16dp above the bottom, 64dp tall: tap its picture.
        val root = compose.onRoot().fetchSemanticsNode().size
        val density = compose.activity.resources.displayMetrics.density
        val y = (root.height - (16 + 32) * density) / root.height
        tapAt(0.1f, y)
        assertTrue(!miniShown())
        assertEquals(0, underClicks)
    }

    @Test fun closeButtonExits() {
        toMini()
        compose.onNodeWithContentDescription("Close player").performClick()
        settle()
        assertTrue(exited)
    }
}
