package app.materialbox.desktop.ui

import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.resolveRelated
import app.materialbox.ui.LocalPageLight
import kotlinx.coroutines.delay
import androidx.compose.material.icons.rounded.Refresh
import app.materialbox.data.PAGE_AGE
import app.materialbox.common.attempt
import androidx.compose.foundation.onClick
import app.materialbox.data.episodeMarks
import app.materialbox.player.Episodes
import app.materialbox.data.LibraryRepository
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.runtime.produceState
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.ScoreRating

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

    var resumeAsk by remember(item.id) { mutableStateOf<Triple<EpisodeItem, StreamOption, Long>?>(null) }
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
    val tmdb by produceState<ExtraInfo?>(null, item.id) { value = attempt { c.tmdb.info(item) }.getOrNull() }
    val extra = d?.let { tmdb?.orElse(it.extra) ?: it.extra } ?: tmdb
    var missing by remember(item.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(missing) { if (missing != null) { delay(4_000); missing = null } }

    val light = LocalPageLight.current
    LaunchedEffect(item.id, d) { light?.item = d?.let { it.item.copy(background = it.background ?: it.item.background, poster = item.poster ?: it.item.poster) } ?: item }
    val scroll = rememberScrollState()
    DisposableEffect(scroll) {
        val mine = { scroll.value / 420f * 0.9f }
        nav.scrolled = mine
        onDispose { if (nav.scrolled === mine) nav.scrolled = { 0f } }
    }
    ArtworkTheme(light?.takeIf { it.item?.id == item.id }?.seed) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = TopBarHeight + 60.dp, bottom = 120.dp)) {
                TitleHead(item, d, extra, ratings) {
                    if (d != null) {
                        val target = playTarget(d, history.firstOrNull { it.item.id == item.id }, watched)
                        PageButton(target.second, Icons.Rounded.PlayArrow, primary = true, enabled = target.first != null) { picking = target.first }
                    } else if (error == null) CircularProgressIndicator(Modifier.size(28.dp))
                    val saved = watchlist.any { it.id == item.id }
                    PageButton(if (saved) "On watchlist" else "Watchlist", if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) {
                        scope.launch {
                            val it = d?.item ?: item
                            if (c.library.toggleWatchlist(it)) attempt { c.simkl.addToPlanToWatch(it) }
                        }
                    }
                    if (d == null || d.movie == null) PageButton(if (refreshing) "Refreshing…" else "Refresh", Icons.Rounded.Refresh, enabled = !refreshing) {
                        refreshing = true; scope.launch { try { update(0) } finally { refreshing = false } }
                    }
                }
                error?.let { Text(it, Modifier.padding(horizontal = PageMargin, vertical = 12.dp), color = MaterialTheme.colorScheme.error) }
                if (d != null && d.movie == null && d.seasons.isNotEmpty()) {
                    val eps = d.seasons.firstOrNull { it.number == season }?.episodes.orEmpty()
                    val seen = eps.filter { LibraryRepository.watchedKey(item.id, it.videoId) in watched }.mapTo(HashSet()) { it.videoId }
                    Spacer(Modifier.height(28.dp))
                    // Opens on the episode you're at.
                    val row = remember(item.id, season) { LazyListState( eps.indexOfFirst { it.videoId == playTarget(d, history.firstOrNull { h -> h.item.id == item.id }, watched).first?.videoId }.coerceAtLeast(0)) }
                    ScrollRow("Episodes", eps, key = { it.videoId }, state = row, spacing = 18.dp, tools = if (d.seasons.size < 2) null else {
                        { LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(d.seasons, key = { it.number }) { s -> Pill(season == s.number, s.label) { season = s.number } } } }
                    }) { ep ->
                        val progress = history.firstOrNull { it.item.id == item.id && it.videoId == ep.videoId }?.progress
                        val download = records.firstOrNull { it.item.id == item.id && it.videoId == ep.videoId }?.let { downloads[it.id] }
                        EpisodeCard(ep, d, ep.videoId in seen, progress, download, episodeMarks(ep, eps, seen), onMark = { mark ->
                            c.scope.launch { c.progress.setWatched(d.item, mark.episodes, mark.watched) }
                        }) { picking = ep }
                    }
                }
                if (d != null && extra != null) MoreAbout(d, extra) { title ->
                    scope.launch {
                        val found = resolveRelated(c.tmdb, c.content, title)
                        if (found != null) nav.open(found) else missing = "Couldn't find ${title.title} in your addons"
                    }
                }
            }
            RoundButton(Icons.AutoMirrored.Rounded.ArrowBack, "Back", Modifier.padding(start = PageMargin, top = TopBarHeight)) { nav.back() }
            missing?.let {
                Surface(Modifier.align(Alignment.BottomCenter).padding(24.dp), shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                    Text(it, Modifier.padding(horizontal = 20.dp, vertical = 12.dp))
                }
            }
            val ep = picking
            if (d != null && ep != null) StreamPicker(nav, d, ep, onDismiss = { picking = null }) { option, byHand ->
                picking = null
                scope.launch {
                    if (byHand) c.settings.rememberStreamChoice(option)
                    // Settings → Playback → Ask before resuming.
                    val resume = c.library.resumePosition(d.item.id, ep.videoId)
                    if (resume > 30_000 && c.settings.askResume.first()) resumeAsk = Triple(ep, option, resume)
                    else c.player.play(d, ep, option)
                }
            }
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

/** Logo, facts, scores and what it's about, with [buttons] under them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TitleHead(item: MediaItem, d: Details?, extra: ExtraInfo?, ratings: List<ScoreRating>, buttons: @Composable RowScope.() -> Unit) {
    val quiet = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f)
    Column(Modifier.padding(horizontal = PageMargin).widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        TitleLogo(item, d?.logo ?: item.logo ?: rememberTmdbArt(item)?.logo, 130.dp)
        val facts = listOfNotNull(d?.year ?: item.year, d?.runtime, (d?.rating ?: item.rating)?.let { "★ $it" }, (d?.genres ?: item.genres).take(3).joinToString(" · ").ifBlank { null })
        if (facts.isNotEmpty()) Text(facts.joinToString("  •  "), style = MaterialTheme.typography.titleSmall)
        val scores = listOfNotNull(extra?.certification, extra?.tmdbScore?.let { "TMDB $it%" }) + ratings.map { "${it.source} ${it.value}" }
        if (scores.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            scores.forEach { Text(it, style = MaterialTheme.typography.labelLarge, color = quiet) }
        }
        (d?.description ?: item.description ?: extra?.overview)?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = quiet, maxLines = 4, overflow = TextOverflow.Ellipsis) }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically, content = buttons)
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

internal val PanelWidth = 560.dp
