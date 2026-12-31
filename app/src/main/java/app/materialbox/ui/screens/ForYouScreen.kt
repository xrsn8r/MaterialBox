@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui.screens

import app.materialbox.common.seenThroughGlass
import app.materialbox.common.LiquidArea
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.animation.core.animateDpAsState
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.TitleFacts
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.MainButton
import app.materialbox.ui.veil
import app.materialbox.ui.melt
import app.materialbox.ui.LitBy
import app.materialbox.data.setWatchlisted
import app.materialbox.data.ai.costLabel
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.ai.Pick
import app.materialbox.data.ai.SuggestionsRepository.Saved
import app.materialbox.data.ai.SuggestionsRepository.Status
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.EmptyState
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.Placeholder
import app.materialbox.ui.components.RowTitle
import app.materialbox.ui.components.ScreenTitle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** The For you rows on Home, under Continue watching. Their titles open the page with the reasons. */
internal fun LazyListScope.suggestionRows(saved: Saved?, status: Status, onOpen: (MediaItem) -> Unit, onMore: () -> Unit) {
    val rows = saved?.rows.orEmpty()
    if (rows.isEmpty()) {
        if (status is Status.Working) item(key = "ai:loading") {
            Column {
                RowTitle("For you")
                Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(4) { Placeholder(Modifier.width(120.dp).height(180.dp), MaterialTheme.shapes.large) }
                }
            }
        }
        if (status is Status.Failed) item(key = "ai:failed") {
            NoteCard("Couldn't get suggestions", status.message, Modifier.padding(horizontal = 16.dp), onClick = onMore)
        }
    }
    rows.forEachIndexed { i, row ->
        item(key = "ai:$i") { MediaRow(HomeRow(row.heading, row.picks.map { it.item }), onOpen, onTitle = onMore) }
    }
}

/** One suggestion at a time, with why it was picked. */
@Composable
fun ForYouScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val suggestions = container.suggestions
    val saved by suggestions.saved.collectAsStateWithLifecycle()
    val status by suggestions.status.collectAsStateWithLifecycle()
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(emptyList())
    ForYouPage(
        saved ?: return, status, contentPadding, onOpen, onBack,
        onRefresh = suggestions::refresh,
        onDecline = { container.appScope.launch { suggestions.decline(it) } },
        kept = watchlist.map { it.id }.toSet(),
        onPlay = { PlayOnOpen.ask(it); onOpen(it) },
        onKeep = { item, on -> container.appScope.launch { container.setWatchlisted(item, on) } },
    )
}

@Composable
internal fun ForYouPage(
    saved: Saved,
    status: Status,
    contentPadding: PaddingValues,
    onOpen: (MediaItem) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDecline: (MediaItem) -> Unit,
    /** What's on the watchlist already. */
    kept: Set<String> = emptySet(),
    onPlay: (MediaItem) -> Unit = {},
    onKeep: (MediaItem, Boolean) -> Unit = { _, _ -> },
) {
    val picks = remember(saved) { saved.rows.flatMap { row -> row.picks.map { row.heading to it } }.distinctBy { it.second.item.id } }
    if (picks.isEmpty()) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            ScreenTitle("For you", Modifier.padding(horizontal = 16.dp), onBack = onBack)
            RefreshLine(saved, status, onRefresh, Modifier.padding(horizontal = 16.dp))
            if (status is Status.Idle) EmptyState(Icons.Rounded.AutoAwesome, "No suggestions yet", "Refresh to get a set based on what you've watched and saved.")
        }
        return
    }
    val pager = rememberPagerState { picks.size }
    val now = pager.currentPage.coerceAtMost(picks.lastIndex)
    LitBy(picks[now].second.item)
    val scope = rememberCoroutineScope()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            HorizontalPager(pager, Modifier.weight(1f), key = { picks.getOrNull(it)?.second?.item?.id ?: it }) { page ->
                val (heading, pick) = picks.getOrNull(page) ?: return@HorizontalPager
                PickPage(
                    pick, heading.takeIf { page >= (saved.rows.firstOrNull()?.picks?.size ?: 0) }, pick.item.id in kept,
                    onOpen = { onOpen(pick.item) }, onPlay = { onPlay(pick.item) }, onKeep = { onKeep(pick.item, it) }, onDecline = { onDecline(pick.item) },
                )
            }
            Text("More picks", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, top = 24.dp, bottom = 12.dp))
            val strip = rememberLazyListState()
            LaunchedEffect(now) { strip.animateScrollToItem((now - 1).coerceAtLeast(0)) }
            LazyRow(state = strip, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                itemsIndexed(picks, key = { _, p -> p.second.item.id }) { i, (_, pick) ->
                    val on = i == now
                    val edge by animateDpAsState(if (on) 3.dp else 0.dp, label = "edge")
                    AsyncImage(
                        pick.item.poster, "Show ${pick.item.title}", contentScale = ContentScale.Crop,
                        modifier = Modifier.animateItem().size(74.dp, 111.dp).clip(MaterialTheme.shapes.medium).background(veil())
                            .then(if (edge > 0.dp) Modifier.border(edge, MaterialTheme.colorScheme.onSurface, MaterialTheme.shapes.medium) else Modifier)
                            .clickable(role = Role.Button) { scope.launch { pager.animateScrollToPage(i) } },
                    )
                }
            }
        }
        val shade = MaterialTheme.colorScheme.background
        Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(shade.copy(alpha = 0.6f), Color.Transparent))).statusBarsPadding().padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            ScreenTitle("For you", onBack = onBack) {
                if (status is Status.Working) LoadingIndicator(Modifier.size(48.dp), color = MaterialTheme.colorScheme.onSurface)
                else RoundButton(Icons.Rounded.Refresh, "Get new picks", onRefresh, size = 48.dp)
            }
            if (status !is Status.Idle) Text(statusText(saved, status), style = MaterialTheme.typography.bodyMedium, color = if (status is Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
    }
}

