package app.materialbox.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.scrollable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlayerSession
import app.materialbox.ui.LitBy
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.LocalPageLight
import app.materialbox.common.LocalPowerSave
import app.materialbox.ui.glowColour
import app.materialbox.ui.melt
import app.materialbox.ui.shine
import coil3.compose.AsyncImage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.absoluteValue

/** One card of Home's deck: something you're watching ([entry]), or a title from your catalogs. */
data class DeckCard(val item: MediaItem, val entry: WatchEntry? = null)

/** What you're watching first, then the featured titles that aren't among it. */
fun deckOf(watching: List<WatchEntry>, featured: List<MediaItem>): List<DeckCard> {
    val ids = watching.map { it.item.id }.toSet()
    return watching.map { DeckCard(it.item, it) } + featured.filter { it.id !in ids }.map { DeckCard(it) }
}

private val CardWidth = 218.dp
private val CardHeight = 128.dp
private val Side = 16.dp
private val MaxBlur = 28.dp
private const val TURN_MS = 7_000L
private const val TRAILER_MS = 45_000L

/**
 * The top of Home: a row of cards, and the picture, words and colour of the one it's on. Swipe the cards or
 * the picture. Tapping another card goes to it; tapping the one it's on carries on watching, or opens it.
 *
 * Featured titles turn by themselves. What you're watching stays put.
 */
@Composable
fun Deck(
    cards: List<DeckCard>,
    onOpen: (MediaItem) -> Unit,
    onPlay: (WatchEntry) -> Unit,
    onMore: (WatchEntry) -> Unit,
    modifier: Modifier = Modifier,
    busyId: String? = null,
    trailers: Boolean = false,
) {
    if (cards.isEmpty()) return
    val pager = rememberPagerState { cards.size }
    // The row below is laid out a moment later than the pager hears how many cards there are, so it always asks for the newest.
    val newest by rememberUpdatedState(cards)
    val current = cards[pager.currentPage.coerceIn(cards.indices)]
    val settled = cards[pager.settledPage.coerceIn(cards.indices)]
    LitBy(current.item)

    // Something you just watched moves to the front, and the deck with it.
    val first = cards.first().entry?.item?.id
    var led by remember { mutableStateOf(first) }
    LaunchedEffect(first) { if (first != led) { led = first; pager.scrollToPage(0) } }

    var trailerPlaying by remember { mutableStateOf(false) }
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(pager.settledPage, cards.size, trailerPlaying, PlayerSession.covering, onScreen) {
        if (settled.entry != null || PlayerSession.covering || !onScreen) return@LaunchedEffect
        val featured = cards.indices.filter { cards[it].entry == null }
        if (featured.size < 2) return@LaunchedEffect
        delay(if (trailerPlaying) TRAILER_MS else TURN_MS)
        pager.animateScrollToPage(if (pager.settledPage == featured.last()) featured.first() else pager.settledPage + 1)
    }

    val tall = (LocalConfiguration.current.screenHeightDp * 0.66f).dp.coerceIn(400.dp, 620.dp)
    Box(modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(tall).clipToBounds().melt()) {
            // The one it's on and its neighbours: each is as clear as it is near.
            for (i in (pager.currentPage - 1)..(pager.currentPage + 1)) cards.getOrNull(i)?.let { card ->
                key(card.item.id) {
                    DeckPicture(
                        card.item, distance = { pager.away(i) },
                        trailer = trailers && card.entry == null && i == pager.settledPage,
                        onTrailerPlaying = { trailerPlaying = it },
                    )
                }
            }
        }
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(tall - 28.dp)
                    .scrollable(pager, Orientation.Horizontal, reverseDirection = true, flingBehavior = PagerDefaults.flingBehavior(pager))
                    .clickable(null, null, onClickLabel = "Open ${current.item.title}") { onOpen(current.item) }
                    .padding(horizontal = Side)
                    .graphicsLayer { alpha = (1f - 2f * pager.currentPageOffsetFraction.absoluteValue).coerceIn(0f, 1f) },
                verticalArrangement = Arrangement.Bottom,
            ) { DeckWords(current) }
            BoxWithConstraints(Modifier.padding(top = 20.dp)) {
                HorizontalPager(
                    pager,
                    pageSize = PageSize.Fixed(CardWidth),
                    pageSpacing = 14.dp,
                    // Room at the end, so the last card can get to the front too.
                    contentPadding = PaddingValues(start = Side, end = (maxWidth - CardWidth - Side).coerceAtLeast(Side), top = 12.dp, bottom = 12.dp),
                    key = { newest.getOrNull(it)?.item?.id ?: it },
                ) { i ->
                    val scope = rememberCoroutineScope()
                    val card = newest.getOrNull(i) ?: return@HorizontalPager
                    val on = i == pager.currentPage
                    DeckCardView(
                        card, on, busy = busyId == card.item.id, near = { 1f - pager.away(i) },
                        onClick = {
                            when {
                                !on -> scope.launch { pager.animateScrollToPage(i) }
                                card.entry != null -> onPlay(card.entry)
                                else -> onOpen(card.item)
                            }
                        },
                        onLongClick = card.entry?.let { { onMore(it) } },
                    )
                }
            }
        }
    }
}

/** How far page [i] is from being the one the deck is on: 0 to 1. Read while drawing. */
private fun PagerState.away(i: Int) = ((currentPage - i) + currentPageOffsetFraction).absoluteValue.coerceIn(0f, 1f)

