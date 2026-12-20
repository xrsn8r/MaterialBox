package app.materialbox.ui.screens

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.ui.graphics.Color
import app.materialbox.data.model.MediaKind
import app.materialbox.data.setWatchlisted
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.net.Uri
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import app.materialbox.data.CalendarEntry
import app.materialbox.data.DownloadStatus
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackRequest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.SimklStatus
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.PosterCard
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Simkl's lists from the last sync; null while loading or when not signed in. */
private sealed interface SimklState {
    data object Off : SimklState
    data object Loading : SimklState
    data class Ready(val lists: Map<SimklStatus, List<MediaItem>>) : SimklState
    data object Failed : SimklState
}

@Composable
fun LibraryScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit, onPlay: () -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Library", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(16.dp))
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 8.dp)) {
            listOf("Saved", "History", "Calendar", "Downloads").forEachIndexed { i, label ->
                SegmentedButton(selected = tab == i, onClick = { tab = i }, shape = SegmentedButtonDefaults.itemShape(i, 4), label = { Text(label, maxLines = 1) })
            }
        }
        when (tab) {
            0 -> SavedTab(contentPadding, onOpen)
            1 -> HistoryTab(contentPadding, onOpen)
            2 -> CalendarTab(contentPadding, onOpen)
            else -> DownloadsTab(contentPadding, onPlay)
        }
    }
}

@Composable
private fun SavedTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val history by container.library.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(initialValue = emptyList())
    val account by container.simkl.account.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    val cached by container.simkl.cachedLists.collectAsStateWithLifecycle()
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(account?.signedIn) {
        if (account?.signedIn == true) failed = runCatching { container.simkl.refreshLists() }.isFailure
    }
    val simkl: SimklState = when {
        account?.signedIn != true -> SimklState.Off
        cached != null -> SimklState.Ready(cached!!)
        failed -> SimklState.Failed
        else -> SimklState.Loading
    }
    val allSimklLists = (simkl as? SimklState.Ready)?.lists.orEmpty()
    val watchedAll by container.library.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    var kindFilter by rememberSaveable { mutableStateOf<MediaKind?>(null) }
    var unwatchedOnly by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(WatchlistSort.ADDED) }
    // Started titles: anything in progress or with a watched episode.
    val started = remember(history, watchedAll) { history.map { it.item.id }.toSet() + watchedAll.map { it.substringBefore('|') } }
    fun List<MediaItem>.filtered() = filter { (kindFilter == null || it.kind == kindFilter) && (!unwatchedOnly || it.id !in started) }
    val simklLists = allSimklLists.mapValues { (_, v) -> v.filtered() }
    // Your watchlist plus Simkl's Plan to Watch, without duplicates (newest additions first).
    val combinedWatchlist = sort.apply((watchlist + allSimklLists[SimklStatus.PLAN_TO_WATCH].orEmpty()).distinctBy { it.id }.filtered())

    val nothing = history.isEmpty() && combinedWatchlist.isEmpty() && simklLists.values.all { it.isEmpty() }
    var removing by remember { mutableStateOf<MediaItem?>(null) }
    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove from watchlist?") },
            text = {
                Text(
                    item.title + if (container.simkl.isPlanned(item.id)) " will also be removed from Plan to Watch on Simkl." else "",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    container.appScope.launch { container.setWatchlisted(item, false) }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }

    Column(Modifier.fillMaxSize()) {
        when (simkl) {
            SimklState.Loading -> SyncNote("Syncing with Simkl…")
            SimklState.Failed -> SyncNote("Couldn't reach Simkl. Showing what's on this phone.")
            else -> Unit
        }
        if (nothing && simkl != SimklState.Loading) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Things you start watching show up here so you can pick up where you left off. " +
                        "Tap the bookmark on any title to save it to your watchlist.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }
        LibraryFilters(
            kind = kindFilter, onKind = { kindFilter = it },
            unwatched = unwatchedOnly, onUnwatched = { unwatchedOnly = it },
            sort = sort, onSort = { sort = it },
        )
        LazyColumn(
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (combinedWatchlist.isEmpty() && simklLists.values.all { it.isEmpty() } && (kindFilter != null || unwatchedOnly)) {
                item { SyncNote("Nothing matches these filters.") }
            }
            if (history.isNotEmpty() && kindFilter == null && !unwatchedOnly) {
                item { Header("Continue watching") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(history, key = { it.item.id }) { entry ->
                            ContinueCard(entry, onOpen = { onOpen(entry.item) }) {
                                scope.launch { container.library.remove(entry.item.id) }
                            }
                        }
                    }
                }
            }
            if (combinedWatchlist.isNotEmpty()) {
                item { Header("Watchlist") }
                item { PosterRow(combinedWatchlist, onOpen, onLongClick = { removing = it }) }
            }
            for (status in listOf(SimklStatus.WATCHING, SimklStatus.ON_HOLD, SimklStatus.COMPLETED, SimklStatus.DROPPED)) {
                val items = simklLists[status].orEmpty()
                if (items.isEmpty()) continue
                item(key = status.name + "-h") { Header(status.label) }
                item(key = status.name) { PosterRow(items, onOpen) }
            }
        }
    }
}