@Composable
private fun PickPage(pick: Pick, heading: String?, kept: Boolean, onOpen: () -> Unit, onPlay: () -> Unit, onKeep: (Boolean) -> Unit, onDecline: () -> Unit) {
    val item = pick.item
    val art = rememberTmdbArt(item)
    LiquidArea { Box(Modifier.fillMaxSize()) {
        Box(Modifier.seenThroughGlass(Color.Black)) { AsyncImage(
            item.background ?: art?.backdrop ?: item.poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.8f).melt(0.35f).clickable(null, null, onClickLabel = "Open ${item.title}", onClick = onOpen),
        ) }
        Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 16.dp)) {
            TitleLogo(
                item, item.logo ?: art?.logo, maxHeight = 72.dp, textStyle = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Start,
                alignment = Alignment.BottomStart, modifier = Modifier.widthIn(max = 270.dp),
            )
            TitleFacts(listOfNotNull(heading), listOfNotNull(item.year, item.genres.firstOrNull() ?: SearchFilters.kindLabel(item.kind), item.rating?.let { "IMDb $it" }), Modifier.padding(top = 14.dp))
            if (pick.reason.isNotBlank()) Text(
                pick.reason, style = MaterialTheme.typography.bodyLarge.copy(fontSize = 20.sp, lineHeight = 27.sp, fontWeight = FontWeight.Medium),
                maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 14.dp).widthIn(max = 600.dp),
            )
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MainButton("Play", onPlay, icon = Icons.Rounded.PlayArrow)
                RoundButton(if (kept) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (kept) "Remove from watchlist" else "Add to watchlist", { onKeep(!kept) }, on = kept)
                RoundButton(Icons.Rounded.Close, "Not interested in ${item.title}", onDecline)
            }
        }
    } }
}

@Composable
private fun statusText(saved: Saved, status: Status) = when {
    status is Status.Working -> "Finding titles for you. This can take a minute."
    status is Status.Failed -> status.message
    saved.at == 0L -> "Nothing picked yet"
    else -> "Picked by ${saved.modelName}\n" + DateUtils.getRelativeTimeSpanString(saved.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS) +
        saved.cost?.takeIf { it > 0 }?.let { "  ·  cost ${costLabel(it)}" }.orEmpty()
}

/** Who picked these and when, with a button for a new set. */
@Composable
internal fun RefreshLine(saved: Saved, status: Status, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val working = status is Status.Working
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            statusText(saved, status),
            style = MaterialTheme.typography.bodyMedium,
            color = if (status is Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (working) LoadingIndicator(Modifier.size(40.dp))
        else FilledTonalButton(onClick = onRefresh, shapes = ButtonDefaults.shapes()) { Text("Refresh") }
    }
}

/** One suggestion as a card: poster, title and the reason for it. */
@Composable
internal fun PickCard(pick: Pick, modifier: Modifier = Modifier, onClick: () -> Unit, onDecline: (() -> Unit)? = null) {
    Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                model = pick.item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(64.dp).height(96.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(pick.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(pick.item.year, pick.item.genres.firstOrNull() ?: SearchFilters.kindLabel(pick.item.kind)).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (pick.reason.isNotBlank()) Text(pick.reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            if (onDecline != null) IconButton(onClick = onDecline) {
                Icon(Icons.Rounded.Close, "Not interested in ${pick.item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A tappable card with an icon, a line of text and a quieter one under it. */
@Composable
internal fun NoteCard(title: String, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
