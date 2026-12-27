package app.materialbox.desktop.ui

import androidx.compose.material.icons.rounded.Refresh
import app.materialbox.data.PAGE_AGE
import app.materialbox.data.attempt
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.PointerMatcher
import androidx.compose.foundation.onClick
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.IconButton
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.DropdownMenu
import app.materialbox.data.episodeMarks
import app.materialbox.data.EpisodeMark
import app.materialbox.data.Downloads
import app.materialbox.data.DownloadStatus
import app.materialbox.player.Episodes
import app.materialbox.data.LibraryRepository
import app.materialbox.data.StreamRanking
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.StreamInfo
import app.materialbox.data.StreamRepository
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.FilterQuality
import app.materialbox.data.StreamPrefs
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.ScoreRating

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(item: MediaItem, nav: Nav) {
    val c = LocalContainer.current
    val scope = rememberCoroutineScope()
    var details by remember(item.id) { mutableStateOf<Details?>(null) }
    var error by remember(item.id) { mutableStateOf<String?>(null) }
    var season by remember(item.id) { mutableStateOf<Int?>(null) }
    var picking by remember(item.id) { mutableStateOf<EpisodeItem?>(null) }
    val watched by c.library.watched.collectAsState(emptySet())
    val history by c.library.history.collectAsState(emptyList())
    val records by c.downloads.records.collectAsState()
    val downloads by c.downloads.statuses.collectAsState()
    val watchlist by c.library.watchlist.collectAsState(emptyList())
    // Rotten Tomatoes, Metacritic, Letterboxd… from MDBList, when a key is set.
    val ratings by produceState(emptyList<ScoreRating>(), item.id) {
        value = attempt { c.mdblist.ratings(item) }.getOrDefault(emptyList())
    }

    var refreshing by remember(item.id) { mutableStateOf(false) }
    fun show(d: Details) {
        details = d; error = null
        val eps = d.seasons.flatMap { it.episodes }
        if (season == null) {
            val resume = history.firstOrNull { it.item.id == item.id }
            season = eps.firstOrNull { it.videoId == resume?.videoId }?.season ?: d.seasons.firstOrNull { it.number > 0 }?.number ?: d.seasons.firstOrNull()?.number
        }
        NextEpisodeRequest.value?.let { id -> eps.firstOrNull { it.videoId == id }?.let { ep -> season = ep.season; picking = ep; NextEpisodeRequest.value = null } }
    }
    suspend fun update(maxAge: Long) = c.details(item, maxAge).onSuccess(::show).onFailure { if (details == null) error = it.message ?: "Couldn't load details" }
    // What's saved at once, then a check for new episodes.
    LaunchedEffect(item.id) {
        c.details(item).onSuccess(::show)
        update(PAGE_AGE)
        NextEpisodeRequest.value = null
    }

    val d = details
    val bg = d?.background ?: item.background
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 140.dp)) {
            item {
                Box(Modifier.fillMaxWidth().heightIn(min = 420.dp)) {
                    val art = rememberTmdbArt(item)
                    Backdrop(art?.backdrop ?: bg, 520.dp)
                    Column(Modifier.padding(start = 40.dp, top = 150.dp, end = 40.dp).widthIn(max = 720.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        val logo = d?.logo ?: item.logo ?: art?.logo
                        if (logo != null) AsyncImage(logo, item.title, Modifier.heightIn(max = 120.dp).widthIn(max = 460.dp), filterQuality = FilterQuality.High, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
                        else Text(item.title, style = MaterialTheme.typography.displaySmall)
                        val facts = listOfNotNull(d?.year ?: item.year, d?.runtime, (d?.rating ?: item.rating)?.let { "★ $it" }) + (d?.genres ?: item.genres).take(4)
                        if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (ratings.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ratings.forEach { r ->
                                Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(Color(r.accent)))
                                        Text(r.source, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(r.value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                        (d?.description ?: item.description)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, maxLines = 5, overflow = TextOverflow.Ellipsis) }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (d != null) {
                                val target = playTarget(d, history.firstOrNull { it.item.id == item.id }, watched)
                                Button(onClick = { picking = target.first }, enabled = target.first != null) {
                                    Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text(target.second)
                                }
                            } else if (error == null) CircularProgressIndicator(Modifier.size(28.dp))
                            val saved = watchlist.any { it.id == item.id }
                            FilledTonalButton(onClick = { scope.launch {
                                val it = d?.item ?: item
                                if (c.library.toggleWatchlist(it)) attempt { c.simkl.addToPlanToWatch(it) }
                            } }) {
                                Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null); Spacer(Modifier.width(6.dp))
                                Text(if (saved) "On watchlist" else "Watchlist")
                            }
                            if (d == null || d.movie == null) FilledTonalButton(
                                onClick = { refreshing = true; scope.launch { try { update(0) } finally { refreshing = false } } },
                                enabled = !refreshing,
                            ) {
                                Icon(Icons.Rounded.Refresh, null); Spacer(Modifier.width(6.dp)); Text(if (refreshing) "Refreshing…" else "Refresh")
                            }
                        }
                        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
            if (d != null && d.movie == null && d.seasons.isNotEmpty()) {
                item {
                    Row(Modifier.padding(horizontal = 40.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (d.seasons.size > 1) d.seasons.forEach { s ->
                            Pill(season == s.number, s.label) { season = s.number }
                        }
                    }
                }
                val eps = d.seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
                item {
                    FlowRow(Modifier.padding(horizontal = 40.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        eps.forEach { ep ->
                            val done = LibraryRepository.watchedKey(item.id, ep.videoId) in watched
                            val progress = history.firstOrNull { it.item.id == item.id && it.videoId == ep.videoId }?.progress
                            val download = records.firstOrNull { it.item.id == item.id && it.videoId == ep.videoId }?.let { downloads[it.id] }
                            val seen = eps.filter { LibraryRepository.watchedKey(item.id, it.videoId) in watched }.mapTo(HashSet()) { it.videoId }
                            EpisodeCard(ep, d, done, progress, download, episodeMarks(ep, eps, seen), onMark = { mark ->
                                c.scope.launch { c.progress.setWatched(d.item, mark.episodes, mark.watched) }
                            }) { picking = ep }
                        }
                    }
                }
            }
        }
        FilledTonalIconButton(onClick = { nav.back() }, Modifier.padding(start = 20.dp, top = TopBarHeight + 4.dp)) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    }

    val ep = picking
    var resumeAsk by remember(item.id) { mutableStateOf<Triple<EpisodeItem, StreamOption, Long>?>(null) }

    if (d != null && ep != null) StreamPicker(d, ep, onDismiss = { picking = null }) { option, byHand ->
        picking = null
        scope.launch {
            if (byHand) c.settings.rememberStreamChoice(option)
            // Settings → Playback → Ask before resuming.
            val resume = c.library.resumePosition(d.item.id, ep.videoId)
            if (resume > 30_000 && c.settings.askResume.first()) resumeAsk = Triple(ep, option, resume)
            else c.player.play(d, ep, option)
        }
    }
    resumeAsk?.let { (e, o, at) ->
        AlertDialog(
            onDismissRequest = { resumeAsk = null },
            title = { Text("Resume ${Episodes.label(d!!, e).takeIf { d.movie == null } ?: d.item.title}?") },
            text = { Text("You stopped at ${clock(at)}.") },
            confirmButton = { Button(onClick = { resumeAsk = null; c.player.play(d!!, e, o, startMs = at) }) { Text("Resume from ${clock(at)}") } },
            dismissButton = { TextButton(onClick = { resumeAsk = null; c.player.play(d!!, e, o, startMs = 0) }) { Text("Start over") } },
        )
    }
}

private fun clock(ms: Long): String {
    val s = ms / 1000
    return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
}

/** What the Play button plays: the episode in progress, else the first unwatched one. */
private fun playTarget(d: Details, resume: WatchEntry?, watched: Set<String>): Pair<EpisodeItem?, String> {
    d.movie?.let { return it to if (resume != null && resume.progress > 0f) "Resume" else "Play" }
    val all = d.seasons.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }.flatMap { it.episodes }
    all.firstOrNull { it.videoId == resume?.videoId }?.let { return it to "Resume ${Episodes.label(d, it)}" }
    val next = all.firstOrNull { LibraryRepository.watchedKey(d.item.id, it.videoId) !in watched } ?: all.firstOrNull()
    return next to (next?.let { "Play ${Episodes.label(d, it)}" } ?: "Play")
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun EpisodeCard(
    ep: EpisodeItem, d: Details, done: Boolean, progress: Float?, download: DownloadStatus?,
    marks: List<EpisodeMark>, onMark: (EpisodeMark) -> Unit, onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier.width(280.dp).hoverGrow(interaction)
            .clickable(interaction, indication = null, onClick = onClick)
            // Right-click opens the same menu as the ⋮ button.
            .onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary)) { menu = true },
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            AsyncImage(ep.thumbnail ?: d.background, null, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (done) Icon(Icons.Rounded.CheckCircle, "Watched", Modifier.align(Alignment.TopEnd).padding(8.dp), tint = Color.White)
            if (progress != null && progress > 0f && !done) LinearProgressIndicator(
                progress = { progress }, drawStopIndicator = {}, gapSize = 0.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).height(4.dp).clip(CircleShape),
                trackColor = Color.White.copy(alpha = 0.3f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${ep.number}. ${ep.title}", Modifier.weight(1f), fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (download != null) DownloadBadge(download)
            Box {
                IconButton(onClick = { menu = true }, Modifier.size(32.dp)) { Icon(Icons.Rounded.MoreVert, "Episode options", Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant) }
                DropdownMenu(menu, onDismissRequest = { menu = false }, shape = MaterialTheme.shapes.large) {
                    marks.forEach { mark ->
                        DropdownMenuItem(
                            text = { Text(if (mark.episodes.size > 1) "${mark.label} (${mark.episodes.size})" else mark.label) },
                            leadingIcon = { Icon(if (mark.watched) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null) },
                            onClick = { menu = false; onMark(mark) },
                        )
                    }
                }
            }
        }
        ep.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

/** A small tick for a downloaded episode, or a ring while it downloads. */
@Composable
private fun DownloadBadge(st: DownloadStatus) {
    val tint = MaterialTheme.colorScheme.onSurfaceVariant
    when {
        st.state == DownloadStatus.State.DONE -> Icon(Icons.Rounded.DownloadDone, "Downloaded", Modifier.size(18.dp), tint = tint)
        st.active -> CircularProgressIndicator(progress = { st.progress }, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamPicker(d: Details, ep: EpisodeItem, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit) {
    val c = LocalContainer.current
    val prefs by c.settings.streamPrefs.collectAsState(null)
    var result by remember(ep.videoId) { mutableStateOf<StreamRepository.Result?>(null) }
    var showAll by remember(ep.videoId) { mutableStateOf(false) }
    val offline = remember(ep.videoId) { c.downloads.offline(d.item.id, ep.videoId) }
    var note by remember(ep.videoId) { mutableStateOf<String?>(null) }
    // One-tap play: when on, start the best match straight away; the list only shows if nothing fits.
    var oneTapTried by remember(ep.videoId) { mutableStateOf(false) }
    LaunchedEffect(ep.videoId) { result = c.streams.streams(c.addons.addons.first(), d, ep) }
    LaunchedEffect(result, prefs) {
        val p = prefs ?: return@LaunchedEffect
        if (p.oneTap && offline != null && !oneTapTried) { oneTapTried = true; onPick(offline, false); return@LaunchedEffect }
        val r = result ?: return@LaunchedEffect
        if (oneTapTried) return@LaunchedEffect
        oneTapTried = true
        if (p.oneTap) StreamRanking.pick(r.options, p, c.settings.streamHabit.first())?.let { onPick(it, false) }
    }
    if (prefs?.oneTap == true && !oneTapTried) return
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 760.dp),
        title = { Text(if (d.movie != null) d.item.title else "${d.item.title} · ${Episodes.label(d, ep)}") },
        text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            note?.let { Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            // Playable at once, before the addons answer (or without a connection).
            if (offline != null) Surface(onClick = { onPick(offline, false) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.DownloadDone, null)
                    Column {
                        Text("Play the downloaded copy", fontWeight = FontWeight.Medium)
                        offline.detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
            val r = result
            when {
                r == null -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator() }
                r.options.isEmpty() -> Text(
                    "No playable streams found." + if (r.failedAddons.isNotEmpty()) " Couldn't reach: ${r.failedAddons.joinToString()}." else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Settings → Playback → Streams: filters and sort order.
                    val p = prefs ?: StreamPrefs()
                    val shown = if (showAll) r.options else StreamRanking.apply(r.options, p)
                    val hidden = if (showAll) 0 else StreamRanking.hiddenCount(r.options, p)
                    val many = r.options.map { it.addonName }.distinct().size > 1
                    if (shown.isEmpty()) item { Text("Your stream filters hide all ${r.options.size} streams.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(shown) { o ->
                        val info = StreamInfo.of(o)
                        Surface(onClick = { onPick(o, true) }, shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainer) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                info.quality?.let {
                                    Surface(shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHighest) {
                                        Text(it, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                }
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(info.title ?: o.label, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    if (info.tags.isNotEmpty()) Text(info.tags.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                    val flags = listOfNotNull(
                                        info.audioFlags.takeIf { it.isNotEmpty() }?.let { "Audio ${it.joinToString(" ")}" },
                                        info.subtitleFlags.takeIf { it.isNotEmpty() }?.let { "Subs ${it.joinToString(" ")}" },
                                        info.bitrate, o.addonName.takeIf { many },
                                    )
                                    if (flags.isNotEmpty()) Text(flags.joinToString("   "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
                                }
                                if (Downloads.canDownload(o)) IconButton(onClick = {
                                    c.scope.launch {
                                        note = attempt { c.downloads.enqueue(d, ep, o) }.fold({ "Downloading. Follow it in Library → Downloads." }, { it.message ?: "Couldn't start the download" })
                                    }
                                }) { Icon(Icons.Rounded.Download, "Download") }
                            }
                        }
                    }
                }
            }
        } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            val r = result
            val p = prefs
            val hidden = if (r == null || p == null || showAll) 0 else StreamRanking.hiddenCount(r.options, p)
            if (hidden > 0) TextButton(onClick = { showAll = true }) { Text("Show all ($hidden hidden)") }
        },
    )
}
