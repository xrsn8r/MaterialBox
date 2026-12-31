package app.materialbox.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.MotionDurationScale
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

/** What draws the next picture of an endless movement. Compose's own way stands still in tests. */
internal val LocalFrames = staticCompositionLocalOf<suspend ((Long) -> Unit) -> Unit> { { onFrame -> withInfiniteAnimationFrameNanos(onFrame) } }

/**
 * A clock that gets going and comes to rest slowly, in seconds, and starts over at [wrap]. It stands still in battery
 * saver, and for someone who turned animations off. It ticks about 15 times a second, which is enough for something
 * soft that moves by a pixel or so each time. Read it only while drawing.
 */
@Composable
internal fun rememberDrift(on: Boolean, wrap: Float): State<Float> {
    val at = remember { mutableFloatStateOf(0f) }; val speed = remember { mutableFloatStateOf(0f) }
    val runs = on && !LocalPowerSave.current; val frame = LocalFrames.current
    LaunchedEffect(runs, wrap) {
        if (currentCoroutineContext()[MotionDurationScale]?.scaleFactor == 0f) return@LaunchedEffect
        var before = 0L
        while (runs || speed.floatValue > 0f) {
            frame { t ->
                val seconds = if (before == 0L) 0f else ((t - before) / 1e9f).coerceAtMost(0.1f); before = t
                speed.floatValue = if (runs) (speed.floatValue + seconds / 0.9f).coerceAtMost(1f) else (speed.floatValue - seconds / 1.4f).coerceAtLeast(0f)
                at.floatValue = (at.floatValue + speed.floatValue * seconds) % wrap
            }
            delay(55)
        }
    }
    return at
}
