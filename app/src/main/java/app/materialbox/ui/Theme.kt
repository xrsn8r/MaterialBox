package app.materialbox.ui

import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.ExperimentalTextApi
import app.materialbox.common.GlassShapes
import app.materialbox.common.LocalLiquidGlass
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
fun MaterialBoxTheme(mode: ThemeMode = ThemeMode.SYSTEM, pureBlack: Boolean = false, /** The Liquid glass style, which is always dark. */ glass: Boolean = LocalLiquidGlass.current, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val dark = glass || when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val black = dark && (pureBlack || glass)
    val colors = if (glass) GlassScheme else if (dark) dynamicDarkColorScheme(context).let { if (black) it.pureBlack() else it.standardDark() } else dynamicLightColorScheme(context)
    CompositionLocalProvider(LocalDarkTheme provides dark, LocalPureBlack provides black, LocalPowerSave provides rememberPowerSave(), LocalLiquidGlass provides glass) {
        MaterialExpressiveTheme(
            colorScheme = colors,
            motionScheme = MotionScheme.expressive(),
            typography = if (glass) GlassTypography else AppTypography,
            shapes = if (glass) GlassShapes else AppShapes,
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

/** Inter, for the Liquid glass style. One file holds every weight. */
@OptIn(ExperimentalTextApi::class)
private val GlassFont = FontFamily(listOf(400, 500, 600, 700).map { Font(R.font.inter, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it))) })

/** Everything is in MB Round. Headings (display, headline, large titles) are bold. */
private val AppTypography: Typography = typography(AppFont)

/** The same in Inter, whose large sizes stand a little closer together. */
private val GlassTypography: Typography = typography(GlassFont).let { t ->
    fun TextStyle.tight(size: Int) = copy(fontSize = size.sp, lineHeight = (size * 1.2f).sp, letterSpacing = (-0.5).sp)
    t.copy(displaySmall = t.displaySmall.tight(34), headlineLarge = t.headlineLarge.tight(32), headlineMedium = t.headlineMedium.tight(27), titleLarge = t.titleLarge.tight(21), titleMedium = t.titleMedium.copy(letterSpacing = (-0.2).sp))
}

private fun typography(font: FontFamily): Typography = Typography().let { base ->
    fun TextStyle.round(weight: FontWeight? = null) = copy(fontFamily = font, fontWeight = weight ?: fontWeight, letterSpacing = 0.sp)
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
