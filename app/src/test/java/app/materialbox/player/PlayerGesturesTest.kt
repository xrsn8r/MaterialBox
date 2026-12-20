package app.materialbox.player

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayerGesturesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun sideZoneUsesPillarboxBarsWhenWider() {
        // 4:3 video on a 2400x1080 screen: bars are (2400 - 1440) / 2 = 480 px, wider than 15% (360).
        assertEquals(480f, sideZoneWidthPx(2400f, 1080f, 4f / 3f), 0.5f)
    }

    @Test fun sideZoneFallsBackToFixedShareWithoutBars() {
        // Ultrawide 2.39:1 fills the width: no side bars, so 15% of the screen.
        assertEquals(360f, sideZoneWidthPx(2400f, 1080f, 2.39f), 0.5f)
        assertEquals(360f, sideZoneWidthPx(2400f, 1080f, null), 0.5f)
    }

    private class Recorder {
        val axes = mutableListOf<DragAxis>()
        var ended: DragAxis? = null
        var lastTotal = Offset.Zero
    }

    private fun setUp(accept: (Offset, DragAxis, Offset) -> Boolean = { _, _, _ -> true }): Recorder {
        val r = Recorder()
        compose.setContent {
            Box(
                Modifier.size(400.dp, 300.dp).testTag("zone").axisLockedDrag(
                    key = Unit,
                    accept = accept,
                    onDrag = { axis, _, total -> r.axes += axis; r.lastTotal = total },
                    onEnd = { axis, _, _ -> r.ended = axis },
                )
            )
        }
        return r
    }

    @Test fun mostlyVerticalSwipeNeverSeeks() {
        val r = setUp()
        // Drifts sideways a little while going down: must stay vertical for the whole gesture.
        compose.onNodeWithTag("zone").performTouchInput { swipe(Offset(200f, 50f), Offset(260f, 500f), 300) }
        compose.waitForIdle()
        assertTrue(r.axes.isNotEmpty())
        assertTrue(r.axes.all { it == DragAxis.VERTICAL })
        assertEquals(DragAxis.VERTICAL, r.ended)
    }

    @Test fun horizontalDragNeverCollapses() {
        val r = setUp()
        compose.onNodeWithTag("zone").performTouchInput { swipe(Offset(50f, 200f), Offset(600f, 260f), 300) }
        compose.waitForIdle()
        assertTrue(r.axes.all { it == DragAxis.HORIZONTAL })
        assertEquals(DragAxis.HORIZONTAL, r.ended)
    }

    @Test fun rejectedSwipeIsIgnored() {
        // Like a swipe down from the top edge (left to the notification shade).
        val r = setUp(accept = { start, axis, total -> !(axis == DragAxis.VERTICAL && total.y > 0 && start.y < 100f) })
        compose.onNodeWithTag("zone").performTouchInput { swipe(Offset(200f, 20f), Offset(200f, 500f), 300) }
        compose.waitForIdle()
        assertTrue(r.axes.isEmpty())
        assertEquals(null, r.ended)
    }
}
