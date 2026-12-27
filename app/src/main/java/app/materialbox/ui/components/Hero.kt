package app.materialbox.ui.components

import android.graphics.Bitmap
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.layout
import app.materialbox.ui.LocalDarkTheme
import app.materialbox.ui.frosted
import coil3.BitmapImage
import coil3.Image
import coil3.request.ImageRequest
import coil3.request.allowHardware
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import app.materialbox.player.PlayerSession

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
        val dark = LocalDarkTheme.current
        var ink by remember(logo) { mutableStateOf(false) }
        AsyncImage(
            // Its pixels are read below, which hardware bitmaps don't allow.
            model = ImageRequest.Builder(LocalContext.current).data(logo).allowHardware(false).build(),
            contentDescription = item.title,
            onSuccess = { ink = isInk(it.result.image) },
            // A black logo can't be seen on a dark page, so it's drawn in white there.
            colorFilter = if (ink && dark) ColorFilter.tint(Color.White) else null,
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

/** Whether a logo is only black or dark grey, judging by a grid of its pixels. */
private fun isInk(image: Image): Boolean {
    val b = (image as? BitmapImage)?.bitmap ?: return false
    if (b.config == Bitmap.Config.HARDWARE || b.width < LOGO_GRID || b.height < LOGO_GRID) return false
    return isInk(IntArray(LOGO_GRID * LOGO_GRID) { b.getPixel(it % LOGO_GRID * b.width / LOGO_GRID, it / LOGO_GRID * b.height / LOGO_GRID) })
}

private const val LOGO_GRID = 32

internal fun isInk(pixels: IntArray): Boolean {
    val drawn = pixels.filter { (it ushr 24) > 128 }
    fun parts(p: Int) = intArrayOf(p shr 16 and 0xFF, p shr 8 and 0xFF, p and 0xFF)
    return drawn.isNotEmpty() && drawn.count { val c = parts(it); c.max() < 80 && c.max() - c.min() < 40 } > drawn.size * 0.85
}

/**
 * Full-bleed hero (Nuvio-style): swipeable backdrops under the status bar with the
 * title logo, a details line, a View Details button and page dots. Auto-advances.
 *
 * The artwork runs on [HERO_OVERHANG] behind the first row, so there's still picture for the glass button to
 * blur. [scrolled] says how much of the banner has scrolled away (0 to 1): the artwork fades with it, or its
 * end would vanish at once when the list drops the banner.
 */
@Composable
fun HeroPager(
    items: List<MediaItem>,
    onOpen: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    trailers: Boolean = false,
    scrolled: () -> Float = { 0f },
) {
    val screen = LocalConfiguration.current.screenHeightDp
    val height = (screen * 0.72f).dp
    val overhang = (screen * HERO_OVERHANG).dp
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
    LaunchedEffect(pager.settledPage, size, trailerPlaying, PlayerSession.covering, onScreen) {
        if (size < 2 || PlayerSession.covering || !onScreen) return@LaunchedEffect
        delay(if (trailerPlaying) 45_000 else 7_000)
        pager.animateScrollToPage(pager.settledPage + 1)
    }

    Box(
        modifier.fillMaxWidth().height(height).layout { measurable, limits ->
            val placed = measurable.measure(limits.copy(minHeight = limits.maxHeight + overhang.roundToPx(), maxHeight = limits.maxHeight + overhang.roundToPx()))
            layout(placed.width, limits.maxHeight) { placed.place(0, 0) }
        },
    ) {
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), beyondViewportPageCount = 1) { page ->
            HeroPage(
                items[page % size], onOpen, overhang, scrolled,
                trailer = trailers && page == pager.settledPage,
                onTrailerPlaying = { trailerPlaying = it },
                // How far this page is from settled (0 = centred, 1 = a full page away); read while drawing.
                distance = { ((pager.currentPage - page) + pager.currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f) },
            )
        }
        Row(
            Modifier.align(Alignment.BottomCenter).padding(bottom = overhang + 4.dp),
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
                            if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                            CircleShape,
                        )
                )
            }
        }
    }
}

private val HERO_MAX_BLUR = 28.dp

/** How far the artwork goes on below the banner, as a part of the screen's height. */
private const val HERO_OVERHANG = 0.083f

/** Pages either side of the start; far more than anyone will swipe. */
private const val LOOPS = 1000

@Composable
private fun HeroPage(
    item: MediaItem,
    onOpen: (MediaItem) -> Unit,
    overhang: Dp,
    scrolled: () -> Float,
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
    // The next best picture when one doesn't load.
    var broken by remember(item.id) { mutableStateOf(emptySet<String>()) }
    val pictures = listOfNotNull(item.background, art?.backdrop, item.poster)
    val backdrop = pictures.firstOrNull { it !in broken }
    val logo = item.logo ?: art?.logo
    val surface = MaterialTheme.colorScheme.surface
    val dark = LocalDarkTheme.current
    val haze = rememberHazeState()

    // Clipped so the zoomed, blurred neighbours never spill into the current page or below the hero.
    Box(Modifier.fillMaxSize().clipToBounds()) {
        Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - ((scrolled() - 0.5f) / 0.45f).coerceIn(0f, 1f) }.hazeSource(haze)) {
        AsyncImage(
            model = backdrop,
            onError = { backdrop?.let { broken = broken + it } },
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
                    0.2f to Color.Transparent,
                    0.42f to surface.copy(alpha = 0f),
                    // Dark text needs more light behind it than light text needs shade.
                    0.66f to surface.copy(alpha = if (dark) 0.42f else 0.62f),
                    0.84f to surface.copy(alpha = if (dark) 0.58f else 0.8f),
                    0.93f to surface.copy(alpha = if (dark) 0.84f else 0.93f),
                    1f to surface,
                )
            )
        )
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = overhang + 28.dp),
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
                        .background(surface.copy(alpha = 0.5f), CircleShape)
                        .border(1.dp, onSurface.copy(alpha = 0.6f), CircleShape)
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                )
            }
            Button(
                onClick = { onOpen(item) },
                // The same glass as the navigation bar.
                colors = ButtonDefaults.buttonColors(containerColor = Color.Transparent, contentColor = onSurface),
                modifier = Modifier.padding(top = 4.dp).height(52.dp).width(200.dp).frosted(haze),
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
