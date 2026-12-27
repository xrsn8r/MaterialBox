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
import app.materialbox.ui.LocalAppContainer

/** The title that's playing and how far its episodes were watched, for the episode list. From the addons only. */
@Stable
internal class WatchInfo(val details: Details?, val progress: EpisodeProgress) {
    val hasEpisodes get() = details?.let { it.movie == null && it.orderedSeasons().isNotEmpty() } == true
}

@Composable
internal fun rememberWatchInfo(request: PlaybackRequest): WatchInfo {
    val container = LocalAppContainer.current
    val itemId = request.item.id
    val details by produceState(request.details, itemId) {
        value = attempt { container.content.details(request.item) }.getOrNull() ?: request.details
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
    return remember(details, progress) { WatchInfo(details, progress) }
}
