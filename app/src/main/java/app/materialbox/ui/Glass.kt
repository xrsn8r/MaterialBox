package app.materialbox.ui

import app.materialbox.common.LocalPowerSave
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toSize
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials

/** The one tint for glass, so everything that floats matches. */
@Composable
internal fun glassTint(): Color = with(MaterialTheme.colorScheme) { if (LocalPureBlack.current) surfaceContainerHighest else surfaceContainerHigh }

/** Frosted glass over the app: Haze blur on Android 16+ (API 36), a translucent surface elsewhere and in Battery Saver. */
@Composable
internal fun Modifier.frosted(hazeState: HazeState, shape: Shape = CircleShape, tint: Color = glassTint()): Modifier {
    val base = clip(shape)
    val filled = if (Build.VERSION.SDK_INT >= 36 && !LocalPowerSave.current) base.hazeBlur(HazeInput.Sources(hazeState), HazeMaterials.thin(tint))
    else base.background(tint.copy(alpha = 0.94f))
    // A thin light edge, so it stands out from what's behind it.
    return filled.border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f), shape)
}

/**
 * What glass over video shows instead of a live blur: a small, blurred still of the screen. Video goes straight to the
 * screen, so Haze can't read it, and would draw stray lines where it is.
 */
internal val LocalStill = staticCompositionLocalOf<State<ImageBitmap?>?> { null }

/** The part of the [still] screen that's behind this, under [tint]; or [without], while there is none. */
@Composable
internal fun Modifier.over(still: State<ImageBitmap?>?, tint: Color, without: Color): Modifier {
    var at by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(Size.Zero) }
    return onGloballyPositioned { c ->
        if (still == null) return@onGloballyPositioned
        at = c.positionInRoot(); screen = c.findRootCoordinates().size.toSize()
    }.drawBehind {
        val picture = still?.value
        if (picture == null) drawRect(without) else {
            drawImage(picture, dstOffset = IntOffset(-at.x.roundToInt(), -at.y.roundToInt()), dstSize = IntSize(screen.width.roundToInt(), screen.height.roundToInt()), filterQuality = FilterQuality.High)
            drawRect(tint)
        }
    }
}
