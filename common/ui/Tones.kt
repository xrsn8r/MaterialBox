package app.materialbox.common

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import com.materialkolor.hct.Hct
import kotlinx.coroutines.delay

/**
 * AMOLED variant of a dark scheme: true black behind everything, with cards and controls in the same
 * few steps of grey on every screen (the wallpaper's own are too close to black to see).
 */
fun ColorScheme.pureBlack(): ColorScheme {
    val tone = tones()
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = tone(6.0),
        surfaceContainer = tone(8.0),
        surfaceContainerHigh = tone(11.0),
        surfaceContainerHighest = tone(16.0),
        surfaceBright = tone(20.0),
        surfaceVariant = tone(16.0),
        inverseOnSurface = Color.Black,
    )
}

/** Greys with a hint of this scheme's own hue, by lightness (0 to 100). */
private fun ColorScheme.tones(): (Double) -> Color {
    val ref = Hct.fromInt(surfaceContainer.toArgb())
    return { t -> Color(Hct.from(ref.hue, ref.chroma.coerceAtMost(8.0), t).toInt()) }
}

/**
 * The classic Material dark surfaces (background at tone 6, containers stepping up from there),
 * keeping the wallpaper's tint. Recent Pixel builds hand out near-black dynamic dark backgrounds,
 * which made normal dark look identical to Pure black.
 */
fun ColorScheme.standardDark(): ColorScheme {
    val tone = tones()
    return copy(
        background = tone(6.0),
        surface = tone(6.0),
        surfaceDim = tone(6.0),
        surfaceContainerLowest = tone(4.0),
        surfaceContainerLow = tone(10.0),
        surfaceContainer = tone(12.0),
        surfaceContainerHigh = tone(17.0),
        surfaceContainerHighest = tone(22.0),
        surfaceBright = tone(24.0),
    )
}

/**
 * The app's corners (see docs/DESIGN.md): 12 for thumbnails inside a card, 20 for cards and posters,
 * 28 for sheets and dialogs. Buttons, chips and badges are pills (CircleShape).
 */
val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Eases to a new scheme in a few steps. Every step redraws everything that uses the theme, so doing it
 * for each frame (over 80 times on a 120 Hz screen) cost far more than the eye could see.
 */
@Composable
fun animateScheme(target: ColorScheme): ColorScheme {
    var shown by remember { mutableStateOf(target) }
    LaunchedEffect(target) {
        val from = shown
        if (from === target) return@LaunchedEffect
        for (step in 1 until SCHEME_STEPS) {
            shown = mix(from, target, step / SCHEME_STEPS.toFloat())
            delay(SCHEME_MS / SCHEME_STEPS)
        }
        shown = target
    }
    return shown
}

private const val SCHEME_MS = 640L
private const val SCHEME_STEPS = 8

fun mix(from: ColorScheme, to: ColorScheme, p: Float) = to.copy(
    primary = lerp(from.primary, to.primary, p),
    onPrimary = lerp(from.onPrimary, to.onPrimary, p),
    primaryContainer = lerp(from.primaryContainer, to.primaryContainer, p),
    onPrimaryContainer = lerp(from.onPrimaryContainer, to.onPrimaryContainer, p),
    secondary = lerp(from.secondary, to.secondary, p),
    onSecondary = lerp(from.onSecondary, to.onSecondary, p),
    secondaryContainer = lerp(from.secondaryContainer, to.secondaryContainer, p),
    onSecondaryContainer = lerp(from.onSecondaryContainer, to.onSecondaryContainer, p),
    tertiary = lerp(from.tertiary, to.tertiary, p),
    tertiaryContainer = lerp(from.tertiaryContainer, to.tertiaryContainer, p),
    onTertiaryContainer = lerp(from.onTertiaryContainer, to.onTertiaryContainer, p),
    background = lerp(from.background, to.background, p),
    onBackground = lerp(from.onBackground, to.onBackground, p),
    surface = lerp(from.surface, to.surface, p),
    onSurface = lerp(from.onSurface, to.onSurface, p),
    surfaceVariant = lerp(from.surfaceVariant, to.surfaceVariant, p),
    onSurfaceVariant = lerp(from.onSurfaceVariant, to.onSurfaceVariant, p),
    outline = lerp(from.outline, to.outline, p),
    outlineVariant = lerp(from.outlineVariant, to.outlineVariant, p),
    surfaceContainerLowest = lerp(from.surfaceContainerLowest, to.surfaceContainerLowest, p),
    surfaceContainerLow = lerp(from.surfaceContainerLow, to.surfaceContainerLow, p),
    surfaceContainer = lerp(from.surfaceContainer, to.surfaceContainer, p),
    surfaceContainerHigh = lerp(from.surfaceContainerHigh, to.surfaceContainerHigh, p),
    surfaceContainerHighest = lerp(from.surfaceContainerHighest, to.surfaceContainerHighest, p),
)
