package app.materialbox.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.*
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.materialbox.data.HomeLayout
import app.materialbox.data.RowStyle
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage

/** One catalog, drawn the way [style] says. */
@Composable
fun MediaRow(row: HomeRow, onOpen: (MediaItem) -> Unit, modifier: Modifier = Modifier, style: RowStyle = RowStyle.POSTERS) {
    Column(modifier) {
        RowTitle(row.title)
        when (style) {
            RowStyle.SPOTLIGHT -> Spotlight(row.items, onOpen)
            RowStyle.RANKED -> Ranked(row.items.take(HomeLayout.TOP), onOpen)
            RowStyle.WIDE -> LazyRow(contentPadding = RowPadding, horizontalArrangement = RowGap) {
                items(row.items, key = { it.id }) { item -> WideCard(item, { onOpen(item) }, Modifier.width(232.dp).height(136.dp)) }
            }
            RowStyle.POSTERS -> LazyRow(contentPadding = RowPadding, horizontalArrangement = RowGap) {
                items(row.items, key = { it.id }) { item -> PosterCard(item, onClick = { onOpen(item) }) }
            }
        }
    }
}

private val RowPadding = PaddingValues(horizontal = 16.dp)
private val RowGap = Arrangement.spacedBy(12.dp)

@Composable
fun RowTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

/** Large cards that squeeze and grow as they pass the edge. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Spotlight(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    val state = rememberCarouselState { items.size }
    HorizontalUncontainedCarousel(
        state = state,
        itemWidth = 316.dp,
        itemSpacing = 8.dp,
        contentPadding = RowPadding,
        modifier = Modifier.fillMaxWidth().height(204.dp),
    ) { i ->
        val item = items[i]
        val info = carouselItemDrawInfo
        Box(Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge).clickable { onOpen(item) }) {
            Artwork(item)
            // The caption fades as its card is squeezed, so it's never cut off.
            Caption(
                item,
                Modifier.align(Alignment.BottomStart).graphicsLayer {
                    val open = if (info.maxSize > info.minSize) (info.size - info.minSize) / (info.maxSize - info.minSize) else 1f
                    alpha = ((open - 0.6f) / 0.4f).coerceIn(0f, 1f)
                    translationX = info.maskRect.left
                },
                large = true,
            )
        }
    }
}

/** A chart: each poster stands in front of its number. */
@Composable
private fun Ranked(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    LazyRow(contentPadding = RowPadding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        itemsIndexed(items, key = { _, it -> it.id }) { i, item ->
            Box(
                Modifier
                    .width(if (i == 9) 212.dp else 176.dp)
                    .height(188.dp)
                    .clip(MaterialTheme.shapes.large)
                    .clickable(onClickLabel = "Open number ${i + 1}") { onOpen(item) },
            ) {
                Text(
                    "${i + 1}",
                    style = TextStyle(
                        brush = Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))),
                        fontFamily = MaterialTheme.typography.displayLarge.fontFamily,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 150.sp,
                        lineHeight = 150.sp,
                        letterSpacing = (-12).sp,
                    ),
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.align(Alignment.BottomStart).wrapContentWidth(Alignment.Start, unbounded = true).offset(y = 18.dp).clearAndSetSemantics {},
                )
                AsyncImage(
                    model = item.poster,
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .fillMaxHeight()
                        .aspectRatio(2f / 3f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
            }
        }
    }
}

@Composable
private fun WideCard(item: MediaItem, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.clip(MaterialTheme.shapes.extraLarge).clickable(onClick = onClick)) {
        Artwork(item)
        Caption(item, Modifier.align(Alignment.BottomStart))
    }
}

@Composable
private fun Artwork(item: MediaItem) {
    AsyncImage(
        model = item.background ?: item.poster,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerHighest),
    )
    Box(Modifier.fillMaxSize().background(CaptionShade))
}

private val CaptionShade = Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f))

@Composable
private fun Caption(item: MediaItem, modifier: Modifier, large: Boolean = false) {
    Column(modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
        Text(
            item.title,
            style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val facts = listOfNotNull(item.year?.take(4), item.genres.take(2).joinToString(" · ").ifBlank { null })
        if (large && facts.isNotEmpty()) {
            Text(facts.joinToString("  ·  "), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Something you're part way through: tap for its page, the button to carry on straight away, and a
 * long press for more. [busy] shows while its stream is being found.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ContinueCard(
    entry: WatchEntry,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
    busy: Boolean = false,
    onRemove: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
) {
    val haptics = LocalHapticFeedback.current
    Box(
        modifier
            .width(312.dp)
            .height(184.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .combinedClickable(
                onClick = onOpen,
                onLongClickLabel = "More options",
                onLongClick = onLongClick?.let { { haptics.performHapticFeedback(HapticFeedbackType.LongPress); it() } },
            ),
    ) {
        Artwork(entry.item)
        if (onRemove != null) FilledTonalIconButton(
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp).size(32.dp),
            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Black.copy(alpha = 0.45f), contentColor = Color.White),
        ) { Icon(Icons.Rounded.Close, "Remove from Continue watching", Modifier.size(18.dp)) }
        Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(entry.item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val left = ((entry.durationMs - entry.positionMs) / 60_000).takeIf { entry.durationMs > 0 && it > 0 }
                Text(
                    listOfNotNull(entry.episodeLabel.ifBlank { null }, left?.let { "$it min left" }).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Box(Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.3f))) {
                    Box(Modifier.fillMaxWidth(entry.progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primaryFixed, CircleShape))
                }
            }
            FilledIconButton(onClick = { if (!busy) onPlay() }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(52.dp)) {
                if (busy) LoadingIndicator(Modifier.size(32.dp), color = LocalContentColor.current)
                else Icon(Icons.Rounded.PlayArrow, "Continue ${entry.item.title}", Modifier.size(28.dp))
            }
        }
    }
}
