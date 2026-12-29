package app.materialbox.desktop.ui

import app.materialbox.common.pureBlack
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import app.materialbox.data.HiResArt
import app.materialbox.common.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.PageLight
import app.materialbox.ui.Tones
import app.materialbox.ui.colourSource
import app.materialbox.ui.onPage
import app.materialbox.ui.seedFromPixels
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.compose.LocalPlatformContext
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** What the pages are drawn in: dark or light, faded to true black or not, and the colour chosen in Settings. */
class Look(val dark: Boolean, val black: Boolean, val accent: Int)

val LocalLook = staticCompositionLocalOf { Look(dark = true, black = false, accent = Accent.VIOLET.seed.toInt()) }

/** The main colour of a picture, worked out once from a small copy of it. */
internal object PictureColours {
    private val seeds = ConcurrentHashMap<String, Int>()
    private const val NONE = 0

    /** Null when the picture can't be loaded or is all grey. */
    suspend fun of(context: PlatformContext, url: String): Int? {
        seeds[url]?.let { return it.takeIf { s -> s != NONE } }
        val request = ImageRequest.Builder(context).data(url).size(96).build()
        val picture = (SingletonImageLoader.get(context).execute(request) as? SuccessResult ?: return null).image
        val seed = withContext(Dispatchers.Default) {
            val bitmap = picture.toBitmap()
            seedFromPixels(IntArray(bitmap.width * bitmap.height) { bitmap.getColor(it % bitmap.width, it / bitmap.width) })
        }
        seeds[url] = seed ?: NONE
        return seed
    }
}

/** Works out [item]'s colour while its card is on screen, one card at a time, so it's ready when the mouse gets there. */
@Composable
internal fun ReadyColour(item: MediaItem) {
    if (LocalPageLight.current == null) return
    val context = LocalPlatformContext.current
    val url = item.colourSource ?: return
    LaunchedEffect(url) { oneAtATime.withLock { attempt { PictureColours.of(context, url) } } }
}

private val oneAtATime = Mutex()

/** Keeps [light] on the colour of the title it's on; before the first one, on the colour chosen in Settings. */
@Composable
internal fun FollowTitle(light: PageLight) {
    val context = LocalPlatformContext.current
    val look = LocalLook.current
    val item = light.item
    val source = item?.colourSource
    // By title: its details can come with another poster, which shouldn't change the colour under you.
    LaunchedEffect(item?.id, source != null, look.black, look.dark, look.accent) {
        // Without a picture yet, the last colours stay.
        if (source == null && item != null) return@LaunchedEffect
        val seed = if (source == null) look.accent else attempt { PictureColours.of(context, source) }.getOrNull()
        light.shine(seed, Tones.of(seed, look.black, look.dark))
    }
}

/** How long the mouse has to rest on a title before its artwork is fetched. */
private const val SETTLE_MS = 200L

/**
 * The page behind everything, as on TV: [light]'s title across the top right, melting into a page of its own
 * colour. Without [art] there's only the colour. [height] is how much of the page the picture covers; [dim] hides it
 * while something is scrolled over it. The colour changes at once; the picture follows when you stay on a title.
 */
@Composable
internal fun PageBackdrop(light: PageLight, art: Boolean, height: Float, dim: () -> Float = { 0f }) {
    val item = light.item
    FollowTitle(light)
    val tmdb = LocalContainer.current.tmdb
    var url by remember { mutableStateOf<String?>(null) }
    var shownId by remember { mutableStateOf(item?.id) }
    if (art) LaunchedEffect(item) {
        if (item?.id != shownId) { url = null; shownId = item?.id; delay(SETTLE_MS) }
        url = item?.let { HiResArt.backdrop(tmdb.art(it)?.backdrop ?: it.background) ?: it.poster }
    }
    Box(Modifier.fillMaxSize().drawBehind {
        val t = light.now
        if (art) drawRect(t.page)
        else {
            drawRect(Brush.verticalGradient(0f to t.page, 1f to t.foot))
            drawRect(Brush.radialGradient(0f to t.lit, 1f to t.lit.copy(alpha = 0f), center = Offset(size.width * 0.85f, 0f), radius = size.width * 0.62f))
        }
    }) {
        if (!art) return@Box
        Crossfade(url, Modifier.align(Alignment.TopEnd).fillMaxWidth(0.8f).fillMaxHeight(height), tween(250), label = "backdrop") { u ->
            if (u != null) AsyncImage(u, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, alignment = BiasAlignment(0f, -0.4f))
        }
        Box(Modifier.fillMaxSize().drawBehind {
            val t = light.now
            drawRect(Brush.horizontalGradient(0.2f to t.page, 0.42f to t.page.copy(alpha = 0.74f), 0.56f to t.page.copy(alpha = 0.5f), 0.76f to t.page.copy(alpha = 0f)))
            drawRect(Brush.verticalGradient(height * 0.4f to t.page.copy(alpha = 0f), height * 0.72f to t.page.copy(alpha = 0.6f), height to t.page, 1f to t.foot))
            val over = dim().coerceIn(0f, 1f)
            if (over > 0f) drawRect(t.page, alpha = over)
        })
    }
}

/** Buttons and choices in the colour of the title whose page this is. */
@Composable
internal fun ArtworkTheme(seed: Int?, content: @Composable () -> Unit) {
    val base = MaterialTheme.colorScheme
    val look = LocalLook.current
    val scheme = remember(seed, look, base) {
        seed?.let { s -> schemeFor(s, look.dark).let { if (look.black) it.pureBlack() else it.onPage(s, look.dark) } } ?: base
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialTheme.typography, shapes = MaterialTheme.shapes, content = content)
}
