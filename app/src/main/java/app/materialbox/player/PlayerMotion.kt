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

/** Fullscreen, the portrait watch view, or the mini-player over the app. */
enum class PlayerMode { FULL, WATCH, MINI }

internal enum class Sheet { SUBTITLES, AUDIO, ENGINE, SPEED, SLEEP, TOGETHER, PLAY_ON }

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
 * Where the player is and how it's moving between fullscreen, the watch view and the mini-player.
 * One player throughout: only its size and drag transform change, so neither engine is rebuilt and
 * playback carries on.
 */
@Stable
internal class PlayerMotion(modeState: MutableState<PlayerMode>, private val ui: PlayerUi, val scope: CoroutineScope, startInPip: Boolean) {
    var mode by modeState
    var inPip by mutableStateOf(startInPip)

    val collapse = Animatable(0f) // fullscreen -> watch drag, 0..1
    val expand = Animatable(0f)   // watch -> fullscreen drag, 0..1
    val reveal = Animatable(0f)   // fullscreen episode overlay, 0..1
    val mini = Animatable(0f)     // watch view (0) -> mini-player (1)
    val dismissX = Animatable(0f) // mini-player swiped away
    val dismissY = Animatable(0f)

    // Portrait stays locked after leaving fullscreen until the phone is actually held upright;
    // from then on turning it sideways enters fullscreen again (like YouTube).
    var rotationUnlocked by mutableStateOf(false)
    var sawPortrait by mutableStateOf(false)

    /** Full drag distances, from the screen's current size. */
    var expandRangePx = 1f
    var miniRangePx = 1f

    /** Laid out over the whole screen. */
    val full get() = mode == PlayerMode.FULL || inPip
    val isMini get() = mode == PlayerMode.MINI && !inPip
    /** How far towards the mini-player (0 in fullscreen and the settled watch view). */
    val miniProgress get() = if (full) 0f else mini.value

    fun toWatch() {
        enterWatch()
        ui.controlsVisible = true
        ui.interactions++
        scope.launch { collapse.snapTo(0f); reveal.snapTo(0f) }
    }

    fun toFull() {
        mode = PlayerMode.FULL
        scope.launch { expand.snapTo(0f) }
    }

    fun toggleFullscreen() = if (mode == PlayerMode.FULL) toWatch() else toFull()

    /** Watch view -> mini-player, animated (back, the minimise button, opening a suggestion). */
    fun toMini() {
        ui.controlsVisible = false
        scope.launch {
            mini.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
            mode = PlayerMode.MINI
        }
    }

    /** Mini-player -> watch view. */
    fun fromMini() {
        enterWatch()
        scope.launch {
            dismissX.snapTo(0f); dismissY.snapTo(0f)
            mini.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }

    fun closeOverlay() { scope.launch { reveal.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) } }

    /** One step back: closes the episode overlay, then leaves fullscreen, then shrinks to the mini-player. */
    fun back() = when {
        mode == PlayerMode.FULL && reveal.value > 0f -> closeOverlay()
        mode == PlayerMode.FULL -> toWatch()
        else -> toMini()
    }

    private fun enterWatch() {
        mode = PlayerMode.WATCH
        rotationUnlocked = false
        sawPortrait = false
    }
}

@Composable
internal fun rememberPlayerMotion(start: PlayerMode, ui: PlayerUi, inPip: Boolean): PlayerMotion {
    val mode = rememberSaveable { mutableStateOf(start) }
    val scope = rememberCoroutineScope()
    return remember { PlayerMotion(mode, ui, scope, inPip) }
}
