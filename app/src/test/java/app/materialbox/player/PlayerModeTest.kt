package app.materialbox.player

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onAllNodesWithText
import app.materialbox.MaterialBoxApp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Drives the real player screen: swiping down in the centre leaves fullscreen for the watch view,
 * swiping up on the watch-view player returns, and side-zone swipes never collapse it.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp-port")
class PlayerModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val title = "Watch View Test Show"

    @Before fun handoff() {
        PlaybackHandoff.current = PlaybackRequest(
            item = MediaItem(id = "tt0000001", type = "series", kind = MediaKind.SERIES, title = title),
            videoId = "tt0000001:1:1",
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
                PlayerScreen(onExit = {}, startMode = PlayerMode.FULL)
            }
        }
        compose.waitForIdle()
    }

    /** The watch view shows the title below the player; fullscreen doesn't. */
    private fun watchViewShown() = compose.onAllNodesWithText(title).fetchSemanticsNodes().any { node ->
        // Fullscreen's controls also show the title; the watch view's copy is in the details section.
        node.boundsInRoot.top > compose.onRoot().fetchSemanticsNode().size.height * 0.2f
    }

    private fun swipeFraction(from: Offset, to: Offset, durationMs: Long = 250) {
        compose.onRoot().performTouchInput {
            swipe(Offset(width * from.x, height * from.y), Offset(width * to.x, height * to.y), durationMs)
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test fun swipeDownInCentreOpensWatchViewAndSwipeUpReturns() {
        assertEquals(false, watchViewShown())
        swipeFraction(Offset(0.35f, 0.25f), Offset(0.35f, 0.95f))
        assertEquals(true, watchViewShown())

        // In the watch view, the player is the top 16:9 strip. Flick up from its open area (above
        // the play buttons; the seek bar at its bottom keeps its own drags).
        val root = compose.onRoot().fetchSemanticsNode().size
        val playerBottom = root.width * 9f / 16f / root.height
        swipeFraction(Offset(0.5f, playerBottom * 0.3f), Offset(0.5f, 0.0f), durationMs = 50)
        assertEquals(false, watchViewShown())
    }

    @Test fun swipeDownInSideZoneDoesNotCollapse() {
        // 10% from the left: inside the brightness zone (15%), past the 12dp edge inset.
        swipeFraction(Offset(0.1f, 0.25f), Offset(0.1f, 0.95f))
        assertEquals(false, watchViewShown())
    }

    @Test fun swipeDownFromTopEdgeIsLeftToTheShade() {
        swipeFraction(Offset(0.35f, 0.02f), Offset(0.35f, 0.95f))
        assertEquals(false, watchViewShown())
    }

    @Test fun onlyAWindowThatWasThereCanBeClosed() {
        val pip = PipWindow()
        assertFalse("A busy phone stops the app on the way in", pip.stopped(screenOn = true)); assertFalse(pip.changed(true, stopped = false))
        assertFalse("The screen went off", pip.stopped(screenOn = false)); assertTrue("Closed", pip.stopped(screenOn = true))
        assertTrue("Told after it stopped", pip.changed(false, stopped = true)); assertFalse("Leaving again", pip.stopped(screenOn = true))
        pip.changed(true, stopped = false); assertFalse("Opened up", pip.changed(false, stopped = false)); assertFalse(pip.stopped(screenOn = true))
    }
}
