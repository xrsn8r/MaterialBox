package app.materialbox.desktop.ui

import kotlin.math.sin
import kotlin.math.cos
import kotlin.math.PI
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.Shapes
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.materialbox.desktop.AppContainer
import app.materialbox.data.ThemeMode
import com.materialkolor.dynamiccolor.DynamicColor
import com.materialkolor.dynamiccolor.DynamicScheme
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.scheme.SchemeTonalSpot

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No container") }

/** The accent colours offered in Settings → Appearance; the whole palette is built from the one picked. */
enum class Accent(val label: String, val seed: Long) {
    VIOLET("Violet", 0xFF6750A4),
    BLUE("Blue", 0xFF1F6FE5),
    TEAL("Teal", 0xFF00897B),
    GREEN("Green", 0xFF3F9142),
    AMBER("Amber", 0xFFE0A100),
    ORANGE("Orange", 0xFFE8590C),
    ROSE("Rose", 0xFFD6336C),
    SLATE("Slate", 0xFF5F7482),
}

/** A Material 3 colour scheme generated from a seed colour (tonal spot, like Android's wallpaper colours). */
fun schemeFor(seed: Int, dark: Boolean): ColorScheme {
    val s = SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0)
    val c = MaterialDynamicColors()
    fun DynamicScheme.of(color: DynamicColor) = Color(color.getArgb(this))
    val base = if (dark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = s.of(c.primary), onPrimary = s.of(c.onPrimary),
        primaryContainer = s.of(c.primaryContainer), onPrimaryContainer = s.of(c.onPrimaryContainer),
        inversePrimary = s.of(c.inversePrimary),
        secondary = s.of(c.secondary), onSecondary = s.of(c.onSecondary),
        secondaryContainer = s.of(c.secondaryContainer), onSecondaryContainer = s.of(c.onSecondaryContainer),
        tertiary = s.of(c.tertiary), onTertiary = s.of(c.onTertiary),
        tertiaryContainer = s.of(c.tertiaryContainer), onTertiaryContainer = s.of(c.onTertiaryContainer),
        background = s.of(c.background), onBackground = s.of(c.onBackground),
        surface = s.of(c.surface), onSurface = s.of(c.onSurface),
        surfaceVariant = s.of(c.surfaceVariant), onSurfaceVariant = s.of(c.onSurfaceVariant),
        surfaceTint = s.of(c.surfaceTint),
        inverseSurface = s.of(c.inverseSurface), inverseOnSurface = s.of(c.inverseOnSurface),
        error = s.of(c.error), onError = s.of(c.onError),
        errorContainer = s.of(c.errorContainer), onErrorContainer = s.of(c.onErrorContainer),
        outline = s.of(c.outline), outlineVariant = s.of(c.outlineVariant), scrim = s.of(c.scrim),
        surfaceBright = s.of(c.surfaceBright), surfaceDim = s.of(c.surfaceDim),
        surfaceContainer = s.of(c.surfaceContainer), surfaceContainerHigh = s.of(c.surfaceContainerHigh),
        surfaceContainerHighest = s.of(c.surfaceContainerHighest), surfaceContainerLow = s.of(c.surfaceContainerLow),
        surfaceContainerLowest = s.of(c.surfaceContainerLowest),
    )
}

@Composable
fun MaterialBoxTheme(mode: ThemeMode, pureBlack: Boolean, accent: Accent = Accent.VIOLET, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val scheme = remember(dark, pureBlack, accent) {
        val s = schemeFor(accent.seed.toInt(), dark)
        if (dark && pureBlack) s.pureBlack() else s
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}

/** True black behind everything, with the same few steps of grey for cards and controls as the phone. */
private fun ColorScheme.pureBlack(): ColorScheme {
    val ref = Hct.fromInt(surfaceContainer.toArgb())
    fun tone(t: Double) = Color(Hct.from(ref.hue, ref.chroma.coerceAtMost(8.0), t).toInt())
    return copy(
        background = Color.Black, surface = Color.Black, surfaceDim = Color.Black, surfaceContainerLowest = Color.Black,
        surfaceContainerLow = tone(6.0), surfaceContainer = tone(8.0), surfaceContainerHigh = tone(11.0),
        surfaceContainerHighest = tone(16.0), surfaceBright = tone(20.0), surfaceVariant = tone(16.0), inverseOnSurface = Color.Black,
    )
}

/** The same corners as the phone (docs/DESIGN.md): 12dp thumbnails, 20dp cards and posters, 28dp dialogs. */
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp), small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(28.dp),
)

/** Headings in bold DM Sans, body text in the system font, like the phone. */
private val AppTypography: Typography = Typography().let { b ->
    val font = FontFamily(Font("font/dm_sans_semibold.ttf", FontWeight.SemiBold), Font("font/dm_sans_bold.ttf", FontWeight.Bold))
    fun TextStyle.header() = copy(fontFamily = font, fontWeight = FontWeight.Bold)
    b.copy(
        displayLarge = b.displayLarge.header(), displayMedium = b.displayMedium.header(), displaySmall = b.displaySmall.header(),
        headlineLarge = b.headlineLarge.header(), headlineMedium = b.headlineMedium.header(), headlineSmall = b.headlineSmall.header(),
        titleLarge = b.titleLarge.header(),
    )
}

/** The soft nine-lobed shape the phone uses for people; nothing else uses it. */
val PersonShape: Shape = GenericShape { size, _ ->
    val c = Offset(size.width / 2, size.height / 2)
    val r = size.minDimension / 2
    for (i in 0..180) {
        val a = i / 180.0 * 2 * PI - PI / 2
        val d = r * (0.95 + 0.05 * cos(9 * (a + PI / 2)))
        val x = (c.x + d * cos(a)).toFloat(); val y = (c.y + d * sin(a)).toFloat()
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}
