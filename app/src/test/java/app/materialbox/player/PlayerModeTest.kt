package app.materialbox.player

import androidx.compose.ui.test.onAllNodesWithContentDescription
import org.junit.Assert.assertNotEquals
import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
 * Drives the real player screen: it opens over the whole screen with nothing else, swiping down in the
 * centre shrinks it to the mini-player, and swipes at the sides or from the top edge never do.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w915dp-h412dp-land")
class PlayerModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val title = "Player Test Show"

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
                PlayerScreen(onExit = {})
            }
        }
        compose.waitForIdle()
    }

    private fun miniShown() = compose.onAllNodesWithContentDescription("Close player").fetchSemanticsNodes().isNotEmpty()

    private fun swipeFraction(from: Offset, to: Offset, durationMs: Long = 250) {
        compose.onRoot().performTouchInput {
            swipe(Offset(width * from.x, height * from.y), Offset(width * to.x, height * to.y), durationMs)
        }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
    }

    @Test fun opensFullscreenAndSwipingDownShrinksIt() {
        assertEquals(false, miniShown())
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, compose.activity.requestedOrientation)
        swipeFraction(Offset(0.35f, 0.25f), Offset(0.35f, 0.95f))
        assertEquals(true, miniShown())
        assertNotEquals("The app turns as usual again", ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, compose.activity.requestedOrientation)
    }

    @Test fun aShortDragSpringsBack() {
        swipeFraction(Offset(0.35f, 0.25f), Offset(0.35f, 0.4f), durationMs = 600)
        assertEquals(false, miniShown())
    }

    @Test fun backShrinksIt() {
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        compose.mainClock.advanceTimeBy(1_500); compose.waitForIdle()
        assertEquals(true, miniShown())
    }

    @Test fun swipeDownInSideZoneDoesNotCollapse() {
        // 10% from the left: inside the brightness zone (15%), past the 12dp edge inset.
        swipeFraction(Offset(0.1f, 0.25f), Offset(0.1f, 0.95f))
        assertEquals(false, miniShown())
    }

    @Test fun swipeDownFromTopEdgeIsLeftToTheShade() {
        swipeFraction(Offset(0.35f, 0.02f), Offset(0.35f, 0.95f))
        assertEquals(false, miniShown())
    }

    @Test fun tellsAClosedWindowFromABusyPhone() {
        val pip = PipWindow()
        assertFalse("Stopped on the way in", pip.stopped()); pip.resumed(); assertFalse(pip.changed(true, stopped = false))
        assertFalse("Stopped with the window there", pip.stopped()); pip.resumed()
        assertFalse("The screen went off", pip.stopped()); assertTrue("Closed", pip.changed(false, stopped = true)); assertFalse("Only once", pip.stopped())
        pip.changed(true, stopped = false); assertFalse(pip.changed(false, stopped = false)); assertTrue("Closed, told before it stopped", pip.stopped())
        pip.changed(true, stopped = false); assertFalse("Opened up", pip.changed(false, stopped = false)); pip.resumed(); assertFalse("Left later on", pip.stopped())
    }
}
