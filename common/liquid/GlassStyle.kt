package app.materialbox.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

// The apps' second look: pure black pages, Inter, and controls of clear glass that float above them.

/** True in the Liquid glass style. It's always dark, and its pages have no colours of their own. */
val LocalLiquidGlass = staticCompositionLocalOf { false }

/** Greys on pure black. [accent] is for what's switched on or chosen, and [deep] is a dark shade of it. */
internal fun glassColors(accent: Color, onAccent: Color, deep: Color, onDeep: Color) = darkColorScheme(
    primary = accent, onPrimary = onAccent, primaryContainer = deep, onPrimaryContainer = onDeep, inversePrimary = deep,
    secondary = Color(0xFFD8D8DC), onSecondary = Color(0xFF1C1C1E), secondaryContainer = Color(0xFF242427), onSecondaryContainer = Color.White,
    tertiary = Color(0xFFD8D8DC), onTertiary = Color(0xFF1C1C1E), tertiaryContainer = Color(0xFF2E2E32), onTertiaryContainer = Color.White,
    background = Color.Black, onBackground = Color(0xFFF5F5F7), surface = Color.Black, onSurface = Color(0xFFF5F5F7), surfaceVariant = Color(0xFF2C2C2E), onSurfaceVariant = Color(0xFF9A9A9F),
    surfaceTint = Color.Transparent, inverseSurface = Color(0xFFF5F5F7), inverseOnSurface = Color.Black, error = Color(0xFFFF6961), onError = Color.Black, errorContainer = Color(0xFF4A1518), onErrorContainer = Color(0xFFFFDAD9),
    outline = Color(0xFF6E6E73), outlineVariant = Color(0xFF38383B), scrim = Color.Black,
    surfaceBright = Color(0xFF3A3A3C), surfaceDim = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF111113),
    surfaceContainer = Color(0xFF161618), surfaceContainerHigh = Color(0xFF1C1C1E), surfaceContainerHighest = Color(0xFF242427),
)

internal val GlassShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(10.dp),
    large = RoundedCornerShape(14.dp), extraLarge = RoundedCornerShape(34.dp),
)

/** Light catches the edge of glass at its top, and a little at the bottom. */
private val Rim = Brush.verticalGradient(0f to Color.White.copy(alpha = 0.30f), 0.35f to Color.White.copy(alpha = 0.09f), 0.7f to Color.White.copy(alpha = 0.07f), 1f to Color.White.copy(alpha = 0.18f))

internal fun Modifier.rim(shape: Shape = CircleShape) = border(0.8.dp, Rim, shape)

internal val PaneFill = Color(0xFF1C1C1F).copy(alpha = 0.72f)

/** Glass that has nothing to bend: inside a page, on older phones and in Battery Saver. A dark pane with the same edge. */
internal fun Modifier.pane(shape: Shape = CircleShape, fill: Color = PaneFill) = clip(shape).background(fill).rim(shape)
