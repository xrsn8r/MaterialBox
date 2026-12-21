package app.materialbox.ui.components

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.materialbox.ui.SharedOrigin
import app.materialbox.ui.sharedArtwork
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clipToBounds
import kotlin.math.absoluteValue
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.TmdbArt
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.LocalAppContainer
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay

/** TMDB artwork for an item (null until loaded, or when TMDB isn't set up). */
@Composable
fun rememberTmdbArt(item: MediaItem): TmdbArt? {
    val tmdb = LocalAppContainer.current.tmdb
    val art by produceState<TmdbArt?>(null, item.id) { value = tmdb.art(item) }
    return art
}

/** Stylized title: addon logo, then TMDB logo, then text. Falls back to text if the image fails. */
@Composable
fun TitleLogo(
    item: MediaItem,
    logo: String?,
    maxHeight: Dp,
    textStyle: TextStyle,
    modifier: Modifier = Modifier,
    textAlign: TextAlign = TextAlign.Center,
    alignment: Alignment = Alignment.Center,
) {
    var failed by remember(logo) { mutableStateOf(false) }
    if (logo != null && !failed) {
        AsyncImage(
            model = logo,
            contentDescription = item.title,
            contentScale = ContentScale.Fit,
            alignment = alignment,
            onError = { failed = true },
            modifier = modifier.heightIn(max = maxHeight),
        )
    } else {
        Text(
            item.title,
            style = textStyle.withHalo(),
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.Bold,
            textAlign = textAlign,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = modifier,
        )
    }
}

/**
 * Full-bleed hero (Nuvio-style): swipeable backdrops under the status bar with the
 * title logo, a details line, a View Details button and page dots. Auto-advances.
 */
@Composable
fun HeroPager(
    items: List<MediaItem>,
    onOpen: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    onCurrentBackdrop: (String?) -> Unit = {},
    trailers: Boolean = false,
) {
    val height = (LocalConfiguration.current.screenHeightDp * 0.72f).dp
    // While a trailer plays, the carousel waits longer before moving on.
    var trailerPlaying by remember { mutableStateOf(false) }
    // Endless: a very long run of pages starting in the middle, each showing items[page % size],
    // so the carousel always moves forward (last → first) and can be swiped either way forever.
    val size = items.size
    val loops = if (size > 1) LOOPS else 1
    val pager = rememberPagerState(initialPage = if (size > 1) size * (LOOPS / 2) else 0) { size * loops }

    // Advance every 7 s; touching the pager restarts the timer (settledPage changes).
    // Only while the app is on screen: no waking up in the background to turn pages nobody sees.
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(pager.settledPage, size, trailerPlaying, app.materialbox.player.PlayerSession.covering, onScreen) {
        if (size < 2 || app.materialbox.player.PlayerSession.covering || !onScreen) return@LaunchedEffect
        delay(if (trailerPlaying) 45_000 else 7_000)
        pager.animateScrollToPage(pager.settledPage + 1)
    }

    Box(modifier.fillMaxWidth().height(height)) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            HeroPage(
                items[page % size], onOpen, current = page == pager.currentPage, onCurrentBackdrop,
                trailer = trailers && page == pager.settledPage,
                onTrailerPlaying = { trailerPlaying = it },
                // How far this page is from settled (0 = centred, 1 = a full page away); read while drawing.
                distance = { ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f) },
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            repeat(size) { i ->
                val selected = i == pager.currentPage % size
                val width by animateDpAsState(if (selected) 28.dp else 8.dp, label = "dot")
                Box(
                    Modifier
                        .height(8.dp)
                        .width(width)
                        .background(
                            if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f),
                            CircleShape,
                        )
                )
            }
        }
    }
}

private val HERO_MAX_BLUR = 28.dp

/** Pages either side of the start; far more than anyone will swipe. */
private const val LOOPS = 1000

