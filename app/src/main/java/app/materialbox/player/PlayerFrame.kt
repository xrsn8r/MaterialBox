package app.materialbox.player

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width

/**
 * Where the player is on the screen. Fullscreen fills it and the mini-player is a card above the nav bar; in between
 * it's worked out from how far the drag has come, so the player follows the finger.
 */
internal class PlayerFrame(
    val x: Dp, val y: Dp, val width: Dp, val height: Dp, val corner: Dp,
    /** How wide the picture is: all of it, or the left edge of the mini-player's card. */
    val picture: Dp,
    /** Where the picture goes while the list of episodes is open. */
    val aside: DpRect,
    val miniTop: Dp, val wide: Boolean,
) {
    companion object {
        val MINI = 64.dp

        /** [mini] and [aside] go from 0 to 1: how far it is towards the mini-player, and how far it has made room for the episodes. */
        fun of(screen: DpSize, margin: Dp, mini: Float, aside: Float, miniBottom: Dp, miniSide: Dp, /** Of the mini-player. */ corner: Dp = 20.dp): PlayerFrame {
            val wide = screen.width > screen.height
            val top = screen.height - miniBottom - MINI
            // With the episodes open the picture has the left of the screen, or the top of an upright one.
            val beside = if (wide) minOf(screen.width * 0.6f, (screen.height - 48.dp) * 16f / 9f) else screen.width - 32.dp
            val tall = beside * 9f / 16f
            val left = if (wide) margin else 16.dp
            val above = if (wide) (screen.height - tall) / 2 else 48.dp
            fun at(full: Dp, open: Dp, small: Dp): Dp { val now = full + (open - full) * aside; return now + (small - now) * mini }
            val width = at(screen.width, beside, screen.width - miniSide * 2)
            return PlayerFrame(
                at(0.dp, left, miniSide), at(0.dp, above, top), width, at(screen.height, tall, MINI), corner * mini + 24.dp * aside,
                width + (MINI * 16f / 9f - width) * mini, DpRect(left, above, left + beside, above + tall), top, wide,
            )
        }
    }
}
