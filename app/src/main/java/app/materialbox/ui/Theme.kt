package app.materialbox.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import com.materialkolor.hct.Hct
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import app.materialbox.data.ThemeMode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import app.materialbox.R
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import app.materialbox.AppContainer

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer not provided") }

/**
 * Material 3 Expressive: wallpaper-based dynamic color (always available, minSdk 31)
 * with the expressive spring-based motion scheme.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MaterialBoxTheme(mode: ThemeMode = ThemeMode.SYSTEM, pureBlack: Boolean = false, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val black = dark && pureBlack
    val colors = if (dark) dynamicDarkColorScheme(context).let { if (black) it.pureBlack() else it.standardDark() } else dynamicLightColorScheme(context)
    CompositionLocalProvider(LocalDarkTheme provides dark, LocalPureBlack provides black, LocalPowerSave provides rememberPowerSave()) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.expressive(),
            typography = AppTypography,
            shapes = AppShapes,
            content = content,
        )
    }
}

/** Whether the app is currently dark, from the user's Light/Dark/System choice. Use this, not isSystemInDarkTheme(). */
val LocalDarkTheme = staticCompositionLocalOf { false }

/** True when dark mode is on and the Pure black (AMOLED) setting is enabled. */
val LocalPureBlack = staticCompositionLocalOf { false }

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
private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(12.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/** MB Round, the apps' own font: Outfit with its corners rounded (scripts/make-font.py). */
val AppFont = FontFamily(
    Font(R.font.mb_round_regular, FontWeight.Normal),
    Font(R.font.mb_round_medium, FontWeight.Medium),
    Font(R.font.mb_round_semibold, FontWeight.SemiBold),
    Font(R.font.mb_round_bold, FontWeight.Bold),
)

/** Everything is in MB Round. Headings (display, headline, large titles) are bold. */
private val AppTypography: Typography = Typography().let { base ->
    fun TextStyle.round(weight: FontWeight? = null) = copy(fontFamily = AppFont, fontWeight = weight ?: fontWeight, letterSpacing = 0.sp)
    base.copy(
        displayLarge = base.displayLarge.round(FontWeight.Bold),
        displayMedium = base.displayMedium.round(FontWeight.Bold),
        displaySmall = base.displaySmall.round(FontWeight.Bold),
        headlineLarge = base.headlineLarge.round(FontWeight.Bold),
        headlineMedium = base.headlineMedium.round(FontWeight.Bold),
        headlineSmall = base.headlineSmall.round(FontWeight.Bold),
        titleLarge = base.titleLarge.round(FontWeight.Bold),
        titleMedium = base.titleMedium.round(FontWeight.SemiBold),
        titleSmall = base.titleSmall.round(FontWeight.SemiBold),
        bodyLarge = base.bodyLarge.round(),
        bodyMedium = base.bodyMedium.round(),
        bodySmall = base.bodySmall.round(),
        labelLarge = base.labelLarge.round(FontWeight.SemiBold),
        labelMedium = base.labelMedium.round(),
        labelSmall = base.labelSmall.round(),
    )
}

/** Digits of one width, so a running clock doesn't wobble. */
fun TextStyle.clock() = copy(fontFeatureSettings = "tnum")
