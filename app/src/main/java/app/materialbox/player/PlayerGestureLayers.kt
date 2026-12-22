@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import android.media.AudioManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlinx.coroutines.launch

// The touch layers over the picture, one per mode, under the controls so buttons still get their taps.
// The gestures are only restarted when the player changes, so everything they use lives in the
// remembered [PlayerMotion] and [PlayerUi].

private fun PlayerUi.skipBy(controller: VideoController, forward: Boolean) {
    controller.seekBy(if (forward) 10_000 else -10_000)
    toast = if (forward) "+10 s" else "−10 s"
}

/** Fullscreen: seek, collapse and episodes in the centre; brightness and volume at the sides. */
@Composable
internal fun FullscreenGestures(
    activity: ComponentActivity,
    controller: VideoController,
    motion: PlayerMotion,
    ui: PlayerUi,
    videoAspect: Float?,
    hasEpisodes: Boolean,
) {
    val drag = remember { DragHolder() }
    val audio = remember { activity.getSystemService(AudioManager::class.java) }
    val density = LocalDensity.current
    val flingPx = with(density) { FLING_VELOCITY.toPx() }
    val episodesAvailable by rememberUpdatedState(hasEpisodes)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()
        val zone = with(density) { sideZoneWidthPx(wPx, hPx, videoAspect).toDp() }
        val inset = 12.dp
        val topEdgePx = with(density) { 48.dp.toPx() }
        // Restart the handlers when the size changes (rotation), so they never use stale bounds.
        val gestureKey = listOf(controller, wPx, hPx)
        val bottomEdgePx = with(density) { 32.dp.toPx() }
        // Centre: seek (horizontal), collapse (down), episodes (up).
        Box(
            Modifier
                .fillMaxSize()
                .padding(horizontal = zone)
                .playerTaps(controller, ui::tap) { ui.skipBy(controller, it) }
                .axisLockedDrag(
                    key = gestureKey,
                    accept = { start, axis, total ->
                        when (axis) {
                            DragAxis.HORIZONTAL -> true.also { drag.seekBase = controller.state.value.positionMs }
                            DragAxis.VERTICAL -> if (total.y > 0) {
                                // Leave the notification shade alone.
                                (start.y >= topEdgePx).also { drag.down = true }
                            } else {
                                (episodesAvailable && start.y <= hPx - bottomEdgePx).also { drag.down = false }
                            }
                        }
                    },
                    onDrag = { axis, _, total ->
                        when (axis) {
                            DragAxis.HORIZONTAL -> ui.feedback = drag.seekFeedback(controller, total.x / wPx)
                            DragAxis.VERTICAL -> if (drag.down) {
                                val c = (total.y / (hPx * 0.6f)).coerceIn(0f, 1f)
                                motion.scope.launch { motion.collapse.snapTo(c) }
                            } else {
                                val r = (-total.y / (hPx * 0.45f)).coerceIn(0f, 1f)
                                motion.scope.launch { motion.reveal.snapTo(r) }
                            }
                        }
                    },
                    onEnd = { axis, _, velocity ->
                        when (axis) {
                            DragAxis.HORIZONTAL -> { controller.seekTo(drag.seekTarget); ui.feedback = null }
                            DragAxis.VERTICAL -> if (drag.down) {
                                val commit = velocity.y > flingPx || (motion.collapse.value > COMMIT_FRACTION && velocity.y > -flingPx)
                                motion.scope.launch {
                                    if (commit) {
                                        motion.collapse.animateTo(1f, tween(140))
                                        motion.toWatch()
                                    } else motion.collapse.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                }
                            } else {
                                val commit = velocity.y < -flingPx || (motion.reveal.value > COMMIT_FRACTION && velocity.y < flingPx)
                                if (commit) ui.controlsVisible = false
                                motion.scope.launch { motion.reveal.animateTo(if (commit) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                            }
                        }
                    },
                    onCancel = { axis ->
                        ui.feedback = null
                        if (axis == DragAxis.VERTICAL) motion.scope.launch { motion.collapse.animateTo(0f); if (motion.reveal.value < 1f) motion.reveal.animateTo(0f) }
                    },
                )
        )
        // Sides: brightness (left) and volume (right), kept off the back gesture.
        for (left in listOf(true, false)) {
            Box(
                Modifier
                    .align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                    .padding(start = if (left) inset else 0.dp, end = if (left) 0.dp else inset)
                    .width((zone - inset).coerceAtLeast(24.dp))
                    .fillMaxHeight()
                    .excludeFromBackGesture(with(density) { 200.dp.toPx() })
                    .playerTaps(controller, ui::tap, fixedForward = !left) { ui.skipBy(controller, it) }
                    .levelDrag(activity, audio, brightness = left, holder = drag, topEdgePx = topEdgePx) { ui.feedback = it }
            )
        }
    }
}

/** Mini-player: tap or swipe up to expand; swipe sideways or down to close. */
@Composable
internal fun MiniPlayerGestures(controller: VideoController, motion: PlayerMotion, onExit: () -> Unit) {
    val drag = remember { DragHolder() }
    val density = LocalDensity.current
    val flingPx = with(density) { FLING_VELOCITY.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The box resizes while the player moves with the finger: read its width live
        // rather than restarting the gesture on it.
        val wState = rememberUpdatedState(constraints.maxWidth.toFloat())
        val downPx = with(density) { 40.dp.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) { detectTapGestures(onTap = { motion.fromMini() }) }
                .axisLockedDrag(
                    key = controller,
                    accept = { _, axis, total -> true.also { drag.down = axis == DragAxis.VERTICAL && total.y < 0 } },
                    onDrag = { axis, _, total ->
                        motion.scope.launch {
                            when {
                                drag.down -> motion.mini.snapTo((1f + total.y / motion.miniRangePx).coerceIn(0f, 1f))
                                axis == DragAxis.HORIZONTAL -> motion.dismissX.snapTo(total.x)
                                else -> motion.dismissY.snapTo(total.y.coerceAtLeast(0f))
                            }
                        }
                    },
                    onEnd = { axis, total, velocity ->
                        if (drag.down) {
                            val commit = velocity.y < -flingPx || (motion.mini.value < 1f - COMMIT_FRACTION && velocity.y < flingPx)
                            if (commit) motion.fromMini() else motion.scope.launch { motion.mini.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                        } else {
                            val gone = if (axis == DragAxis.HORIZONTAL) abs(total.x) > wState.value * 0.35f || abs(velocity.x) > flingPx
                            else total.y > downPx || velocity.y > flingPx
                            motion.scope.launch {
                                if (gone) {
                                    if (axis == DragAxis.HORIZONTAL) motion.dismissX.animateTo(if (total.x > 0) wState.value * 1.2f else -wState.value * 1.2f, tween(160))
                                    else motion.dismissY.animateTo(downPx * 4, tween(160))
                                    onExit()
                                } else {
                                    motion.dismissX.animateTo(0f); motion.dismissY.animateTo(0f)
                                }
                            }
                        }
                    },
                    onCancel = { motion.scope.launch { motion.dismissX.animateTo(0f); motion.dismissY.animateTo(0f); if (motion.mode == PlayerMode.MINI) motion.mini.animateTo(1f) } },
                )
        )
    }
}

/** Watch view: seek sideways, swipe up for fullscreen, down for the mini-player. */
@Composable
internal fun WatchViewGestures(controller: VideoController, motion: PlayerMotion, ui: PlayerUi) {
    val drag = remember { DragHolder() }
    val flingPx = with(LocalDensity.current) { FLING_VELOCITY.toPx() }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // The box resizes while the player moves with the finger: read its width live
        // rather than restarting the gesture on it.
        val wState = rememberUpdatedState(constraints.maxWidth.toFloat())
        Box(
            Modifier
                .fillMaxSize()
                .playerTaps(controller, ui::tap) { ui.skipBy(controller, it) }
                .axisLockedDrag(
                    key = controller,
                    accept = { _, axis, total ->
                        if (axis == DragAxis.HORIZONTAL) true.also { drag.seekBase = controller.state.value.positionMs }
                        else true.also { drag.down = total.y > 0 }
                    },
                    onDrag = { axis, _, total ->
                        if (axis == DragAxis.HORIZONTAL) ui.feedback = drag.seekFeedback(controller, total.x / wState.value)
                        else if (drag.down) {
                            // Down: shrink towards the mini-player with the finger.
                            ui.controlsVisible = false
                            motion.scope.launch { motion.mini.snapTo((total.y / motion.miniRangePx).coerceIn(0f, 1f)) }
                        } else {
                            val e = (-total.y / motion.expandRangePx).coerceIn(0f, 1f)
                            motion.scope.launch { motion.expand.snapTo(e) }
                        }
                    },
                    onEnd = { axis, _, velocity ->
                        if (axis == DragAxis.HORIZONTAL) { controller.seekTo(drag.seekTarget); ui.feedback = null }
                        else if (drag.down) {
                            val commit = velocity.y > flingPx || (motion.mini.value > COMMIT_FRACTION && velocity.y > -flingPx)
                            if (commit) motion.toMini() else motion.scope.launch { motion.mini.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                        } else {
                            val commit = velocity.y < -flingPx || (motion.expand.value > COMMIT_FRACTION && velocity.y < flingPx)
                            motion.scope.launch {
                                if (commit) {
                                    motion.expand.animateTo(1f, tween(140))
                                    motion.toFull()
                                } else motion.expand.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                            }
                        }
                    },
                    onCancel = { ui.feedback = null; motion.scope.launch { motion.expand.animateTo(0f); if (motion.mode == PlayerMode.WATCH) motion.mini.animateTo(0f) } },
                )
        )
    }
}
