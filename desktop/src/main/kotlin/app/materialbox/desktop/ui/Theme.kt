package app.materialbox.desktop.ui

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
import app.materialbox.desktop.ThemeMode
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
        if (dark && pureBlack) s.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0E0D10))
        else s
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
