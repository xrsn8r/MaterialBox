package app.materialbox.player

import app.materialbox.data.attempt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.materialbox.data.DownloadStatus
import app.materialbox.data.Downloads
import app.materialbox.data.setWatchlisted
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.rememberOtherDevices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One pill in the row under the title. [on] fills it, for things that are saved or done. */
class WatchAction(val icon: ImageVector, val label: String, val on: Boolean = false, val onClick: () -> Unit)

/** What can be done with what's playing: save the title, download or tick off the episode, move it elsewhere. */
@Composable
internal fun rememberWatchActions(request: PlaybackRequest, info: WatchInfo, ui: PlayerUi): List<WatchAction> {
    val container = LocalAppContainer.current
    val details = info.details ?: request.details
    val item = details?.item ?: request.item
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(initialValue = emptyList())
    val saved = watchlist.any { it.id == item.id }
    val watched = request.videoId in info.progress.watched
    val episode = remember(details, request.videoId) {
        details?.movie?.takeIf { it.videoId == request.videoId }
            ?: details?.seasons?.firstNotNullOfOrNull { s -> s.episodes.firstOrNull { it.videoId == request.videoId } }
            ?: request.episode
    }

    val records by container.downloads.records.collectAsStateWithLifecycle(initialValue = emptyList())
    val record = records.firstOrNull { it.item.id == item.id && it.videoId == request.videoId }
    var download by remember(record?.id) { mutableStateOf<DownloadStatus?>(null) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(record?.id, lifecycle) {
        if (record == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            // Only while it's still coming in; a finished one is looked at once.
            do {
                download = withContext(Dispatchers.IO) { container.downloads.statuses(listOf(record))[record.id] }
                val more = download?.active == true
                if (more) delay(3_000)
            } while (more)
        }
    }

    return buildList {
        add(WatchAction(if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (saved) "Saved" else "Watchlist", saved) {
            container.appScope.launch { container.setWatchlisted(item, !saved) }
            ui.toast = if (saved) "Removed from your watchlist" else "Added to your watchlist"
        })
        val source = request.source
        val state = download
        when {
            state?.state == DownloadStatus.State.DONE -> add(WatchAction(Icons.Rounded.DownloadDone, "Downloaded", true) { ui.toast = "It's in Library, under Downloads" })
            state?.active == true -> add(
                WatchAction(Icons.Rounded.Downloading, if (state.total > 0) "${(state.progress * 100).toInt()}%" else "Downloading") { ui.toast = state.text }
            )
            // Nothing to offer for playlists, which can't be saved.
            source != null && source.addonName != Downloads.SOURCE && Downloads.canDownload(source) -> add(WatchAction(Icons.Rounded.Download, "Download") {
                container.appScope.launch {
                    val title = if (details?.movie == null) episode?.title else null
                    ui.toast = attempt { container.downloads.enqueue(item, request.videoId, request.episodeLabel, title, source) }
                        .fold({ "Downloading. It'll be in Library, under Downloads" }, { it.message ?: "Couldn't start the download" })
                }
            })
        }
        if (episode != null) add(WatchAction(if (watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, if (watched) "Watched" else "Mark watched", watched) {
            container.appScope.launch { container.progress.setWatched(item, listOf(episode), !watched) }
        })
        if (rememberOtherDevices().isNotEmpty()) add(WatchAction(Icons.Rounded.CastConnected, "Play on") { ui.sheet = Sheet.PLAY_ON })
    }
}

@Composable
internal fun WatchActionRow(actions: List<WatchAction>, modifier: Modifier = Modifier) {
    LazyRow(modifier, contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(actions) { a ->
            Surface(
                onClick = a.onClick,
                shape = CircleShape,
                color = if (a.on) MaterialTheme.colorScheme.secondaryContainer else watchSurface(),
                contentColor = if (a.on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.semantics { selected = a.on },
            ) {
                Row(
                    Modifier.height(40.dp).padding(start = 12.dp, end = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(a.icon, null, Modifier.size(20.dp))
                    Text(a.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                }
            }
        }
    }
}
