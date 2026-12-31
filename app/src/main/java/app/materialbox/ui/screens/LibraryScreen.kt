package app.materialbox.ui.screens

import androidx.compose.material3.MenuDefaults
import app.materialbox.common.windowGlass
import app.materialbox.common.LocalLiquidGlass
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawBehind
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.BookmarkRemove
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.clickable
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.saveable.listSaver
import app.materialbox.ui.components.withHalo
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.left
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.ProgressLine
import app.materialbox.ui.components.Pick
import app.materialbox.ui.components.MediaLine
import app.materialbox.ui.rememberArtworkSeed
import app.materialbox.ui.colourSource
import app.materialbox.ui.Tones
import app.materialbox.ui.LocalDarkTheme
import app.materialbox.ui.GlassSheet
import app.materialbox.ui.KeepLight
import app.materialbox.data.historyDays
import app.materialbox.data.historyLine
import app.materialbox.common.attempt
import androidx.compose.foundation.shape.CircleShape
import app.materialbox.ui.components.ScreenTitle
import app.materialbox.ui.components.rememberResumer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.material.icons.rounded.Download
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.currentStateAsState
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.VideoLibrary
import app.materialbox.ui.components.EmptyState
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.ui.graphics.Color
import app.materialbox.data.model.MediaKind
import app.materialbox.data.setWatchlisted
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import android.net.Uri
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.ui.graphics.vector.ImageVector


/** What the Library shows of what you saved. */
private class SavedView {
    var kind by mutableStateOf<MediaKind?>(null)
    var unwatched by mutableStateOf(false)
    var sort by mutableStateOf(WatchlistSort.ADDED)
    val changed get() = kind != null || unwatched || sort != WatchlistSort.ADDED

    companion object {
        val Saver = listSaver<SavedView, Any?>(
            { listOf(it.kind?.name, it.unwatched, it.sort.name) },
            { SavedView().apply { kind = (it[0] as String?)?.let(MediaKind::valueOf); unwatched = it[1] as Boolean; sort = WatchlistSort.valueOf(it[2] as String) } },
        )
    }
}

@Composable
fun LibraryScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit, onPlay: () -> Unit) {
    KeepLight()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val view = rememberSaveable(saver = SavedView.Saver) { SavedView() }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        ScreenTitle("Library", Modifier.padding(horizontal = 16.dp)) { if (tab == 0) ViewMenu(view) }
        LazyRow(
            Modifier.padding(bottom = 14.dp), contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) { items(libraryTabs.size) { i -> Pick(libraryTabs[i], i == tab, { tab = i }) } }
        when (tab) {
            0 -> SavedTab(view, contentPadding, onOpen)
            1 -> HistoryTab(contentPadding, onOpen)
            2 -> CalendarTab(contentPadding, onOpen)
            else -> DownloadsTab(contentPadding, onPlay)
        }
    }
}

private val libraryTabs = listOf("Saved", "History", "Calendar", "Downloads")

