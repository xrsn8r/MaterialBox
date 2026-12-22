package app.materialbox.player

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.Season
import coil3.compose.AsyncImage
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.TextButton

/** What the watch view shows. Everything here comes from the installed addons (AIOStreams). */
data class WatchData(
    val details: Details? = null,
    val suggestions: List<MediaItem> = emptyList(),
)

/** The Up Next card in the watch view (the small player has no room for the fullscreen one). */
data class WatchUpNext(
    val episode: EpisodeItem?,
    val label: String?,
    val loading: Boolean,
    val failed: Boolean,
    /** Seconds until autoplay, or null when it won't autoplay. */
    val countdown: Int?,
    val onPlay: () -> Unit,
    val onDismiss: () -> Unit,
)

/** Watched ticks and resume progress for this title's episodes, by video ID. */
data class EpisodeProgress(val watched: Set<String> = emptySet(), val progress: Map<String, Float> = emptyMap())

/** The seasons to offer: real seasons first, specials last. */
internal fun Details.orderedSeasons(): List<Season> =
    seasons.filter { it.episodes.isNotEmpty() }.sortedWith(compareBy({ it.number == 0 }, { it.number }))

/**
 * The portrait "watch" view under the pinned player: an Episodes folder (shows only), the show's
 * details, then suggestions (hidden when the addons have none).
 */
