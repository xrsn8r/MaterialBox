package app.materialbox.tv

import androidx.compose.runtime.remember
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.materialbox.data.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.ArtworkColors
import app.materialbox.ui.LocalPureBlack
import coil3.compose.AsyncImage
import com.materialkolor.hct.Hct

/** One picture's colour in the steps a page needs, from its foot to what shines on it. */
data class Tones(val foot: Color, val page: Color, val lit: Color, val glow: Color) {
    fun towards(to: Tones, by: Float) = if (by >= 1f) to else Tones(lerp(foot, to.foot, by), lerp(page, to.page, by), lerp(lit, to.lit, by), lerp(glow, to.glow, by))

    companion object {
        /** From a picture's main colour. [seed] is null for one without colour. */
        fun of(seed: Int?, black: Boolean): Tones {
            val c = Hct.fromInt(seed ?: Color.Gray.toArgb())
            fun step(chroma: Double, tone: Double) = Color(Hct.from(c.hue, if (seed == null) 0.0 else chroma, tone).toInt())
            return Tones(if (black) Color.Black else step(16.0, 5.0), step(22.0, 10.0), step(34.0, 24.0), step(52.0, 80.0))
        }
    }
}

/**
 * The colour the TV app is lit in: that of the title you're on. It's only read while drawing, so going from
 * one title to the next never rebuilds a page, which the small processors in TV boxes would struggle with.
 */
@Stable
class TvLight {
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

    suspend fun shine(seed: Int?, black: Boolean) {
        val to = Tones.of(seed, black)
        this.seed = seed
        if (to == tones) return
        from = now
        way.snapTo(0f)
        tones = to
        way.animateTo(1f, tween(FADE_MS))
    }
}

private const val FADE_MS = 250
/** How long the remote has to rest on a title before its artwork is fetched. */
private const val SETTLE_MS = 200L

/** The picture a title's colour comes from: its poster, which is already loaded when you get to it. */
private val MediaItem.colourSource get() = poster ?: background

/** Works out [item]'s colour while its card is on screen, one card at a time, so it's ready when you get there. */
@Composable
internal fun ReadyColour(item: MediaItem) {
    if (LocalTvLight.current == null) return
    val context = LocalContext.current
    val url = item.colourSource ?: return
    LaunchedEffect(url) { oneAtATime.withLock { attempt { ArtworkColors.seed(context, url) } } }
}

private val oneAtATime = Mutex()

/** Null where nothing lights the page: the player, signing in. */
val LocalTvLight = staticCompositionLocalOf<TvLight?> { null }

/**
 * The page behind everything: [light]'s title across the top right, melting into a page of its own colour.
 * Without [art] there's only the colour. [height] is how much of the page the picture covers; [dim] darkens it
 * while something is scrolled over it. The colour changes at once; the picture follows when you stay on a title.
 * TMDB's wide picture goes first, as addons sometimes send posters.
 */
@Composable
fun TvBackdrop(light: TvLight, art: Boolean = true, height: Float = 0.74f, dim: () -> Float = { 0f }) {
    val context = LocalContext.current
    val black = LocalPureBlack.current
    val item = light.item
    val source = item?.colourSource
    // By title: its details can come with another poster, which shouldn't change the colour under you.
    LaunchedEffect(item?.id, source != null, black) {
        // Without a picture yet, the last colours stay.
        if (source == null && item != null) return@LaunchedEffect
        light.shine(source?.let { attempt { ArtworkColors.seed(context, it) }.getOrNull() }, black)
    }
    val tmdb = LocalAppContainer.current.tmdb
    var url by remember { mutableStateOf<String?>(null) }
    var shownId by remember { mutableStateOf(item?.id) }
    if (art) LaunchedEffect(item) {
        if (item?.id != shownId) { url = null; shownId = item?.id; delay(SETTLE_MS) }
        url = item?.let { tmdb.art(it)?.backdrop ?: it.background ?: it.poster }
    }
    Box(
        Modifier.fillMaxSize().drawBehind {
            val t = light.now
            if (art) drawRect(t.page)
            else {
                drawRect(Brush.verticalGradient(0f to t.page, 1f to t.foot))
                drawRect(Brush.radialGradient(0f to t.lit, 1f to t.lit.copy(alpha = 0f), center = Offset(size.width * 0.85f, 0f), radius = size.width * 0.62f))
            }
        },
    ) {
        if (art) {
            Crossfade(url, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.8f).fillMaxHeight(height), tween(FADE_MS), label = "backdrop") { u ->
                if (u != null) AsyncImage(u, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.4f))
            }
            Box(
                Modifier.fillMaxSize().drawBehind {
                    val t = light.now
                    drawRect(Brush.horizontalGradient(0.2f to t.page, 0.42f to t.page.copy(alpha = 0.74f), 0.56f to t.page.copy(alpha = 0.5f), 0.76f to t.page.copy(alpha = 0f)))
                    drawRect(Brush.verticalGradient(height * 0.4f to t.page.copy(alpha = 0f), height * 0.72f to t.page.copy(alpha = 0.6f), height to t.page, 1f to t.foot))
                    val over = dim().coerceIn(0f, 1f)
                    if (over > 0f) drawRect(t.page, alpha = over)
                },
            )
        }
    }
}
