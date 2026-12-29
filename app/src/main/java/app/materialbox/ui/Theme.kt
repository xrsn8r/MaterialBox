package app.materialbox.ui

import app.materialbox.common.AppShapes
import app.materialbox.common.LocalPowerSave
import app.materialbox.common.pureBlack
import app.materialbox.common.rememberPowerSave
import app.materialbox.common.standardDark
import androidx.compose.ui.unit.sp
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