/** Everything you're watching or saved, each on a banner in its own colour. */
@Composable
private fun SavedTab(view: SavedView, contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val history by container.library.history.collectAsStateWithLifecycle(initialValue = null)
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(initialValue = null)
    val watchedAll by container.library.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    val resumer = rememberResumer()
    val watching = history ?: return
    val saved = watchlist ?: return
    // Started titles: anything in progress or with a watched episode.
    val started = remember(watching, watchedAll) { watching.map { it.item.id }.toSet() + watchedAll.map { it.substringBefore('|') } }
    if (watching.isEmpty() && saved.isEmpty()) {
        EmptyState(
            Icons.Rounded.VideoLibrary,
            "Your library is empty",
            "Things you start watching show up here so you can pick up where you left off. " +
                "Tap the bookmark on any title to save it to your watchlist.",
        )
        return
    }
    val entries = watching.associateBy { it.item.id }
    val savedIds = saved.map { it.id }.toSet()
    // What you're watching leads, unless you asked for another order.
    val list = view.sort.apply((watching.map { it.item } + saved).distinctBy { it.id })
        .filter { (view.kind == null || it.kind == view.kind) && (!view.unwatched || it.id !in started) }

    var more by remember { mutableStateOf<MediaItem?>(null) }
    more?.let { item ->
        SavedSheet(
            item, entries[item.id]?.episodeLabel, item.id in savedIds, watching = item.id in entries,
            onOpen = { onOpen(item) },
            onToggleSaved = { container.appScope.launch { container.setWatchlisted(item, item.id !in savedIds) } },
            onStopWatching = { container.appScope.launch { container.library.remove(item.id) } },
            onDismiss = { more = null },
        )
    }
    LazyVerticalGrid(
        GridCells.Adaptive(340.dp),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = contentPadding.calculateBottomPadding() + 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (list.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Nothing here matches.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        items(list, key = { it.id }) { item ->
            val entry = entries[item.id]
            Banner(
                item, entry,
                under = entry?.let { e -> listOfNotNull(e.episodeLabel.ifBlank { null }, e.left()).joinToString(" · ") }
                    ?: listOfNotNull(item.year?.take(4), if (item.id in started) null else "Not started").joinToString(" · "),
                onOpen = { onOpen(item) }, onPlay = entry?.let { { resumer.play(it) } }, busy = resumer.busyId == item.id,
                onMore = { more = item }, modifier = Modifier.animateItem(),
            )
        }
    }
}

/** A title in its own colour, its picture coming in from the right. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Banner(
    item: MediaItem, entry: WatchEntry?, under: String, onOpen: () -> Unit, onPlay: (() -> Unit)?, busy: Boolean, onMore: () -> Unit, modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val dark = LocalDarkTheme.current
    val seed = rememberArtworkSeed(item.colourSource)
    val ground by animateColorAsState(if (seed != null) Tones.of(seed, black = false, dark = dark).lit else MaterialTheme.colorScheme.surfaceContainerHigh, label = "ground")
    val art = rememberTmdbArt(item)
    Box(
        modifier
            .fillMaxWidth()
            .height(136.dp)
            .clip(RoundedCornerShape(28.dp))
            .drawBehind { drawRect(ground) }
            .combinedClickable(
                onClick = onOpen, onLongClickLabel = "More options",
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onMore() },
            )
            .semantics { contentDescription = item.title },
    ) {
        AsyncImage(
            item.background ?: art?.backdrop ?: item.poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.78f)
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.75f to Color.Black), blendMode = BlendMode.DstIn)
                },
        )
        Column(Modifier.fillMaxHeight().fillMaxWidth(0.62f).padding(start = 20.dp, top = 16.dp, bottom = 16.dp)) {
            Box(Modifier.weight(1f)) {
                TitleLogo(
                    item, item.logo ?: art?.logo, maxHeight = 54.dp, textStyle = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Start, alignment = Alignment.TopStart, modifier = Modifier.widthIn(max = 150.dp),
                )
            }
            Text(under, style = MaterialTheme.typography.labelLarge.withHalo(), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry != null) ProgressLine(entry.progress, Modifier.padding(top = 9.dp).width(150.dp))
        }
        if (onPlay != null) Box(
            Modifier.align(Alignment.BottomEnd).padding(14.dp).size(46.dp).clip(CircleShape).background(Color.White)
                .clickable(enabled = !busy, role = Role.Button, onClick = onPlay),
            contentAlignment = Alignment.Center,
        ) {
            if (busy) LoadingIndicator(Modifier.size(32.dp), color = Color.Black)
            else Icon(Icons.Rounded.PlayArrow, "Continue ${item.title}", Modifier.size(28.dp), tint = Color.Black)
        }
    }
}

/** What you can do with a title in the Library. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SavedSheet(
    item: MediaItem, episode: String?, saved: Boolean, watching: Boolean, onOpen: () -> Unit, onToggleSaved: () -> Unit, onStopWatching: () -> Unit, onDismiss: () -> Unit,
) {
    GlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 24.dp))
            if (!episode.isNullOrBlank()) Text(episode, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 24.dp))
            Spacer(Modifier.height(8.dp))
            @Composable
            fun Action(icon: ImageVector, label: String, onClick: () -> Unit) = Row(
                Modifier.fillMaxWidth().clickable { onDismiss(); onClick() }.padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) { Icon(icon, null); Text(label, style = MaterialTheme.typography.bodyLarge) }
            Action(Icons.Rounded.Info, "Open its page", onOpen)
            Action(if (saved) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd, if (saved) "Remove from watchlist" else "Add to watchlist", onToggleSaved)
            if (watching) Action(Icons.Rounded.Close, "Remove from Continue watching", onStopWatching)
        }
    }
}

/** Order and filters, in one menu. The button is lit while something other than the usual is picked. */
@Composable
private fun ViewMenu(view: SavedView) {
    var open by remember { mutableStateOf(false) }
    Box {
        RoundButton(Icons.AutoMirrored.Rounded.Sort, "Sort and filter", { open = true }, on = view.changed, size = 48.dp)
        val glass = LocalLiquidGlass.current; val shape = if (glass) RoundedCornerShape(26.dp) else MenuDefaults.shape
        DropdownMenu(
            open, { open = false }, if (glass && open) Modifier.windowGlass(shape, inside = true) else Modifier, shape = shape,
            containerColor = if (glass) Color.Transparent else MenuDefaults.containerColor, shadowElevation = if (glass) 0.dp else MenuDefaults.ShadowElevation,
        ) {
            @Composable
            fun Option(label: String, on: Boolean, onClick: () -> Unit) = DropdownMenuItem(
                { Text(label) }, { onClick(); open = false }, trailingIcon = { if (on) Icon(Icons.Rounded.Check, "Chosen") },
            )
            WatchlistSort.entries.forEach { Option(it.label, view.sort == it) { view.sort = it } }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            listOf(null to "Everything", MediaKind.ANIME to "Anime", MediaKind.SERIES to "Shows", MediaKind.MOVIE to "Films")
                .forEach { (kind, label) -> Option(label, view.kind == kind) { view.kind = kind } }
            HorizontalDivider(Modifier.padding(vertical = 4.dp))
            Option("Not started", view.unwatched) { view.unwatched = !view.unwatched }
        }
    }
}

@Composable
private fun Header(text: String, count: Int? = null) {
    Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(text, style = MaterialTheme.typography.titleLarge)
        if (count != null) Text("$count", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}



@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CalendarTab(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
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
private fun DownloadsTab(contentPadding: PaddingValues, onPlay: () -> Unit) {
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

/** How the watchlist is ordered. */
enum class WatchlistSort(val label: String) {
    ADDED("Recently added"), TITLE("Title A–Z"), YEAR("Newest release");

    fun apply(items: List<MediaItem>): List<MediaItem> = when (this) {
        ADDED -> items
        TITLE -> items.sortedBy { it.title.lowercase() }
        YEAR -> items.sortedByDescending { it.year?.take(4)?.toIntOrNull() ?: 0 }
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
