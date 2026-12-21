package app.materialbox.desktop.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import app.materialbox.desktop.AppContainer
import app.materialbox.desktop.ThemeMode

val LocalContainer = staticCompositionLocalOf<AppContainer> { error("No container") }

// The phone app's violet palette (its fallback when there's no wallpaper colour).
private val Dark = darkColorScheme(
    primary = Color(0xFFCDBDFF), onPrimary = Color(0xFF34138A),
    primaryContainer = Color(0xFF4B2FB0), onPrimaryContainer = Color(0xFFE8DDFF),
    secondary = Color(0xFFCAC3DC), onSecondary = Color(0xFF322E41),
    secondaryContainer = Color(0xFF494458), onSecondaryContainer = Color(0xFFE7DEF8),
    tertiary = Color(0xFFEDB8CD), onTertiary = Color(0xFF482536),
    background = Color(0xFF141218), onBackground = Color(0xFFE6E0E9),
    surface = Color(0xFF141218), onSurface = Color(0xFFE6E0E9),
    surfaceVariant = Color(0xFF49454F), onSurfaceVariant = Color(0xFFCAC4D0),
    surfaceContainerLowest = Color(0xFF0F0D13), surfaceContainerLow = Color(0xFF1D1B20),
    surfaceContainer = Color(0xFF211F26), surfaceContainerHigh = Color(0xFF2B2930),
    surfaceContainerHighest = Color(0xFF36343B), outline = Color(0xFF938F99), outlineVariant = Color(0xFF49454F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val Light = lightColorScheme(
    primary = Color(0xFF6346C8), onPrimary = Color.White,
    primaryContainer = Color(0xFFE8DDFF), onPrimaryContainer = Color(0xFF21005D),
    secondary = Color(0xFF625B71), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE8DEF8), onSecondaryContainer = Color(0xFF1D192B),
    tertiary = Color(0xFF7E5260),
    background = Color(0xFFFEF7FF), onBackground = Color(0xFF1D1B20),
    surface = Color(0xFFFEF7FF), onSurface = Color(0xFF1D1B20),
    surfaceVariant = Color(0xFFE7E0EC), onSurfaceVariant = Color(0xFF49454F),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF7F2FA),
    surfaceContainer = Color(0xFFF3EDF7), surfaceContainerHigh = Color(0xFFECE6F0),
    surfaceContainerHighest = Color(0xFFE6E0E9), outline = Color(0xFF79747E), outlineVariant = Color(0xFFCAC4D0),
)

@Composable
fun MaterialBoxTheme(mode: ThemeMode, pureBlack: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) { ThemeMode.SYSTEM -> isSystemInDarkTheme(); ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
    val scheme = when {
        !dark -> Light
        pureBlack -> Dark.copy(background = Color.Black, surface = Color.Black, surfaceContainerLowest = Color.Black, surfaceContainerLow = Color(0xFF0E0D10))
        else -> Dark
    }
    MaterialTheme(colorScheme = scheme, typography = Typography(), content = content)
}
