package app.materialbox.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import app.materialbox.common.LiquidUnder
import app.materialbox.data.model.MediaItem
import app.materialbox.data.WatchEntry
import app.materialbox.player.PlayerSession
import app.materialbox.ui.LitBy
import app.materialbox.ui.melt
import app.materialbox.ui.veil
import coil3.compose.AsyncImage
import kotlin.math.absoluteValue
import kotlinx.coroutines.delay

private const val TURN_MS = 7_000L
private const val TRAILER_MS = 45_000L

/**
 * The top of Home in the Liquid glass style: the featured titles as large pictures you swipe through. The buttons
 * stay where they are, and the pictures pass behind their glass.
 */
@Composable
internal fun GlassHero(items: List<MediaItem>, saved: Set<String>, onOpen: (MediaItem) -> Unit, onPlay: (MediaItem) -> Unit, onSave: (MediaItem, Boolean) -> Unit, trailers: Boolean = false) {
    if (items.isEmpty()) return
    val pager = rememberPagerState { items.size }
    val current = items[pager.currentPage.coerceIn(items.indices)]
    LitBy(current)
    var trailerPlaying by remember { mutableStateOf(false) }
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    LaunchedEffect(pager.settledPage, items.size, trailerPlaying, PlayerSession.covering, onScreen) {
        if (items.size < 2 || PlayerSession.covering || !onScreen) return@LaunchedEffect
        delay(if (trailerPlaying) TRAILER_MS else TURN_MS)
        pager.animateScrollToPage((pager.settledPage + 1) % items.size)
    }
    val tall = (LocalConfiguration.current.screenHeightDp * 0.7f).dp.coerceIn(440.dp, 680.dp)
    LiquidUnder(Modifier.fillMaxWidth().height(tall), behind = {
        HorizontalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 1, key = { items.getOrNull(it)?.id ?: it }) { i ->
            val item = items.getOrNull(i) ?: return@HorizontalPager
            fun away() = (pager.currentPage - i) + pager.currentPageOffsetFraction
            Box(Modifier.fillMaxSize().clip(androidx.compose.ui.graphics.RectangleShape).clickable(null, null, onClickLabel = "Open ${item.title}") { onOpen(item) }) {
                // The picture moves slower than its page.
                Box(Modifier.fillMaxSize().graphicsLayer { translationX = away() * size.width * 0.35f }.melt(0.4f)) {
                    DeckPicture(item, distance = { 0f }, trailer = trailers && i == pager.settledPage, onTrailerPlaying = { trailerPlaying = it })
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).padding(start = 24.dp, end = 24.dp, bottom = 118.dp).graphicsLayer { alpha = (1f - 1.6f * away().absoluteValue).coerceIn(0f, 1f) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    val art = rememberTmdbArt(item)
                    TitleLogo(item, item.logo ?: art?.logo, maxHeight = 104.dp, textStyle = MaterialTheme.typography.displaySmall, modifier = Modifier.widthIn(max = 290.dp))
                    TitleFacts(emptyList(), listOfNotNull(item.genres.firstOrNull(), item.year?.take(4), item.rating?.takeIf { it.isNotBlank() }?.let { "IMDb $it" }), Modifier.padding(top = 14.dp))
                }
            }
        }
    }) {
        Column(Modifier.align(Alignment.BottomCenter).padding(bottom = 20.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                MainButton("Play", { onPlay(current) }, Modifier.widthIn(min = 170.dp), Icons.Rounded.PlayArrow, height = 52.dp)
                val on = current.id in saved
                RoundButton(if (on) Icons.Rounded.Check else Icons.Rounded.Add, if (on) "Remove from watchlist" else "Add to watchlist", { onSave(current, !on) }, size = 52.dp)
            }
            if (items.size > 1) Row(Modifier.clearAndSetSemantics {}, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                items.indices.forEach { i ->
                    val wide by animateDpAsState(if (i == pager.currentPage) 20.dp else 7.dp, label = "dot")
                    Box(Modifier.size(wide, 7.dp).background(Color.White.copy(alpha = if (i == pager.currentPage) 1f else 0.35f), CircleShape))
                }
            }
        }
    }
}

/** What you're watching: wide pictures to carry on with, and below each how far you are. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GlassContinue(watching: List<WatchEntry>, busyId: String?, onPlay: (WatchEntry) -> Unit, onMore: (WatchEntry) -> Unit) = Column {
    val haptics = LocalHapticFeedback.current
    RowTitle("Continue watching")
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(watching, key = { it.item.id }) { entry ->
            val item = entry.item
            Column(
                Modifier.animateItem().width(252.dp).clip(MaterialTheme.shapes.large).combinedClickable(
                    onLongClickLabel = "More options", onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onMore(entry) }, onClick = { onPlay(entry) },
                ).semantics(mergeDescendants = true) { contentDescription = "Continue ${item.title}" },
            ) {
                Box(Modifier.fillMaxWidth().height(142.dp).clip(MaterialTheme.shapes.large).background(veil())) {
                    AsyncImage(item.background ?: item.poster, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    ProgressLine(entry.progress, Modifier.align(Alignment.BottomCenter).padding(12.dp), Color.White)
                    if (busyId == item.id) LoadingIndicator(Modifier.align(Alignment.Center).size(44.dp), color = Color.White)
                }
                Text(item.title, Modifier.padding(top = 9.dp, start = 2.dp, end = 2.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(entry.episodeLabel.ifBlank { null }, entry.left()).joinToString(" · "), Modifier.padding(top = 2.dp, start = 2.dp, end = 2.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
