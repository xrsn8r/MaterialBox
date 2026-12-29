package app.materialbox.common

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.max

/** The axis a drag committed to once it passed touch slop. */
internal enum class DragAxis { HORIZONTAL, VERTICAL }

/**
 * A drag that locks to one axis after touch slop, so a vertical swipe never seeks and a horizontal
 * one never collapses the player. [accept] can turn a gesture down (it is then left alone, e.g. for
 * the notification shade); [onDrag] gets the total offset from the start; [onEnd] the fling velocity.
 * Taps are left to a [detectTapGestures] placed before this modifier: once a drag is accepted its
 * events are consumed, which cancels the tap.
 */
@Composable
internal fun Modifier.axisLockedDrag(
    key: Any?,
    accept: (start: Offset, axis: DragAxis, total: Offset) -> Boolean,
    onDrag: (axis: DragAxis, start: Offset, total: Offset) -> Unit,
    onEnd: (axis: DragAxis, total: Offset, velocity: Velocity) -> Unit,
    onCancel: (axis: DragAxis) -> Unit = {},
    /** Sees the finger before what's inside it does, so a swipe can start on a button too. */
    first: Boolean = false,
    /** Drags that belong to something inside it, such as the seek bar. */
    leave: (start: Offset, axis: DragAxis) -> Boolean = { _, _ -> false },
): Modifier {
    val pass = if (first) PointerEventPass.Initial else PointerEventPass.Main
    // Movement is measured on screen, not in this layout: when the player itself moves with the
    // finger (shrinking into the mini-player), local positions barely change.
    val coords = remember { arrayOfNulls<LayoutCoordinates>(1) }
    fun screen(local: Offset): Offset = coords[0]?.takeIf { it.isAttached }?.localToRoot(local) ?: local
    return this.onGloballyPositioned { coords[0] = it }.pointerInput(key, pass) {
    awaitEachGesture {
        val down = awaitFirstDown(requireUnconsumed = false, pass = pass)
        val start = down.position
        val startScreen = screen(down.position)
        val tracker = VelocityTracker().apply { addPosition(down.uptimeMillis, startScreen) }
        val slop = viewConfiguration.touchSlop
        var total = Offset.Zero
        var last = startScreen
        var axis: DragAxis? = null
        var rejected = false
        while (true) {
            val event = awaitPointerEvent(pass)
            val change = event.changes.firstOrNull { it.id == down.id }
            if (change == null) {
                axis?.let(onCancel)
                break
            }
            // Something above (a slider, a button) took this pointer before we committed.
            if (axis == null && !rejected && change.isConsumed) break
            // Turned down (e.g. a horizontal drag in a side zone): swallow it so it doesn't end as a tap.
            if (rejected) { change.consume(); if (change.pressed) continue else break }
            // What it moved while lifting counts too: of a quick flick on a busy phone that can be most of it.
            val now = screen(change.position)
            val moved = now != last
            if (change.pressed || moved) {
                change.historical.forEach { tracker.addPosition(it.uptimeMillis, screen(it.position)) }
                tracker.addPosition(change.uptimeMillis, now)
                total = now - startScreen; last = now
            }
            if (axis == null) {
                if (abs(total.x) < slop && abs(total.y) < slop) { if (change.pressed) continue else break }
                val candidate = if (abs(total.x) > abs(total.y)) DragAxis.HORIZONTAL else DragAxis.VERTICAL
                if (leave(start, candidate)) break
                if (!accept(start, candidate, total)) { rejected = true; change.consume(); if (change.pressed) continue else break }
                axis = candidate
            }
            change.consume()
            if (change.pressed || moved) onDrag(axis, start, total)
            if (!change.pressed) { onEnd(axis, total, tracker.calculateVelocity()); break }
        }
    }
    }
}

/** Single tap and left/right double tap, shared by every gesture zone. */
internal fun Modifier.playerTaps(
    key: Any?,
    onTap: () -> Unit,
    /** Side zones always skip one way (left back, right forward); null decides by which half was tapped. */
    fixedForward: Boolean? = null,
    /** Held down (true) and let go again (false). */
    onHold: (Boolean) -> Unit = {},
    onDoubleTap: (forward: Boolean) -> Unit,
): Modifier = pointerInput(key, fixedForward) {
    var held = false
    detectTapGestures(
        onPress = { tryAwaitRelease(); if (held) { held = false; onHold(false) } },
        onLongPress = { held = true; onHold(true) },
        onTap = { onTap() },
        onDoubleTap = { offset -> onDoubleTap(fixedForward ?: (offset.x > size.width / 2)) },
    )
}

/**
 * Width of each fullscreen side zone: the larger of the actual pillarbox bar and [minFraction] of the
 * screen. Without bars (ultrawide, zoom-to-fill) the fixed share overlays the picture.
 */
internal fun sideZoneWidthPx(screenW: Float, screenH: Float, videoAspect: Float?, minFraction: Float = 0.15f): Float {
    val videoW = videoAspect?.takeIf { it > 0f }?.let { minOf(screenW, screenH * it) } ?: screenW
    val bar = (screenW - videoW) / 2f
    return max(bar, screenW * minFraction)
}

/**
 * Keeps Android's back swipe off a side zone. The system honours at most 200dp of exclusion per
 * edge, so the band is centred vertically where thumbs actually start brightness/volume swipes.
 */
internal fun Modifier.excludeFromBackGesture(bandPx: Float): Modifier = systemGestureExclusion { coords ->
    val h = coords.size.height.toFloat()
    val w = coords.size.width.toFloat()
    val band = bandPx.coerceAtMost(h)
    val top = (h - band) / 2f
    Rect(0f, top, w, top + band)
}

/** Below this the release snaps back; above it (or with a fling) the state change commits. */
internal const val COMMIT_FRACTION = 0.3f
/** A fling faster than this (dp per second) commits regardless of distance. */
internal val FLING_VELOCITY = 900.dp