@Composable
private fun HeroPage(
    item: MediaItem,
    onOpen: (MediaItem) -> Unit,
    current: Boolean,
    onCurrentBackdrop: (String?) -> Unit,
    trailer: Boolean = false,
    onTrailerPlaying: (Boolean) -> Unit = {},
    distance: () -> Float = { 0f },
) {
    // Opt-in trailer preview: after a few seconds on a settled page (Wi-Fi only), a muted
    // trailer fades in over the artwork once it's actually playing.
    val context = LocalContext.current
    val tmdb = LocalAppContainer.current.tmdb
    var trailerId by remember(item.id) { mutableStateOf<String?>(null) }
    var playing by remember(item.id) { mutableStateOf(false) }
    LaunchedEffect(trailer, item.id) {
        if (!trailer) { trailerId = null; playing = false; onTrailerPlaying(false); return@LaunchedEffect }
        delay(3_000)
        if (!isUnmetered(context)) return@LaunchedEffect
        trailerId = tmdb.info(item)?.trailers?.firstOrNull()?.youtubeId
    }
    val trailerAlpha by animateFloatAsState(if (playing) 1f else 0f, tween(800), label = "trailer")
    val art = rememberTmdbArt(item)
    val backdrop = item.background ?: art?.backdrop ?: item.poster
    LaunchedEffect(current, backdrop) { if (current) onCurrentBackdrop(backdrop) }
    val logo = item.logo ?: art?.logo
    val surface = MaterialTheme.colorScheme.surface

    // Clipped so the zoomed, blurred neighbours never spill into the current page or below the hero.
    // The page grows into the details page when opened (container transform, like posters).
    Box(Modifier.fillMaxSize().sharedArtwork(item.id, active = SharedOrigin.token == "hero|${item.id}").clipToBounds()) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                // Focus pull: the artwork blurs and eases back as it leaves the centre, and sharpens
                // as it settles. Done in the draw phase, so swiping doesn't recompose.
                .graphicsLayer {
                    val d = distance()
                    val radius = HERO_MAX_BLUR.toPx() * d
                    renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                    val scale = 1f + 0.06f * d
                    scaleX = scale
                    scaleY = scale
                },
        )
        trailerId?.let { id ->
            HeroTrailer(
                youtubeId = id,
                onPlaying = { playing = true; onTrailerPlaying(true) },
                onFailed = { trailerId = null; playing = false; onTrailerPlaying(false) },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = trailerAlpha },
            )
        }
        // Darken the top for the status bar, and fade into the page at the bottom.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.45f),
                    0.25f to Color.Transparent,
                    0.45f to Color.Transparent,
                    0.72f to surface.copy(alpha = 0.7f),
                    0.85f to surface.copy(alpha = 0.92f),
                    1f to surface,
                )
            )
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TitleLogo(
                item = item,
                logo = logo,
                maxHeight = 120.dp,
                textStyle = MaterialTheme.typography.displaySmall,
                modifier = Modifier.fillMaxWidth(0.8f).animateContentSize(),
            )
            val kind = when (item.kind) {
                MediaKind.ANIME -> "Anime"
                MediaKind.MOVIE -> "Movie"
                MediaKind.SERIES -> "Series"
            }
            val line = listOfNotNull(kind, item.genres.firstOrNull(), item.runtime, item.year?.take(4))
                .joinToString("  •  ")
            val onSurface = MaterialTheme.colorScheme.onSurface
            Text(line, style = MaterialTheme.typography.titleSmall.withHalo(), color = onSurface, textAlign = TextAlign.Center)
            item.rating?.takeIf { it.isNotBlank() }?.let {
                Text(
                    "IMDb $it",
                    style = MaterialTheme.typography.labelLarge,
                    color = onSurface,
                    modifier = Modifier
                        .background(surface.copy(alpha = 0.5f), RoundedCornerShape(6.dp))
                        .border(1.dp, onSurface.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
            Button(
                onClick = { SharedOrigin.tapped("hero", item.id); onOpen(item) },
                // High contrast in both modes: white in dark mode, near-black in light mode.
                colors = ButtonDefaults.buttonColors(containerColor = onSurface, contentColor = surface),
                modifier = Modifier.padding(top = 4.dp).height(52.dp).width(200.dp),
            ) { Text("View Details", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

/**
 * A soft glow in the background colour behind text drawn over artwork, so it stays readable on
 * busy or same-coloured images without the hard look of an outline.
 */
@Composable
fun TextStyle.withHalo(): TextStyle =
    copy(shadow = Shadow(color = MaterialTheme.colorScheme.surface.copy(alpha = 0.9f), blurRadius = 12f))
