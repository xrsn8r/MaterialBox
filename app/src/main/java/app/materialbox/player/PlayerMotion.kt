package app.materialbox.player

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Over the whole screen, or the mini-player over the app. */
enum class PlayerMode { FULL, MINI }

internal enum class Sheet { SUBTITLES, AUDIO, ENGINE, SPEED, SLEEP, TOGETHER, PLAY_ON, MORE }

/** What's shown over the picture: controls, the open sheet, gesture feedback and short messages. */
@Stable
internal class PlayerUi {
    var controlsVisible by mutableStateOf(true)
    /** Counts touches on the controls; each one restarts the auto-hide timer. */
    var interactions by mutableIntStateOf(0)
    var sheet by mutableStateOf<Sheet?>(null)
    var feedback by mutableStateOf<GestureFeedback?>(null)
    var toast by mutableStateOf<String?>(null)

    fun tap() { controlsVisible = !controlsVisible; interactions++ }
}

/**
 * Where the player is and how it's moving between fullscreen and the mini-player. One player throughout:
 * only its size and drag transform change, so neither engine is rebuilt and playback carries on.
 */
@Stable
internal class PlayerMotion(modeState: MutableState<PlayerMode>, private val ui: PlayerUi, val scope: CoroutineScope, startInPip: Boolean) {
    var mode by modeState
    var inPip by mutableStateOf(startInPip)

    val reveal = Animatable(0f)   // fullscreen episode overlay, 0..1
    val mini = Animatable(if (mode == PlayerMode.MINI) 1f else 0f) // fullscreen (0) -> mini-player (1)
    val dismissX = Animatable(0f) // mini-player swiped away
    val dismissY = Animatable(0f)

    /** Full drag distance between fullscreen and the mini-player, from the screen's current size. */
    var miniRangePx = 1f

    /** Laid out over the whole screen, or on the way there from the mini-player's side. */
    val full get() = mode == PlayerMode.FULL || inPip
    val isMini get() = mode == PlayerMode.MINI && !inPip
    /** How far towards the mini-player (0 in settled fullscreen). */
    val miniProgress get() = if (inPip) 0f else mini.value

    /** Shrinks to the mini-player. The screen turns back once it's there. */
    fun minimise() {
        ui.controlsVisible = false
        scope.launch {
            reveal.snapTo(0f)
            mini.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
            mode = PlayerMode.MINI
        }
    }

    /** Grows from the mini-player to fullscreen. */
    fun expand() {
        scope.launch {
            dismissX.snapTo(0f); dismissY.snapTo(0f)
            mini.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
            mode = PlayerMode.FULL
        }
    }

    fun openEpisodes() {
        ui.controlsVisible = false
        scope.launch { reveal.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow)) }
    }

    fun closeOverlay() { scope.launch { reveal.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) } }

    /** One step back: closes the episode overlay, then shrinks to the mini-player. */
    fun back() = if (reveal.value > 0f) closeOverlay() else minimise()
}

@Composable
internal fun rememberPlayerMotion(ui: PlayerUi, inPip: Boolean): PlayerMotion {
    val mode = rememberSaveable { mutableStateOf(PlayerMode.FULL) }
    val scope = rememberCoroutineScope()
    return remember { PlayerMotion(mode, ui, scope, inPip) }
}