@Composable
fun WatchContent(
    item: MediaItem,
    data: WatchData,
    upNext: WatchUpNext? = null,
    currentVideoId: String,
    loadingVideoId: String?,
    progress: EpisodeProgress,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onEpisodeActions: (EpisodeItem) -> Unit = {},
    onOpen: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
) {
    val details = data.details
    val episode = details?.seasons?.asSequence()?.flatMap { it.episodes.asSequence() }?.firstOrNull { it.videoId == currentVideoId }
    var headerPx by remember { mutableIntStateOf(0) }
    val headerDp = with(LocalDensity.current) { headerPx.toDp() }
    val surface = MaterialTheme.colorScheme.surface
    Box(modifier.fillMaxSize()) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = headerDp + 8.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (upNext != null) {
            item(key = "upnext") { UpNextRow(upNext, Modifier.padding(horizontal = 8.dp)) }
        }
        if (details != null && details.movie == null && details.orderedSeasons().isNotEmpty()) {
            item(key = "episodes") {
                EpisodesFolder(details, currentVideoId, loadingVideoId, progress, onPlayEpisode, onEpisodeActions, Modifier.padding(horizontal = 8.dp))
            }
        }
        item(key = "details") { ShowDetails(item, details, Modifier.padding(horizontal = 12.dp)) }
        if (data.suggestions.isNotEmpty()) {
            item(key = "suggestions") { Suggestions(data.suggestions, onOpen) }
        }
        item(key = "nav") { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
    }
    // What's playing, pinned under the player; the list scrolls under it and fades out softly.
    Column(Modifier.fillMaxWidth().onSizeChanged { headerPx = it.height }) {
        Column(Modifier.fillMaxWidth().background(surface).padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                episode?.title?.takeIf { it.isNotBlank() } ?: item.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val sub = listOfNotNull(
                if (episode != null) item.title else null,
                episode?.let { if (it.season > 0) "S${it.season} · E${it.number}" else "Special ${it.number}" },
            ).joinToString(" · ")
            if (sub.isNotEmpty()) {
                Text(sub, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.fillMaxWidth().height(20.dp).background(Brush.verticalGradient(listOf(surface, surface.copy(alpha = 0f)))))
    }
    }
}

@Composable
private fun EpisodesFolder(
    details: Details,
    currentVideoId: String,
    loadingVideoId: String?,
    progress: EpisodeProgress,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onEpisodeActions: (EpisodeItem) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val seasons = details.orderedSeasons()
    val playingSeason = seasons.firstOrNull { s -> s.episodes.any { it.videoId == currentVideoId } }?.number
    var open by rememberSaveable { mutableStateOf(true) }
    var seasonNumber by remember(playingSeason) { mutableIntStateOf(playingSeason ?: seasons.first().number) }
    val season = seasons.firstOrNull { it.number == seasonNumber } ?: seasons.first()
    val episodes = remember(season) { season.episodes.sortedBy { it.number } }
    val chevron by animateFloatAsState(if (open) 180f else 0f, label = "chevron")

    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            Row(
                Modifier.fillMaxWidth().clickable { open = !open }.padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Episodes", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "${season.label} · ${episodes.size} episode${if (episodes.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(Icons.Rounded.ExpandMore, if (open) "Collapse episodes" else "Expand episodes", Modifier.rotate(chevron))
            }
            AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                Column {
                    if (seasons.size > 1) SeasonChips(seasons, season.number, { seasonNumber = it }, PaddingValues(horizontal = 10.dp))
                    val listState = rememberLazyListState()
                    val currentIndex = episodes.indexOfFirst { it.videoId == currentVideoId }
                    LaunchedEffect(season.number, currentIndex) {
                        if (currentIndex >= 0) listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
                    }
                    // A bounded inner list, so a long season doesn't push the details off screen.
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
                        contentPadding = PaddingValues(vertical = 8.dp),
                    ) {
                        items(episodes, key = { it.videoId }) { ep ->
                            EpisodeRow(
                                episode = ep,
                                playing = ep.videoId == currentVideoId,
                                loading = ep.videoId == loadingVideoId,
                                watched = ep.videoId in progress.watched,
                                progress = progress.progress[ep.videoId],
                                onClick = { onPlayEpisode(ep) },
                                onLongClick = { onEpisodeActions(ep) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun SeasonChips(seasons: List<Season>, selected: Int, onSelect: (Int) -> Unit, padding: PaddingValues, dark: Boolean = false) {
    LazyRow(contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(seasons, key = { it.number }) { s ->
            FilterChip(
                selected = s.number == selected,
                onClick = { onSelect(s.number) },
                label = { Text(s.label, color = if (dark && s.number != selected) Color.White else Color.Unspecified) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun EpisodeRow(
    episode: EpisodeItem,
    playing: Boolean,
    loading: Boolean,
    watched: Boolean,
    progress: Float?,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    val highlight = if (playing) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp)
            .clip(MaterialTheme.shapes.large)
            .background(highlight)
            .combinedClickable(onClick = { if (!playing) onClick() }, onLongClick = onLongClick)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        EpisodeThumb(episode, watched, progress, Modifier.width(128.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "${episode.number}. ${episode.title}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = if (playing) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
            )
            val status = when {
                playing -> "Now playing"
                loading -> "Finding a stream…"
                watched -> "Watched"
                else -> episode.released?.take(10)
            }
            status?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        when {
            loading -> LoadingIndicator(Modifier.size(28.dp))
            playing -> Icon(Icons.Rounded.GraphicEq, null, tint = MaterialTheme.colorScheme.primary)
            watched -> Icon(Icons.Rounded.CheckCircle, "Watched", tint = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun EpisodeThumb(episode: EpisodeItem, watched: Boolean, progress: Float?, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
        AsyncImage(model = episode.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        val shown = if (watched) 1f else progress
        if (shown != null && shown > 0.01f) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.4f))) {
                Box(Modifier.fillMaxWidth(shown.coerceIn(0f, 1f)).height(4.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
    }
}

@Composable
private fun ShowDetails(item: MediaItem, details: Details?, modifier: Modifier = Modifier) {
    val banner = details?.background ?: item.background ?: item.poster
    val description = details?.description ?: item.description
    val genres = details?.genres?.ifEmpty { null } ?: item.genres
    val meta = listOfNotNull(details?.year ?: item.year, details?.runtime ?: item.runtime).joinToString(" · ")
    val rating = details?.rating ?: item.rating
    var expanded by rememberSaveable { mutableStateOf(false) }

    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (banner != null) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.extraLarge)) {
                AsyncImage(model = banner, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.7f))
                    )
                )
                Text(
                    item.title,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
                )
            }
        } else {
            Text(item.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (meta.isNotBlank()) Text(meta, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            rating?.takeIf { it.isNotBlank() }?.let {
                Row(
                    Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.tertiaryContainer).padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.Star, null, Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onTertiaryContainer)
                    Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
                }
            }
        }
        if (genres.isNotEmpty()) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                genres.take(4).forEach { g ->
                    Text(
                        g,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.secondaryContainer).padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        description?.takeIf { it.isNotBlank() }?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded },
            )
        }
    }
}

@Composable
private fun Suggestions(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Watch next",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items, key = { it.id }) { s -> SuggestionCard(s, { onOpen(s) }) }
        }
    }
}

@Composable
private fun SuggestionCard(item: MediaItem, onClick: () -> Unit, width: Dp = 116.dp) {
    Column(Modifier.width(width).clip(MaterialTheme.shapes.large).clickable(onClick = onClick), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            AsyncImage(model = item.poster, contentDescription = item.title, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        Text(item.title, style = MaterialTheme.typography.labelLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 2.dp))
    }
}

/**
 * Fullscreen episode list, opened by swiping up on the video. A panel over the lower part of the
 * picture; playback carries on behind it.
 */
@Composable
fun EpisodeOverlayPanel(
    details: Details,
    currentVideoId: String,
    loadingVideoId: String?,
    progress: EpisodeProgress,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onEpisodeActions: (EpisodeItem) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val seasons = details.orderedSeasons()
    val playingSeason = seasons.firstOrNull { s -> s.episodes.any { it.videoId == currentVideoId } }?.number
    var seasonNumber by remember(playingSeason) { mutableIntStateOf(playingSeason ?: seasons.firstOrNull()?.number ?: 1) }
    val season = seasons.firstOrNull { it.number == seasonNumber } ?: seasons.firstOrNull() ?: return
    val episodes = remember(season) { season.episodes.sortedBy { it.number } }
    val listState = rememberLazyListState()
    val currentIndex = episodes.indexOfFirst { it.videoId == currentVideoId }
    LaunchedEffect(season.number, currentIndex) {
        if (currentIndex >= 0) listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Episodes", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Color.White, modifier = Modifier.weight(1f))
            Text(season.label, style = MaterialTheme.typography.labelLarge, color = Color.White.copy(alpha = 0.7f))
        }
        if (seasons.size > 1) SeasonChips(seasons, season.number, { seasonNumber = it }, PaddingValues(horizontal = 24.dp), dark = true)
        LazyRow(state = listState, contentPadding = PaddingValues(horizontal = 24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            itemsIndexed(episodes, key = { _, e -> e.videoId }) { _, ep ->
                val playing = ep.videoId == currentVideoId
                val watched = ep.videoId in progress.watched
                Column(
                    Modifier
                        .width(220.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (playing) Color.White.copy(alpha = 0.18f) else Color.Transparent)
                        .combinedClickable(onClick = { if (!playing) onPlayEpisode(ep) }, onLongClick = { onEpisodeActions(ep) })
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box {
                        EpisodeThumb(ep, watched, progress.progress[ep.videoId], Modifier.fillMaxWidth())
                        if (ep.videoId == loadingVideoId) {
                            @OptIn(ExperimentalMaterial3ExpressiveApi::class)
                            LoadingIndicator(Modifier.align(Alignment.Center).size(36.dp))
                        }
                    }
                    Text("${ep.number}. ${ep.title}", style = MaterialTheme.typography.titleSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        when { playing -> "Now playing"; watched -> "Watched"; else -> ep.released?.take(10) ?: "" },
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.7f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun UpNextRow(upNext: WatchUpNext, modifier: Modifier = Modifier) {
    val ep = upNext.episode ?: return
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.primaryContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.width(112.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
                AsyncImage(model = ep.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
            Column(Modifier.weight(1f)) {
                Text(
                    upNext.countdown?.let { "Up next in $it" } ?: "Up next",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                Text(
                    listOfNotNull(upNext.label, ep.title).joinToString(" · "),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                if (upNext.failed) Text("No stream found", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(horizontalAlignment = Alignment.End) {
                if (upNext.loading) LoadingIndicator(Modifier.size(32.dp))
                else FilledIconButton(onClick = upNext.onPlay, enabled = !upNext.failed) {
                    Icon(Icons.Rounded.PlayArrow, "Play next episode")
                }
                TextButton(onClick = upNext.onDismiss) { Text("Cancel") }
            }
        }
    }
}
