package app.materialbox.ui

import android.content.Context
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import com.materialkolor.dynamiccolor.MaterialDynamicColors
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.scheme.DynamicScheme
import com.materialkolor.scheme.SchemeTonalSpot
import com.materialkolor.score.Score
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/**
 * Colours taken from artwork, the same way Android derives its palette from the wallpaper:
 * quantize the image, score the candidates, and build a tonal-spot scheme from the winner.
 */
object ArtworkColors {
    private val seeds = ConcurrentHashMap<String, Int>()
    private const val NONE = 0

    /** Seed colour for an image, or null if it can't be loaded or has no usable colour. */
    suspend fun seed(context: Context, url: String): Int? {
        seeds[url]?.let { return it.takeIf { s -> s != NONE } }
        val request = ImageRequest.Builder(context)
            .data(url)
            .size(96)
            .allowHardware(false)
            .build()
        val result = SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null
        val seed = withContext(Dispatchers.Default) {
            val bitmap = result.image.toBitmap()
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            seedFromPixels(pixels)
        }
        seeds[url] = seed ?: NONE
        return seed
    }

    /** Pure: the most suitable theme colour in these ARGB pixels (null if all grey). */
    fun seedFromPixels(pixels: IntArray): Int? {
        val opaque = pixels.filter { (it ushr 24) == 0xFF }.toIntArray()
        if (opaque.isEmpty()) return null
        val quantized = QuantizerCelebi.quantize(opaque, 128)
        // fallback = 0 marks "nothing colourful"; filter drops greys and tiny areas.
        return Score.score(quantized, 1, 0, true).firstOrNull()?.takeIf { it != 0 }
    }

    fun scheme(seed: Int, dark: Boolean): ColorScheme {
        val s = SchemeTonalSpot(Hct.fromInt(seed), dark, 0.0)
        val c = MaterialDynamicColors()
        fun DynamicScheme.of(color: com.materialkolor.dynamiccolor.DynamicColor) = Color(color.getArgb(this))
        return ColorScheme(
            primary = s.of(c.primary()),
            onPrimary = s.of(c.onPrimary()),
            primaryContainer = s.of(c.primaryContainer()),
            onPrimaryContainer = s.of(c.onPrimaryContainer()),
            inversePrimary = s.of(c.inversePrimary()),
            secondary = s.of(c.secondary()),
            onSecondary = s.of(c.onSecondary()),
            secondaryContainer = s.of(c.secondaryContainer()),
            onSecondaryContainer = s.of(c.onSecondaryContainer()),
            tertiary = s.of(c.tertiary()),
            onTertiary = s.of(c.onTertiary()),
            tertiaryContainer = s.of(c.tertiaryContainer()),
            onTertiaryContainer = s.of(c.onTertiaryContainer()),
            background = s.of(c.background()),
            onBackground = s.of(c.onBackground()),
            surface = s.of(c.surface()),
            onSurface = s.of(c.onSurface()),
            surfaceVariant = s.of(c.surfaceVariant()),
            onSurfaceVariant = s.of(c.onSurfaceVariant()),
            surfaceTint = s.of(c.surfaceTint()),
            inverseSurface = s.of(c.inverseSurface()),
            inverseOnSurface = s.of(c.inverseOnSurface()),
            error = s.of(c.error()),
            onError = s.of(c.onError()),
            errorContainer = s.of(c.errorContainer()),
            onErrorContainer = s.of(c.onErrorContainer()),
            outline = s.of(c.outline()),
            outlineVariant = s.of(c.outlineVariant()),
            scrim = s.of(c.scrim()),
            surfaceBright = s.of(c.surfaceBright()),
            surfaceContainer = s.of(c.surfaceContainer()),
            surfaceContainerHigh = s.of(c.surfaceContainerHigh()),
            surfaceContainerHighest = s.of(c.surfaceContainerHighest()),
            surfaceContainerLow = s.of(c.surfaceContainerLow()),
            surfaceContainerLowest = s.of(c.surfaceContainerLowest()),
            surfaceDim = s.of(c.surfaceDim()),
            primaryFixed = s.of(c.primaryFixed()),
            primaryFixedDim = s.of(c.primaryFixedDim()),
            onPrimaryFixed = s.of(c.onPrimaryFixed()),
            onPrimaryFixedVariant = s.of(c.onPrimaryFixedVariant()),
            secondaryFixed = s.of(c.secondaryFixed()),
            secondaryFixedDim = s.of(c.secondaryFixedDim()),
            onSecondaryFixed = s.of(c.onSecondaryFixed()),
            onSecondaryFixedVariant = s.of(c.onSecondaryFixedVariant()),
            tertiaryFixed = s.of(c.tertiaryFixed()),
            tertiaryFixedDim = s.of(c.tertiaryFixedDim()),
            onTertiaryFixed = s.of(c.onTertiaryFixed()),
            onTertiaryFixedVariant = s.of(c.onTertiaryFixedVariant()),
        )
    }
}

/** Seed colour of an image URL; null while loading or when the image has none. */
@Composable
fun rememberArtworkSeed(url: String?): Int? {
    val context = LocalContext.current
    val seed by produceState<Int?>(null, url) {
        value = url?.let { runCatching { ArtworkColors.seed(context, it) }.getOrNull() }
    }
    return seed
}

/**
 * Re-themes [content] from an artwork seed colour, animating between schemes.
 * With no seed it keeps the surrounding (wallpaper) theme.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ArtworkTheme(seed: Int?, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val dark = LocalDarkTheme.current
    val black = LocalPureBlack.current
    val target = remember(seed, dark, black, base) {
        seed?.let { ArtworkColors.scheme(it, dark).let { s -> if (black) s.pureBlack() else s } } ?: base
    }
    MaterialExpressiveTheme(
        colorScheme = animateScheme(target),
        motionScheme = MotionScheme.expressive(),
        shapes = MaterialTheme.shapes,
        typography = MaterialTheme.typography,
        content = content,
    )
}

@Composable
private fun animateScheme(t: ColorScheme): ColorScheme {
    @Composable fun a(c: Color): Color = animateColorAsState(c, tween(700), label = "scheme").value
    return t.copy(
        primary = a(t.primary),
        onPrimary = a(t.onPrimary),
        primaryContainer = a(t.primaryContainer),
        onPrimaryContainer = a(t.onPrimaryContainer),
        secondary = a(t.secondary),
        onSecondary = a(t.onSecondary),
        secondaryContainer = a(t.secondaryContainer),
        onSecondaryContainer = a(t.onSecondaryContainer),
        tertiary = a(t.tertiary),
        tertiaryContainer = a(t.tertiaryContainer),
        onTertiaryContainer = a(t.onTertiaryContainer),
        background = a(t.background),
        onBackground = a(t.onBackground),
        surface = a(t.surface),
        onSurface = a(t.onSurface),
        surfaceVariant = a(t.surfaceVariant),
        onSurfaceVariant = a(t.onSurfaceVariant),
        outline = a(t.outline),
        outlineVariant = a(t.outlineVariant),
        surfaceContainerLowest = a(t.surfaceContainerLowest),
        surfaceContainerLow = a(t.surfaceContainerLow),
        surfaceContainer = a(t.surfaceContainer),
        surfaceContainerHigh = a(t.surfaceContainerHigh),
        surfaceContainerHighest = a(t.surfaceContainerHighest),
    )
}
