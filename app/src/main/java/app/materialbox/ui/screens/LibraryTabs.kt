package app.materialbox.ui.screens

import app.materialbox.ui.components.MediaLine
import app.materialbox.data.historyDays
import app.materialbox.data.historyLine
import app.materialbox.common.attempt
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.rounded.Download
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.CalendarMonth
import app.materialbox.ui.components.EmptyState
import androidx.compose.foundation.background
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.net.Uri
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.produceState
import app.materialbox.data.CalendarEntry
import app.materialbox.data.calendarDay
import app.materialbox.data.DownloadStatus
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackRequest
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.launch
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CalendarTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val entries by produceState<List<CalendarEntry>?>(null) {
        value = attempt { container.calendar.upcoming() }.getOrDefault(emptyList())
    }
    val list = entries
    when {
        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
        list.isEmpty() -> EmptyState(
            Icons.Rounded.CalendarMonth,
            "No upcoming episodes",
            "New episodes of shows you're watching or have on your watchlist show up here, " +
                "from a week ago to two months ahead.",
        )
        else -> {
            val today = LocalDate.now()
            LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
                list.groupBy { it.date }.forEach { (date, day) ->
                    item(key = "d-$date") {
                        Text(
                            calendarDay(date, today),
                            style = MaterialTheme.typography.titleMedium,
                            color = if (date < today) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(day, key = { "${it.item.id}|${it.episode.videoId}" }) { e ->
                        MediaLine(
                            e.episode.thumbnail ?: e.item.background ?: e.item.poster, e.item.title, "${e.label} · ${e.episode.title}",
                            { onOpen(e.item) }, dim = date < today,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadsTab(contentPadding: PaddingValues, onPlay: () -> Unit) {
    val container = LocalAppContainer.current
    val records by container.downloads.records.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    // DownloadManager has no change callback; poll while this tab is open.
    val onScreen = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.STARTED)
    val statuses by produceState(emptyMap<Long, DownloadStatus>(), records, onScreen) {
        while (true) {
            if (!onScreen) { value = withContext(Dispatchers.IO) { container.downloads.statuses(records) }; break }
            value = withContext(Dispatchers.IO) { container.downloads.statuses(records) }
            // Fast while something is downloading, slow otherwise.
            delay(if (value.values.any { it.state == DownloadStatus.State.RUNNING || it.state == DownloadStatus.State.QUEUED }) 1_000 else 5_000)
        }
    }
    if (records.isEmpty()) {
        EmptyState(
            Icons.Rounded.DownloadForOffline,
            "No downloads",
            "Download an episode or movie with the download button next to a stream. Downloads play without a connection.",
        )
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
        items(records, key = { it.id }) { r ->
            val st = statuses[r.id]
            val done = st?.state == DownloadStatus.State.DONE
            MediaLine(
                r.item.background ?: r.item.poster, r.item.title,
                listOfNotNull(listOfNotNull(r.episodeLabel, r.episodeTitle).joinToString(" · ").ifBlank { null }, st?.text).joinToString("\n"),
                onClick = {
                    if (!done) return@MediaLine
                    scope.launch {
                        val engine = container.settings.engines.first()[r.item.kind] ?: container.settings.defaultEngine(r.item.kind)
                        PlaybackHandoff.current = PlaybackRequest(
                            item = r.item,
                            videoId = r.videoId,
                            episodeLabel = r.episodeLabel,
                            title = r.item.title,
                            url = Uri.fromFile(container.downloads.fileOf(r)).toString(),
                            headers = emptyMap(),
                            subtitles = r.subtitles,
                            engine = engine,
                            startPositionMs = container.library.resumePosition(r.item.id, r.videoId),
                        )
                        onPlay()
                    }
                },
                progress = st?.takeIf { it.active }?.progress,
            ) {
                IconButton(onClick = { scope.launch { container.downloads.delete(r) } }) {
                    Icon(Icons.Rounded.Delete, if (done) "Delete download" else "Cancel download")
                }
            }
        }
    }
}

/** Everything watched, newest first, grouped by day. Long-press removes an entry. */
@Composable
internal fun HistoryTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val log by container.library.log.collectAsStateWithLifecycle(initialValue = null)
    var clearing by remember { mutableStateOf(false) }
    val entries = log ?: return
    if (entries.isEmpty()) {
        EmptyState(Icons.Rounded.History, "Nothing watched yet", "Episodes and films you watch are listed here, newest first.")
        return
    }
    if (clearing) {
        AlertDialog(
            onDismissRequest = { clearing = false },
            title = { Text("Clear watch history?") },
            text = { Text("This only clears this list. Continue watching, watched ticks and Simkl aren't changed.") },
            confirmButton = { TextButton(onClick = { clearing = false; container.appScope.launch { container.library.clearLog() } }) { Text("Clear") } },
            dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
        )
    }
    val days = remember(entries) { historyDays(entries) }
    LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${entries.size} watched", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { clearing = true }) { Text("Clear") }
            }
        }
        for ((day, list) in days) {
            item(key = "h-$day") { Header(day) }
            items(list, key = { "${it.item.id}|${it.videoId}" }) { e ->
                HistoryRow(e, onClick = { onOpen(e.item) }, onLongClick = { container.appScope.launch { container.library.removeFromLog(e.item.id, e.videoId) } })
            }
        }
    }
}

@Composable
private fun HistoryRow(entry: WatchEntry, onClick: () -> Unit, onLongClick: () -> Unit) = MediaLine(
    entry.item.background ?: entry.item.poster, entry.item.title, historyLine(entry), onClick,
    progress = entry.progress, onLongClick = onLongClick, longClickLabel = "Remove from history",
)
