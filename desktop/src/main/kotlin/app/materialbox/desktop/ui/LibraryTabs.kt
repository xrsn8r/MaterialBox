package app.materialbox.desktop.ui

import androidx.compose.material.icons.rounded.Close
import app.materialbox.data.historyLine
import app.materialbox.data.historyDays
import app.materialbox.data.attempt
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.CalendarEntry
import app.materialbox.data.DownloadRecord
import app.materialbox.data.DownloadStatus
import app.materialbox.data.calendarDay
import app.materialbox.data.model.MediaItem
import app.materialbox.desktop.AppContainer
import coil3.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.awt.Desktop
import java.time.LocalDate

/** The Library page's sections. */
enum class LibraryTab(val label: String) { TITLES("My titles"), HISTORY("History"), CALENDAR("Calendar"), DOWNLOADS("Downloads") }

/** Everything watched, newest first, under the day it was watched. */
@Composable
internal fun HistoryTab(nav: Nav) {
    val c = LocalContainer.current
    val log by c.library.log.collectAsState(null)
    var clearing by remember { mutableStateOf(false) }
    val entries = log ?: return
    if (entries.isEmpty()) {
        Empty("Nothing watched yet", "Episodes and films you watch are listed here, newest first.")
        return
    }
    val days = remember(entries) { historyDays(entries) }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageMargin, end = PageMargin, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item(key = "count") {
            Row(Modifier.fillMaxWidth().widthIn(max = 1000.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${entries.size} watched", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { clearing = true }) { Text("Clear") }
            }
        }
        days.forEach { (day, list) ->
            item(key = "d-$day") { Text(day, Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium) }
            items(list, key = { "${it.item.id}|${it.videoId}" }) { e ->
                TitleRow(e.item, historyLine(e), onClick = { nav.open(e.item) }) {
                    IconButton(onClick = { c.scope.launch { c.library.removeFromLog(e.item.id, e.videoId) } }) { Icon(Icons.Rounded.Close, "Remove ${e.item.title} from history") }
                }
            }
        }
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Clear watch history?") },
        text = { Text("This only clears this list. Continue watching, watched ticks and Simkl aren't changed.") },
        confirmButton = { Button(onClick = { clearing = false; c.scope.launch { c.library.clearLog() } }) { Text("Clear") } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Cancel") } },
    )
}

/** Episodes of shows you follow, from a week ago to two months ahead. */
@Composable
internal fun CalendarTab(nav: Nav) {
    val c = LocalContainer.current
    val entries by produceState<List<CalendarEntry>?>(null) { value = attempt { c.calendar.upcoming() }.getOrDefault(emptyList()) }
    val list = entries
    when {
        list == null -> Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        list.isEmpty() -> Empty("No upcoming episodes", "New episodes of shows you're watching or have on your watchlist show up here, from a week ago to two months ahead.")
        else -> CalendarList(list, nav::open)
    }
}

@Composable
internal fun CalendarList(list: List<CalendarEntry>, onOpen: (MediaItem) -> Unit) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageMargin, end = PageMargin, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val today = LocalDate.now()
        list.groupBy { it.date }.forEach { (date, day) ->
            item(key = "d-$date") {
                Text(
                    calendarDay(date, today), Modifier.padding(top = 12.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium,
                    color = if (date < today) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                )
            }
            items(day, key = { "${it.item.id}|${it.episode.videoId}" }) { e ->
                TitleRow(e.item, "${e.label} · ${e.episode.title}", onClick = { onOpen(e.item) })
            }
        }
    }
}

@Composable
internal fun DownloadsTab(nav: Nav) {
    val c = LocalContainer.current
    val records by c.downloads.records.collectAsState()
    val statuses by c.downloads.statuses.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { c.downloads.refresh() } }
    var deleting by remember { mutableStateOf<DownloadRecord?>(null) }
    if (records.isEmpty()) {
        Empty("No downloads", "Download an episode or movie with the download button next to a stream. Downloads play without a connection.")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = PageMargin, end = PageMargin, bottom = 120.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (statuses.values.any { it.active }) item(key = "hint") {
            Text("Downloads run while MaterialBox is open, and carry on next time if you close it.", Modifier.padding(bottom = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(records, key = { it.id }) { r ->
            val st = statuses[r.id]
            val done = st?.state == DownloadStatus.State.DONE
            TitleRow(
                r.item, listOfNotNull(r.episodeLabel, r.episodeTitle).joinToString(" · "),
                // A finished one plays; otherwise its page opens.
                onClick = { if (done) c.playDownload(r) else nav.open(r.item) },
                status = st,
            ) {
                if (done) IconButton(onClick = { c.downloads.fileOf(r)?.let(::showInFolder) }) { Icon(Icons.Rounded.FolderOpen, "Show in folder") }
                if (st?.state == DownloadStatus.State.FAILED || st?.state == DownloadStatus.State.MISSING) IconButton(onClick = { c.downloads.retry(r) }) { Icon(Icons.Rounded.Refresh, "Try again") }
                IconButton(onClick = { if (done) deleting = r else c.scope.launch { c.downloads.delete(r) } }) {
                    Icon(Icons.Rounded.Delete, if (st?.active == true) "Cancel download" else "Delete download")
                }
            }
        }
    }
    deleting?.let { r ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this download?") },
            text = { Text("${r.fileName} is removed from this computer.") },
            confirmButton = { Button(onClick = { deleting = null; c.scope.launch { c.downloads.delete(r) } }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Keep") } },
        )
    }
}

/** Plays a finished download from where it was left, without needing a connection. */
private fun AppContainer.playDownload(r: DownloadRecord) {
    val details = downloads.details(r.item.id) ?: return
    val episode = details.movie ?: details.seasons.flatMap { it.episodes }.firstOrNull { it.videoId == r.videoId } ?: return
    downloads.offline(r.item.id, r.videoId)?.let { player.play(details, episode, it) }
}

private fun showInFolder(file: java.io.File) {
    runCatching {
        if (System.getProperty("os.name").startsWith("Windows")) ProcessBuilder("explorer.exe", "/select,", file.absolutePath).start()
        else Desktop.getDesktop().open(file.parentFile)
    }
}

/** A title as a list row: poster, name, a line about the episode, and optional progress and buttons. */
@Composable
private fun TitleRow(item: MediaItem, subtitle: String, onClick: () -> Unit, status: DownloadStatus? = null, actions: @Composable RowScope.() -> Unit = {}) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth().widthIn(max = 1000.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                item.poster, null, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop,
                modifier = Modifier.width(56.dp).height(84.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(item.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (status != null) {
                    val failed = status.state == DownloadStatus.State.FAILED || status.state == DownloadStatus.State.MISSING
                    Text(status.text, style = MaterialTheme.typography.bodySmall, color = if (failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (status.active) LinearProgressIndicator(progress = { status.progress }, drawStopIndicator = {}, modifier = Modifier.fillMaxWidth().clip(CircleShape))
                }
            }
            actions()
        }
    }
}