@Composable
internal fun DeckPicture(item: MediaItem, distance: () -> Float, trailer: Boolean, onTrailerPlaying: (Boolean) -> Unit) {
    val context = LocalContext.current
    val tmdb = LocalAppContainer.current.tmdb
    val still = LocalPowerSave.current
    // A muted trailer fades in over the picture once it's playing. Opt-in, and only on Wi-Fi.
    var trailerId by remember { mutableStateOf<String?>(null) }
    var playing by remember { mutableStateOf(false) }
    LaunchedEffect(trailer) {
        if (!trailer) {
            if (trailerId != null) { trailerId = null; playing = false; onTrailerPlaying(false) }
            return@LaunchedEffect
        }
        delay(3_000)
        if (isUnmetered(context)) trailerId = tmdb.info(item)?.trailers?.firstOrNull()?.youtubeId
    }
    val shown by animateFloatAsState(if (playing) 1f else 0f, tween(800), label = "trailer")
    val art = rememberTmdbArt(item)
    // The next best picture when one doesn't load.
    var broken by remember { mutableStateOf(emptySet<String>()) }
    val picture = listOfNotNull(item.background, art?.backdrop, item.poster).firstOrNull { it !in broken }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 1f - distance() }) {
        AsyncImage(
            model = picture,
            onError = { picture?.let { broken = broken + it } },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize().graphicsLayer {
                // It comes into focus as it arrives.
                val d = distance()
                val radius = if (still) 0f else MaxBlur.toPx() * d
                renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                scaleX = 1f + 0.06f * d; scaleY = scaleX
            },
        )
        trailerId?.let { id ->
            HeroTrailer(
                youtubeId = id,
                onPlaying = { playing = true; onTrailerPlaying(true) },
                onFailed = { trailerId = null; playing = false; onTrailerPlaying(false) },
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = shown },
            )
        }
    }
}

/** Title, facts and a line or two about it, like the TV's Home. */
@Composable
private fun DeckWords(card: DeckCard) {
    val item = card.item
    val art = rememberTmdbArt(item)
    TitleLogo(
        item, item.logo ?: art?.logo, maxHeight = 92.dp, textStyle = MaterialTheme.typography.headlineLarge,
        textAlign = TextAlign.Start, alignment = Alignment.BottomStart, modifier = Modifier.widthIn(max = 250.dp),
    )
    TitleFacts(
        listOfNotNull(card.entry?.episodeLabel?.ifBlank { null }),
        listOfNotNull(item.year?.take(4), item.genres.firstOrNull(), item.rating?.takeIf { it.isNotBlank() }?.let { "IMDb $it" }),
        Modifier.padding(top = 14.dp),
    )
    item.description?.takeIf { it.isNotBlank() }?.let {
        Text(
            it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp).widthIn(max = 480.dp),
        )
    }
}

/** A line of facts with [lit] ones first, in the page's own colour. */
@Composable
fun TitleFacts(lit: List<String>, plain: List<String>, modifier: Modifier = Modifier) {
    if (lit.isEmpty() && plain.isEmpty()) return
    val glow = glowColour()
    Text(
        buildAnnotatedString {
            (lit + plain).forEachIndexed { i, fact ->
                if (i > 0) append("  ·  ")
                if (i < lit.size) withStyle(SpanStyle(glow, fontWeight = FontWeight.Bold)) { append(fact) } else append(fact)
            }
        },
        style = MaterialTheme.typography.titleSmall.withHalo(), color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f), modifier = modifier,
    )
}

private val CardShade = Brush.verticalGradient(0.3f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.82f))

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DeckCardView(card: DeckCard, on: Boolean, busy: Boolean, near: () -> Float, onClick: () -> Unit, onLongClick: (() -> Unit)?) {
    val haptics = LocalHapticFeedback.current
    val light = LocalPageLight.current
    val shape = MaterialTheme.shapes.large
    val outline = MaterialTheme.colorScheme.onSurface
    val entry = card.entry
    Box(
        Modifier
            .size(CardWidth, CardHeight)
            .drawBehind { if (light != null) near().let { if (it > 0.02f) shine(shape, light.now.glow, it) } }
            .drawWithContent {
                drawContent()
                val line = 3.dp.toPx()
                near().let { if (it > 0.02f) drawOutline(shape.createOutline(size, layoutDirection, this), outline, alpha = it, style = Stroke(line)) }
            }
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .combinedClickable(
                onClick = onClick,
                onLongClickLabel = if (onLongClick != null) "More options" else null,
                onLongClick = onLongClick?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            )
            .semantics(mergeDescendants = true) {
                selected = on
                contentDescription = when {
                    !on -> "Show ${card.item.title}"
                    entry != null -> "Continue ${card.item.title}"
                    else -> "Open ${card.item.title}"
                }
            },
    ) {
        AsyncImage(card.item.background ?: card.item.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(CardShade))
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(card.item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val under = if (entry != null) entry.left() ?: entry.episodeLabel else card.item.genres.take(2).joinToString(" · ")
            if (under.isNotBlank()) Text(under, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry != null) ProgressLine(entry.progress, Modifier.padding(top = 8.dp), Color.White)
        }
        if (busy) LoadingIndicator(Modifier.align(Alignment.Center).size(44.dp), color = Color.White)
        else if (on && entry != null) Box(
            Modifier.align(Alignment.TopEnd).padding(10.dp).size(34.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.PlayArrow, null, Modifier.size(22.dp), tint = Color.Black) }
    }
}

/** "31 min left". Null when it isn't known. */
fun WatchEntry.left(): String? = ((durationMs - positionMs) / 60_000).takeIf { durationMs > 0 && it > 0 }
    ?.let { if (it >= 60) "${it / 60} h ${it % 60} min left" else "$it min left" }

/** How much of something has been watched. */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier, colour: Color = MaterialTheme.colorScheme.onSurface) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(CircleShape).background(colour.copy(alpha = 0.28f))) {
        Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(colour, CircleShape))
    }
}
