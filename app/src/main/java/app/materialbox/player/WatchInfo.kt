@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import app.materialbox.data.attempt
import androidx.compose.foundation.layout.only
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.model.Details
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer

/** What the watch view and the fullscreen episode list show, from the addons only (no TMDB/MDBList here). */
@Stable
internal class WatchInfo(val details: Details?, val suggestions: List<MediaItem>, val progress: EpisodeProgress) {
    val hasEpisodes get() = details?.let { it.movie == null && it.orderedSeasons().isNotEmpty() } == true
}

@Composable
internal fun rememberWatchInfo(request: PlaybackRequest): WatchInfo {
    val container = LocalAppContainer.current
    val itemId = request.item.id
    val details by produceState(request.details, itemId) {
        value = attempt { container.content.details(request.item) }.getOrNull() ?: request.details
    }
    val suggestions by produceState(emptyList<MediaItem>(), details?.item?.id) {
        value = details?.let { d -> attempt { container.content.suggestions(d) }.getOrDefault(emptyList()) }.orEmpty()
    }
    val watched by container.library.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    val history by container.library.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val progress = remember(watched, history, itemId) {
        val prefix = "$itemId|"
        EpisodeProgress(
            watched = watched.filter { it.startsWith(prefix) }.map { it.substringAfter('|') }.toSet(),
            progress = history.filter { it.item.id == itemId && it.durationMs > 0 }
                .associate { it.videoId to it.positionMs.toFloat() / it.durationMs },
        )
    }
    return remember(details, suggestions, progress) { WatchInfo(details, suggestions, progress) }
}
