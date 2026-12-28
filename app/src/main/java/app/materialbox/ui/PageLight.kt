package app.materialbox.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.runtime.remember
import androidx.compose.material3.MaterialTheme
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import app.materialbox.data.attempt
import app.materialbox.data.model.MediaItem
import com.materialkolor.hct.Hct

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

/** Keeps [light] on the colour of the title it's on. */
@Composable
internal fun FollowTitle(light: PageLight, phone: Boolean = true) {
    val context = LocalContext.current
    val black = LocalPureBlack.current
    val dark = !phone || LocalDarkTheme.current
    val item = light.item
    val source = item?.colourSource
    // By title: its details can come with another poster, which shouldn't change the colour under you.
    LaunchedEffect(item?.id, source != null, black, dark) {
        // Without a picture yet, the last colours stay.
        if (source == null && item != null) return@LaunchedEffect
        val seed = source?.let { attempt { ArtworkColors.seed(context, it) }.getOrNull() }
        light.shine(seed, Tones.of(seed, black, dark, phone))
    }
}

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

/** Whether the page this is on is the one you're on, or on your way to. */
val LocalPageShown = staticCompositionLocalOf { true }

/** Puts the app in [item]'s colour while this page shows. */
@Composable
fun LitBy(item: MediaItem?) {
    val light = LocalPageLight.current ?: return
    val shown = LocalPageShown.current
    LaunchedEffect(shown, item?.id) { if (shown && item != null) light.item = item }
}

/** For pages without a title of their own: they keep the colour they were opened in. */
@Composable
fun KeepLight() {
    val light = LocalPageLight.current ?: return
    LitBy(remember { light.item })
}

/** The colour of small lit things, such as where you are in a show. */
@Composable
fun glowColour(): Color = LocalPageLight.current?.tones?.glow ?: MaterialTheme.colorScheme.primary

/** What controls are filled with on a lit page: a veil over its colour. */
@Composable
fun veil(alpha: Float = 0.13f): Color = MaterialTheme.colorScheme.onSurface.copy(alpha = alpha)

/** Artwork that melts into the page: it fades out from [from] of its height. */
fun Modifier.melt(from: Float = 0.45f) = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    drawRect(Brush.verticalGradient(from to Color.Black, (from + 1f) / 2 to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent), blendMode = BlendMode.DstIn)
}
