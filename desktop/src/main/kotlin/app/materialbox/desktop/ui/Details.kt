package app.materialbox.desktop.ui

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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.FilterChip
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
import app.materialbox.desktop.LibraryStore
import app.materialbox.desktop.PlaybackController
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
    val watchlist by c.library.watchlist.collectAsState(emptyList())
    // Rotten Tomatoes, Metacritic, Letterboxd… from MDBList, when a key is set.
    val ratings by androidx.compose.runtime.produceState(emptyList<app.materialbox.data.model.ScoreRating>(), item.id) {
        value = runCatching { c.mdblist.ratings(item) }.getOrDefault(emptyList())
    }

    LaunchedEffect(item.id) {
        runCatching { c.content.details(item) }
            .onSuccess { d ->
                details = d
                val resume = history.firstOrNull { it.item.id == item.id }
                val eps = d.seasons.flatMap { it.episodes }
                season = eps.firstOrNull { it.videoId == resume?.videoId }?.season ?: d.seasons.firstOrNull { it.number > 0 }?.number ?: d.seasons.firstOrNull()?.number
                NextEpisodeRequest.value?.let { id -> eps.firstOrNull { it.videoId == id }?.let { ep -> season = ep.season; picking = ep }; NextEpisodeRequest.value = null }
            }
            .onFailure { error = it.message ?: "Couldn't load details" }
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
                        if (logo != null) AsyncImage(logo, item.title, Modifier.heightIn(max = 120.dp).widthIn(max = 460.dp), filterQuality = androidx.compose.ui.graphics.FilterQuality.High, contentScale = ContentScale.Fit, alignment = Alignment.CenterStart)
                        else Text(item.title, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
                        val facts = listOfNotNull(d?.year ?: item.year, d?.runtime, (d?.rating ?: item.rating)?.let { "★ $it" }) + (d?.genres ?: item.genres).take(4)
                        if (facts.isNotEmpty()) Text(facts.joinToString("  ·  "), color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (ratings.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ratings.forEach { r ->
                                androidx.compose.material3.Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                                    Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(8.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(r.accent)))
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
                                if (c.library.toggleWatchlist(it)) runCatching { c.simkl.addToPlanToWatch(it) }
                            } }) {
                                Icon(if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder, null); Spacer(Modifier.width(6.dp))
                                Text(if (saved) "On watchlist" else "Watchlist")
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
                            FilterChip(selected = season == s.number, onClick = { season = s.number }, label = { Text(s.label) })
                        }
                    }
                }
                val eps = d.seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
                item {
                    FlowRow(Modifier.padding(horizontal = 40.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                        eps.forEach { ep ->
                            val done = LibraryStore.watchedKey(item.id, ep.videoId) in watched
                            val progress = history.firstOrNull { it.item.id == item.id && it.videoId == ep.videoId }?.progress
                            EpisodeCard(ep, d, done, progress) { picking = ep }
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
            if (byHand) { val f = app.materialbox.data.StreamFacts.of(option); c.settings.setStreamHabit(app.materialbox.data.StreamHabit(option.addonName, f.quality, f.source)) }
            // Settings → Playback → Ask before resuming.
            val resume = c.library.resumePosition(d.item.id, ep.videoId)
            if (resume > 30_000 && c.settings.askResume.first()) resumeAsk = Triple(ep, option, resume)
            else c.player.play(d, ep, option)
        }
    }
    resumeAsk?.let { (e, o, at) ->
        AlertDialog(
            onDismissRequest = { resumeAsk = null },
            title = { Text("Resume ${PlaybackController.label(d!!, e).takeIf { d.movie == null } ?: d.item.title}?") },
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
private fun playTarget(d: Details, resume: app.materialbox.data.WatchEntry?, watched: Set<String>): Pair<EpisodeItem?, String> {
    d.movie?.let { return it to if (resume != null && resume.progress > 0f) "Resume" else "Play" }
    val all = d.seasons.sortedBy { if (it.number == 0) Int.MAX_VALUE else it.number }.flatMap { it.episodes }
    all.firstOrNull { it.videoId == resume?.videoId }?.let { return it to "Resume ${PlaybackController.label(d, it)}" }
    val next = all.firstOrNull { LibraryStore.watchedKey(d.item.id, it.videoId) !in watched } ?: all.firstOrNull()
    return next to (next?.let { "Play ${PlaybackController.label(d, it)}" } ?: "Play")
}

@Composable
private fun EpisodeCard(ep: EpisodeItem, d: Details, done: Boolean, progress: Float?, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(Modifier.width(280.dp).hoverGrow(interaction).clickable(interaction, indication = null, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
            AsyncImage(ep.thumbnail ?: d.background, null, filterQuality = androidx.compose.ui.graphics.FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (done) Icon(Icons.Rounded.CheckCircle, "Watched", Modifier.align(Alignment.TopEnd).padding(8.dp), tint = Color.White)
            if (progress != null && progress > 0f && !done) LinearProgressIndicator(
                progress = { progress }, drawStopIndicator = {}, gapSize = 0.dp,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp).height(4.dp).clip(CircleShape),
                trackColor = Color.White.copy(alpha = 0.3f),
            )
        }
        Spacer(Modifier.height(8.dp))
        Text("${ep.number}. ${ep.title}", fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        ep.overview?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StreamPicker(d: Details, ep: EpisodeItem, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit) {
    val c = LocalContainer.current
    val prefs by c.settings.streamPrefs.collectAsState(null)
    var result by remember(ep.videoId) { mutableStateOf<StreamRepository.Result?>(null) }
    var showAll by remember(ep.videoId) { mutableStateOf(false) }
    // One-tap play: when on, start the best match straight away; the list only shows if nothing fits.
    var oneTapTried by remember(ep.videoId) { mutableStateOf(false) }
    LaunchedEffect(ep.videoId) { result = c.streams.streams(c.addons.addons.first(), d, ep) }
    LaunchedEffect(result, prefs) {
        val r = result ?: return@LaunchedEffect
        val p = prefs ?: return@LaunchedEffect
        if (oneTapTried) return@LaunchedEffect
        oneTapTried = true
        if (p.oneTap) StreamRanking.pick(r.options, p, c.settings.streamHabit.first())?.let { onPick(it, false) }
    }
    if (prefs?.oneTap == true && !oneTapTried) return
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.widthIn(max = 760.dp),
        title = { Text(if (d.movie != null) d.item.title else "${d.item.title} · ${PlaybackController.label(d, ep)}") },
        text = {
            val r = result
            when {
                r == null -> Box(Modifier.fillMaxWidth().height(160.dp), Alignment.Center) { CircularProgressIndicator() }
                r.options.isEmpty() -> Text(
                    "No playable streams found." + if (r.failedAddons.isNotEmpty()) " Couldn't reach: ${r.failedAddons.joinToString()}." else "",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> LazyColumn(Modifier.heightIn(max = 520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Settings → Playback → Streams: filters and sort order.
                    val p = prefs ?: app.materialbox.data.StreamPrefs()
                    val shown = if (showAll) r.options else StreamRanking.apply(r.options, p)
                    val hidden = if (showAll) 0 else StreamRanking.hiddenCount(r.options, p)
                    val many = r.options.map { it.addonName }.distinct().size > 1
                    if (shown.isEmpty()) item { Text("Your stream filters hide all ${r.options.size} streams.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(shown) { o ->
                        val info = StreamInfo.of(o)
                        Surface(onClick = { onPick(o, true) }, shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                            Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                info.quality?.let {
                                    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                                        Text(it, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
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
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = {
            val r = result
            val p = prefs
            val hidden = if (r == null || p == null || showAll) 0 else StreamRanking.hiddenCount(r.options, p)
            if (hidden > 0) TextButton(onClick = { showAll = true }) { Text("Show all ($hidden hidden)") }
        },
    )
}
