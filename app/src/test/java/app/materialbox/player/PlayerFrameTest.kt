package app.materialbox.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerFrameTest {
    private val lying = DpSize(900.dp, 400.dp)
    private fun frame(screen: DpSize = lying, mini: Float = 0f, aside: Float = 0f) = PlayerFrame.of(screen, 24.dp, mini, aside, miniBottom = 90.dp, miniSide = 12.dp)
    private fun same(expected: Dp, actual: Dp) = assertEquals(expected.value, actual.value, 0.01f)

    @Test fun fillsTheScreen() = frame().run { same(0.dp, x); same(0.dp, y); same(900.dp, width); same(400.dp, height); same(900.dp, picture); same(0.dp, corner); assertTrue(wide) }

    @Test fun theMiniPlayerIsACardAboveTheBar() = frame(DpSize(400.dp, 900.dp), mini = 1f).run {
        same(12.dp, x); same(746.dp, y); same(376.dp, width); same(64.dp, height); same(64.dp * 16f / 9f, picture); same(746.dp, miniTop); assertFalse(wide)
    }

    @Test fun makesRoomForTheEpisodes() {
        // Beside them on a wide screen, above them on a tall one, and never higher than what fits.
        frame(aside = 1f).run { same(24.dp, x); same(540.dp, width); same(303.75.dp, height); same(48.125.dp, y); same(564.dp, aside.right) }
        frame(DpSize(900.dp, 300.dp), aside = 1f).run { same(448.dp, width); same(252.dp, height) }
        frame(DpSize(400.dp, 900.dp), aside = 1f).run { same(16.dp, x); same(48.dp, y); same(368.dp, width); same(255.dp, aside.bottom) }
    }

    @Test fun followsTheFingerInBetween() = frame(mini = 0.5f).run { same(6.dp, x); same(123.dp, y); same(888.dp, width); same(232.dp, height); same(10.dp, corner) }
}
