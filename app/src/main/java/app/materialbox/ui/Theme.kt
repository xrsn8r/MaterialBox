package app.materialbox.ui

import com.materialkolor.hct.Hct
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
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
            content = content,
        )
    }
}

/** Whether the app is currently dark, from the user's Light/Dark/System choice. Use this, not isSystemInDarkTheme(). */
val LocalDarkTheme = staticCompositionLocalOf { false }

/** True when dark mode is on and the Pure black (AMOLED) setting is enabled. */
val LocalPureBlack = staticCompositionLocalOf { false }

/**
 * AMOLED variant of a dark scheme: true black backgrounds; container colours pulled most of the way
 * to black so cards keep a faint tint and stay distinguishable.
 */
fun ColorScheme.pureBlack(): ColorScheme {
    fun dim(c: Color, amount: Float) = lerp(c, Color.Black, amount)
    return copy(
        background = Color.Black,
        surface = Color.Black,
        surfaceDim = Color.Black,
        surfaceContainerLowest = Color.Black,
        surfaceContainerLow = dim(surfaceContainerLow, 0.75f),
        surfaceContainer = dim(surfaceContainer, 0.65f),
        surfaceContainerHigh = dim(surfaceContainerHigh, 0.55f),
        surfaceContainerHighest = dim(surfaceContainerHighest, 0.45f),
        surfaceBright = dim(surfaceBright, 0.4f),
        surfaceVariant = dim(surfaceVariant, 0.45f),
        inverseOnSurface = Color.Black,
    )
}

/**
 * The classic Material dark surfaces (background at tone 6, containers stepping up from there),
 * keeping the wallpaper's tint. Recent Pixel builds hand out near-black dynamic dark backgrounds,
 * which made normal dark look identical to Pure black.
 */
fun ColorScheme.standardDark(): ColorScheme {
    val ref = Hct.fromInt(surfaceContainer.toArgb())
    fun tone(t: Double) = Color(Hct.from(ref.hue, ref.chroma.coerceAtMost(8.0), t).toInt())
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

/** DM Sans, bold weights only: used for headers; body text keeps the system font. */
val HeaderFont = FontFamily(
    Font(R.font.dm_sans_semibold, FontWeight.SemiBold),
    Font(R.font.dm_sans_bold, FontWeight.Bold),
    Font(R.font.dm_sans_extrabold, FontWeight.ExtraBold),
)

/**
 * Display, headline and large title styles (screen titles, catalog rows, section headers,
 * sheet titles) use bold DM Sans. Everything else is the Material default.
 */
private val AppTypography: Typography = Typography().let { base ->
    fun TextStyle.header(weight: FontWeight) = copy(fontFamily = HeaderFont, fontWeight = weight)
    base.copy(
        displayLarge = base.displayLarge.header(FontWeight.ExtraBold),
        displayMedium = base.displayMedium.header(FontWeight.ExtraBold),
        displaySmall = base.displaySmall.header(FontWeight.ExtraBold),
        headlineLarge = base.headlineLarge.header(FontWeight.Bold),
        headlineMedium = base.headlineMedium.header(FontWeight.Bold),
        headlineSmall = base.headlineSmall.header(FontWeight.Bold),
        titleLarge = base.titleLarge.header(FontWeight.Bold),
    )
}
