package app.materialbox.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.MediaItem
import com.materialkolor.hct.Hct
import com.materialkolor.quantize.QuantizerCelebi
import com.materialkolor.score.Score

/** One picture's colour in the steps a page needs, from its foot to what shines on it. */
data class Tones(val foot: Color, val page: Color, val lit: Color, val glow: Color) {
    fun towards(to: Tones, by: Float) = if (by >= 1f) to else Tones(lerp(foot, to.foot, by), lerp(page, to.page, by), lerp(lit, to.lit, by), lerp(glow, to.glow, by))

    companion object {
        /** From a picture's main colour. [seed] is null for one without colour. [black]: the page itself stays black. */
        fun of(seed: Int?, black: Boolean, dark: Boolean = true, phone: Boolean = false): Tones {
            val c = Hct.fromInt(seed ?: Color.Gray.toArgb())
            fun step(chroma: Double, tone: Double) = Color(Hct.from(c.hue, if (seed == null) 0.0 else chroma, tone).toInt())
            if (!dark) return Tones(step(5.0, 98.0), step(16.0, 94.0), step(26.0, 86.0), step(48.0, 40.0))
            if (black && phone) return Tones(Color.Black, Color.Black, step(28.0, 20.0), step(52.0, 80.0))
            return Tones(if (black) Color.Black else step(16.0, 5.0), step(22.0, 10.0), step(34.0, 24.0), step(52.0, 80.0))
        }
    }
}

/**
 * The colour the app is lit in: that of the title you're on. It's only read while drawing, so going from one
 * title to the next never rebuilds a page.
 */
@Stable
class PageLight {
    /** Whose picture and colours are shown. */
    var item by mutableStateOf<MediaItem?>(null)
    var seed by mutableStateOf<Int?>(null)
        private set
    /** Where the colours are going. For the few things that don't fade. */
    var tones by mutableStateOf(Tones.of(null, black = true))
        private set
    private var from = tones
    private val way = Animatable(1f)

    /** The colours right now. Read this while drawing. */
    val now: Tones get() = from.towards(tones, way.value)

    suspend fun shine(seed: Int?, to: Tones) {
        this.seed = seed
        if (to == tones) return
        from = now
        way.snapTo(0f)
        tones = to
        way.animateTo(1f, tween(FADE_MS))
    }
}

private const val FADE_MS = 250

/** The picture a title's colour comes from: its poster, which is already loaded when you get to it. */
internal val MediaItem.colourSource get() = poster ?: background

/** The light of the page this is on. Null where nothing lights it. */
val LocalPageLight = staticCompositionLocalOf<PageLight?> { null }

/**
 * A page of [light]'s colour that darkens towards its foot. With [glow], light falls in from the top right.
 * In pure black it's only black.
 */
fun Modifier.lit(light: PageLight, glow: Boolean = true) = drawBehind {
    val t = light.now
    drawRect(Brush.verticalGradient(0.45f to t.page, 1f to t.foot))
    if (glow && t.page != Color.Black) drawRect(
        Brush.radialGradient(0f to t.lit, 1f to t.lit.copy(alpha = 0f), center = Offset(size.width, 0f), radius = size.height * 0.5f),
    )
}

/** Light around [shape]: outlines that get fainter further out. */
internal fun DrawScope.shine(shape: Shape, colour: Color, on: Float) {
    val outline = shape.createOutline(size, layoutDirection, this)
    for (i in SHINE downTo 1) {
        val near = 1f - (i - 1f) / SHINE
        drawOutline(outline, colour, alpha = 0.13f * near * near * on, style = Stroke((i * 4).dp.toPx()))
    }
}

private const val SHINE = 8

/** The colour of small lit things, such as where you are in a show. */
@Composable
fun glowColour(): Color = LocalPageLight.current?.tones?.glow ?: MaterialTheme.colorScheme.primary

/** What controls are filled with on a lit page: a veil over its colour. */
@Composable
fun veil(alpha: Float = 0.13f): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

/** The most suitable theme colour in these ARGB pixels (null if all grey). */
fun seedFromPixels(pixels: IntArray): Int? {
    val opaque = pixels.filter { (it ushr 24) == 0xFF }.toIntArray()
    if (opaque.isEmpty()) return null
    val quantized = QuantizerCelebi.quantize(opaque, 128)
    // fallback = 0 marks "nothing colourful"; filter drops greys and tiny areas.
    return Score.score(quantized, 1, 0, true).firstOrNull()?.takeIf { it != 0 }
}

/** The scheme with its surfaces in the steps of a page lit by the same picture (see [Tones]). */
internal fun ColorScheme.onPage(seed: Int, dark: Boolean): ColorScheme {
    val page = Tones.of(seed, black = false, dark = dark).page
    if (!dark) return copy(background = page, surface = page)
    val hue = Hct.fromInt(seed)
    fun tone(t: Double) = Color(Hct.from(hue.hue, 20.0, t).toInt())
    return copy(
        background = page, surface = page, surfaceContainerLow = tone(13.0), surfaceContainer = tone(15.0),
        surfaceContainerHigh = tone(19.0), surfaceContainerHighest = tone(25.0),
    )
}
