package app.materialbox.player

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.Season
import coil3.compose.AsyncImage

/** Watched ticks and resume progress for this title's episodes, by video ID. */
data class EpisodeProgress(val watched: Set<String> = emptySet(), val progress: Map<String, Float> = emptyMap())

/** The seasons to offer: real seasons first, specials last. */
internal fun Details.orderedSeasons(): List<Season> =
    seasons.filter { it.episodes.isNotEmpty() }.sortedWith(compareBy({ it.number == 0 }, { it.number }))

@Composable
private fun SeasonChips(seasons: List<Season>, selected: Int, onSelect: (Int) -> Unit, padding: PaddingValues) {
    LazyRow(contentPadding = padding, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(seasons, key = { it.number }) { s ->
            FilterChip(
                shape = CircleShape,
                selected = s.number == selected,
                onClick = { onSelect(s.number) },
                label = { Text(s.label, color = if (s.number != selected) Color.White else Color.Unspecified) },
            )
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

/**
 * Fullscreen episode list, opened by swiping up on the video or its button. A panel over the lower part of the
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
        if (seasons.size > 1) SeasonChips(seasons, season.number, { seasonNumber = it }, PaddingValues(horizontal = 24.dp))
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
