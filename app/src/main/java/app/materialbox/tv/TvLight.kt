package app.materialbox.tv

import androidx.compose.runtime.remember
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import app.materialbox.data.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.ArtworkColors
import app.materialbox.ui.FollowTitle
import app.materialbox.ui.PageLight
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.colourSource
import coil3.compose.AsyncImage

private const val FADE_MS = 250
/** How long the remote has to rest on a title before its artwork is fetched. */
private const val SETTLE_MS = 200L

/** Works out [item]'s colour while its card is on screen, one card at a time, so it's ready when you get there. */
@Composable
internal fun ReadyColour(item: MediaItem) {
    if (LocalPageLight.current == null) return
    val context = LocalContext.current
    val url = item.colourSource ?: return
    LaunchedEffect(url) { oneAtATime.withLock { attempt { ArtworkColors.seed(context, url) } } }
}

private val oneAtATime = Mutex()

/**
 * The page behind everything: [light]'s title across the top right, melting into a page of its own colour.
 * Without [art] there's only the colour. [height] is how much of the page the picture covers; [dim] darkens it
 * while something is scrolled over it. The colour changes at once; the picture follows when you stay on a title.
 * TMDB's wide picture goes first, as addons sometimes send posters.
 */
@Composable
fun TvBackdrop(light: PageLight, art: Boolean = true, height: Float = 0.74f, dim: () -> Float = { 0f }) {
    val item = light.item
    FollowTitle(light, phone = false)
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
