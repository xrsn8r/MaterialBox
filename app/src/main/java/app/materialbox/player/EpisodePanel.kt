package app.materialbox.player

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.layout.widthIn
import app.materialbox.ui.components.Pick
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.Season

/** Watched ticks and resume progress for this title's episodes, by video ID. */
data class EpisodeProgress(val watched: Set<String> = emptySet(), val progress: Map<String, Float> = emptyMap())

/** The seasons to offer: real seasons first, specials last. */
internal fun Details.orderedSeasons(): List<Season> =
    seasons.filter { it.episodes.isNotEmpty() }.sortedWith(compareBy({ it.number == 0 }, { it.number }))

/**
 * The episodes, beside the picture (or under it on an upright screen). The one that's playing is white. Playback carries on.
 */
@Composable
fun EpisodeList(
    details: Details,
    currentVideoId: String,
    loadingVideoId: String?,
    progress: EpisodeProgress,
    lit: Color,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    onEpisodeActions: (EpisodeItem) -> Unit = {},
) {
    val seasons = details.orderedSeasons()
    val playingSeason = seasons.firstOrNull { s -> s.episodes.any { it.videoId == currentVideoId } }?.number
    var seasonNumber by remember(playingSeason) { mutableIntStateOf(playingSeason ?: seasons.firstOrNull()?.number ?: 1) }
    val season = seasons.firstOrNull { it.number == seasonNumber } ?: seasons.firstOrNull() ?: return
    val episodes = remember(season) { season.episodes.sortedBy { it.number } }
    val listState = rememberLazyListState()
    val currentIndex = episodes.indexOfFirst { it.videoId == currentVideoId }
    LaunchedEffect(season.number, currentIndex) { listState.scrollToItem((currentIndex - 1).coerceAtLeast(0)) }
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(modifier) {
            Row(Modifier.padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (seasons.size > 1) LazyRow(Modifier.weight(1f), rememberLazyListState(seasons.indexOf(season).coerceAtLeast(0)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons, key = { it.number }) { s -> Pick(s.label, s.number == season.number, { seasonNumber = s.number }) }
                } else Text(season.label, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 4.dp))
                VideoButton(Icons.Rounded.Close, "Close episodes", onClose, Modifier.padding(start = 8.dp), size = 42.dp)
            }
            LazyColumn(state = listState, contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(episodes, key = { it.videoId }) { ep ->
                    val playing = ep.videoId == currentVideoId
                    val watched = ep.videoId in progress.watched
                    val ink = if (playing) Color.Black else Color.White
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (playing) Color.White else lit)
                            .combinedClickable(onClick = { if (!playing) onPlayEpisode(ep) }, onLongClickLabel = "Mark as watched", onLongClick = { onEpisodeActions(ep) })
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${ep.number}", style = MaterialTheme.typography.titleLarge, color = ink, modifier = Modifier.widthIn(min = 32.dp))
                        Column(Modifier.weight(1f)) {
                            Text(ep.title, style = MaterialTheme.typography.titleSmall, color = ink.copy(alpha = if (watched && !playing) 0.65f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val at = progress.progress[ep.videoId]
                            Text(
                                when { playing -> "Playing"; watched -> "Watched"; at != null && at > 0.01f -> "${(at * 100).toInt()}% watched"; else -> ep.released?.take(10) ?: "Episode ${ep.number}" },
                                style = MaterialTheme.typography.bodySmall, color = ink.copy(alpha = 0.65f), maxLines = 1,
                            )
                        }
                        if (ep.videoId == loadingVideoId) @OptIn(ExperimentalMaterial3ExpressiveApi::class) LoadingIndicator(Modifier.size(28.dp), color = ink)
                    }
                }
            }
        }
    }
}