@Composable
private fun SyncNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
    )
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun PosterRow(items: List<MediaItem>, onOpen: (MediaItem) -> Unit, onLongClick: ((MediaItem) -> Unit)? = null) {
    val haptics = LocalHapticFeedback.current
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.id }) { item ->
            PosterCard(
                item,
                onClick = { onOpen(item) },
                onLongClick = onLongClick?.let { f -> { haptics.performHapticFeedback(HapticFeedbackType.LongPress); f(item) } },
            )
        }
    }
}

@Composable
private fun ContinueCard(entry: WatchEntry, onOpen: () -> Unit, onRemove: () -> Unit) {
    Card(onClick = onOpen, shape = MaterialTheme.shapes.large, modifier = Modifier.width(300.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = entry.item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(72.dp).height(108.dp).clip(MaterialTheme.shapes.large),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(entry.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.episodeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { entry.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove from Continue watching") }
        }
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM")

@OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CalendarTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val entries by produceState<List<CalendarEntry>?>(null) {
        value = runCatching { container.calendar.upcoming() }.getOrDefault(emptyList())
    }
    val list = entries
    when {
        list == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(48.dp)) }
        list.isEmpty() -> Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "New episodes of shows you're watching, have on your watchlist or follow on Simkl show up here, " +
                    "from a week ago to two months ahead.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> {
            val today = LocalDate.now()
            LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
                list.groupBy { it.date }.forEach { (date, day) ->
                    item(key = "d-$date") {
                        val name = when (date) {
                            today -> "Today"
                            today.plusDays(1) -> "Tomorrow"
                            today.minusDays(1) -> "Yesterday"
                            else -> date.format(dayFormat)
                        }
                        Text(
                            name,
                            style = MaterialTheme.typography.titleMedium,
                            color = if (date < today) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                    items(day, key = { "${it.item.id}|${it.episode.videoId}" }) { e ->
                        ListItem(
                            onClick = { onOpen(e.item) },
                            leadingContent = {
                                AsyncImage(
                                    model = e.item.poster,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(48.dp).height(72.dp).clip(MaterialTheme.shapes.medium),
                                )
                            },
                            supportingContent = { Text("${e.label} · ${e.episode.title}", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        ) { Text(e.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadsTab(contentPadding: PaddingValues, onPlay: () -> Unit) {
    val container = LocalAppContainer.current
    val records by container.downloads.records.collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    // DownloadManager has no change callback; poll while this tab is open.
    val statuses by produceState(emptyMap<Long, DownloadStatus>(), records) {
        while (true) {
            value = withContext(Dispatchers.IO) { container.downloads.statuses(records) }
            // Fast while something is downloading, slow otherwise.
            delay(if (value.values.any { it.state == DownloadStatus.State.RUNNING || it.state == DownloadStatus.State.QUEUED }) 1_000 else 5_000)
        }
    }
    if (records.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "Download an episode or movie with the download button next to a stream. Downloads play without a connection.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
        items(records, key = { it.id }) { r ->
            val st = statuses[r.id]
            val done = st?.state == DownloadStatus.State.DONE
            ListItem(
                onClick = {
                    if (!done) return@ListItem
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
                leadingContent = {
                    AsyncImage(
                        model = r.item.poster,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(48.dp).height(72.dp).clip(MaterialTheme.shapes.medium),
                    )
                },
                supportingContent = {
                    Column {
                        Text(listOfNotNull(r.episodeLabel, r.episodeTitle).joinToString(" · "), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(statusText(st), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (st != null && st.state in setOf(DownloadStatus.State.RUNNING, DownloadStatus.State.QUEUED, DownloadStatus.State.PAUSED)) {
                            LinearProgressIndicator(progress = { st.progress }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                        }
                    }
                },
                trailingContent = {
                    IconButton(onClick = { scope.launch { container.downloads.delete(r) } }) {
                        Icon(Icons.Rounded.Delete, if (done) "Delete download" else "Cancel download")
                    }
                },
            ) { Text(r.item.title, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

private fun statusText(st: DownloadStatus?): String {
    fun size(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(b / (1L shl 30).toDouble()) else "${b / (1L shl 20)} MB"
    return when (st?.state) {
        null -> ""
        DownloadStatus.State.QUEUED -> "Waiting…"
        DownloadStatus.State.RUNNING -> if (st.total > 0) "${size(st.bytes)} of ${size(st.total)}" else "${size(st.bytes)}…"
        DownloadStatus.State.PAUSED -> "Paused (waiting for a connection)"
        DownloadStatus.State.DONE -> "Downloaded · ${size(st.total)} · tap to play"
        DownloadStatus.State.FAILED -> "Failed. The link may have expired; delete and download again."
        DownloadStatus.State.MISSING -> "File missing"
    }
}


/** How the watchlist is ordered. */
enum class WatchlistSort(val label: String) {
    ADDED("Recently added"), TITLE("Title A–Z"), YEAR("Newest release");

    fun apply(items: List<MediaItem>): List<MediaItem> = when (this) {
        ADDED -> items
        TITLE -> items.sortedBy { it.title.lowercase() }
        YEAR -> items.sortedByDescending { it.year?.take(4)?.toIntOrNull() ?: 0 }
    }
}

@Composable
private fun LibraryFilters(
    kind: MediaKind?, onKind: (MediaKind?) -> Unit,
    unwatched: Boolean, onUnwatched: (Boolean) -> Unit,
    sort: WatchlistSort, onSort: (WatchlistSort) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.padding(bottom = 8.dp),
    ) {
        item {
            Box {
                FilterChip(
                    selected = sort != WatchlistSort.ADDED,
                    onClick = { menu = true },
                    label = { Text(sort.label) },
                    leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, null, Modifier.size(18.dp)) },
                )
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    WatchlistSort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(option.label) },
                            onClick = { onSort(option); menu = false },
                            trailingIcon = { if (option == sort) Icon(Icons.Rounded.Check, null) },
                        )
                    }
                }
            }
        }
        val kinds = listOf(null to "All", MediaKind.ANIME to "Anime", MediaKind.SERIES to "Shows", MediaKind.MOVIE to "Movies")
        items(kinds, key = { it.second }) { (k, label) ->
            FilterChip(selected = kind == k, onClick = { onKind(k) }, label = { Text(label) })
        }
        item { FilterChip(selected = unwatched, onClick = { onUnwatched(!unwatched) }, label = { Text("Not started") }) }
    }
}

/** Everything watched, newest first, grouped by day. Long-press removes an entry. */
@Composable
private fun HistoryTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val log by container.library.log.collectAsStateWithLifecycle(initialValue = null)
    var clearing by remember { mutableStateOf(false) }
    val entries = log ?: return
    if (entries.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
            Text(
                "Episodes and films you watch are listed here, newest first.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
    val days = remember(entries) { entries.groupBy { dayLabel(it.updatedAt) }.toList() }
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

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(entry: WatchEntry, onClick: () -> Unit, onLongClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Remove from history")
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.width(120.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest)) {
            AsyncImage(model = entry.item.background ?: entry.item.poster, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color.Black.copy(alpha = 0.4f))) {
                Box(Modifier.fillMaxWidth(entry.progress).height(4.dp).background(MaterialTheme.colorScheme.primary))
            }
        }
        Column(Modifier.weight(1f)) {
            Text(entry.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(entry.episodeLabel.takeIf { it.isNotBlank() && it != "Movie" }, if (entry.progress >= 0.9f) "Finished" else "${(entry.progress * 100).toInt()}%", timeLabel(entry.updatedAt)).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun dayLabel(millis: Long): String {
    val zone = java.time.ZoneId.systemDefault()
    val day = java.time.Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    return when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(java.time.format.DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE, d MMMM" else "d MMMM yyyy"))
    }
}

private fun timeLabel(millis: Long): String =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime()
        .format(java.time.format.DateTimeFormatter.ofPattern("HH:mm"))
