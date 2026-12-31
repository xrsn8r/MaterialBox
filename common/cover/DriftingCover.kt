package app.materialbox.common

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay

// The page of a player in the Apple Music style: the cover's own colours, drifting very slowly.

/** What draws the next picture of an endless movement. Compose's own way stands still in tests. */
internal val LocalFrames = staticCompositionLocalOf<suspend ((Long) -> Unit) -> Unit> { { onFrame -> withInfiniteAnimationFrameNanos(onFrame) } }

/** Behind everything where a cover's colours aren't. */
internal val CoverNight = Color(0xFF0E0E11)

/** [art] is a heavily blurred cover. It drifts while something [playing], and one cover's colours become the next one's. */
@Composable
internal fun DriftingCover(art: ImageBitmap?, playing: Boolean, modifier: Modifier = Modifier) = Box(modifier.fillMaxSize().background(CoverNight)) {
    Crossfade(art, animationSpec = tween(600), label = "cover") { a ->
        if (a != null) { val shade = remember(a) { shade(a) }; DriftingArt(a, playing, Modifier.graphicsLayer { alpha = 1f - shade }) }
    }
    Box(Modifier.fillMaxSize().drawBehind { drawRect(Brush.verticalGradient(0f to CoverNight.copy(alpha = 0.1f), 0.5f to CoverNight.copy(alpha = 0.22f), 1f to CoverNight.copy(alpha = 0.45f))) })
}

/**
 * A few soft patches of the cover that turn and drift over each other, so slowly that you notice it only when you look
 * again. It fills the page wherever they are.
 */
@Composable
private fun DriftingArt(art: ImageBitmap, playing: Boolean, modifier: Modifier) {
    val at = rememberDrift(playing, WRAP)
    Box(modifier.fillMaxSize().clipToBounds().drawBehind {
        // Every pace fits the wrap a whole number of times, so nothing jumps.
        val t = at.value * TAU / WRAP; val long = hypot(size.width, size.height)
        fun picture(turn: Float, side: Float, center: Offset, brush: Brush?) = withTransform({ rotate(turn, center) }) {
            val from = center - Offset(side / 2, side / 2); val box = Size(side, side)
            fun draw() = drawImage(art, dstOffset = IntOffset(from.x.roundToInt(), from.y.roundToInt()), dstSize = IntSize(side.roundToInt(), side.roundToInt()), colorFilter = Vivid)
            if (brush == null) draw() else drawContext.canvas.run { saveLayer(Rect(from, box), Paint()); draw(); drawRect(brush, from, box, blendMode = BlendMode.DstIn); restore() }
        }
        // Behind it all one that covers the page at any angle.
        picture((t * 480 * DEGREES) % 360f, long * 1.16f, Offset(size.width * (0.5f + 0.05f * sin(t * 1_900)), size.height * (0.5f + 0.04f * cos(t * 1_500))), null)
        for (i in 0..1) {
            val a = t * (1_150 + 420 * i) + i * 2.4f; val side = long * (0.86f - 0.16f * i)
            val center = Offset(size.width * (0.5f + 0.34f * sin(a + i * PI.toFloat())), size.height * (0.32f + 0.4f * i + 0.12f * cos(a * 2)))
            picture((-t * (700 + 260 * i) * DEGREES + 130f * (i + 1)) % 360f, side, center, Brush.radialGradient(0f to Color.Black.copy(alpha = 0.85f), 0.45f to Color.Black.copy(alpha = 0.6f), 1f to Color.Transparent, center = center, radius = side / 2))
        }
    })
}

/**
 * A clock that gets going and comes to rest slowly, in seconds, and starts over at [wrap]. It stands still in battery
 * saver, and for someone who turned animations off. It ticks about 15 times a second, which is enough for something
 * soft that moves by a pixel or so each time. Read it only while drawing.
 */
@Composable
private fun rememberDrift(on: Boolean, wrap: Float): State<Float> {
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

/** How much a picture has to be darkened for white text on it. */
private fun shade(art: ImageBitmap): Float {
    val map = art.toPixelMap()
    val luma = FloatArray(map.width * map.height) { i -> map[i % map.width, i / map.width].let { 0.299f * it.red + 0.587f * it.green + 0.114f * it.blue } }
    luma.sort()
    return (1f - 0.32f / luma[luma.size * 9 / 10].coerceAtLeast(0.01f)).coerceIn(0.45f, 0.78f)
}

private val Vivid = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.35f) })
private const val WRAP = 144_000f
private const val TAU = (2 * PI).toFloat()
private const val DEGREES = (180 / PI).toFloat()
