package app.materialbox.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
import app.materialbox.data.model.RelatedTitle
import app.materialbox.data.resolveRelated
import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.veil
import kotlinx.coroutines.delay
import androidx.compose.foundation.shape.GenericShape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.material.icons.rounded.Refresh
import app.materialbox.data.PAGE_AGE
import app.materialbox.common.attempt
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
import androidx.compose.material3.Icon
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

/** Cast, the film's series, similar titles and facts. */
@Composable
internal fun MoreAbout(d: Details, extra: ExtraInfo, onRelated: (RelatedTitle) -> Unit) {
    @Composable
    fun related(title: String, list: List<RelatedTitle>) {
        if (list.isEmpty()) return
        Spacer(Modifier.height(24.dp))
        ScrollRow(title, list, key = { it.tmdbId }) { t -> PosterCard(t.preview(), onRest = {}) { onRelated(t) } }
    }
    val cast = extra.cast.distinctBy { it.name + it.role }.take(24)
    if (cast.isNotEmpty()) {
        Spacer(Modifier.height(24.dp))
        ScrollRow("Cast", cast, key = { it.name + it.role }) { CastCard(it) }
    }
    related(extra.collectionName ?: "Collection", extra.collection)
    related("More like this", extra.similar)
    val facts = listOfNotNull(
        extra.directors.takeIf { it.isNotEmpty() }?.let { "Directed by" to it.joinToString() },
        extra.creators.takeIf { it.isNotEmpty() }?.let { "Created by" to it.joinToString() },
        extra.writers.takeIf { it.isNotEmpty() }?.let { "Written by" to it.take(4).joinToString() },
    ) + extra.facts + listOfNotNull(extra.companies.takeIf { it.isNotEmpty() }?.let { "Production" to it.take(3).joinToString { c -> c.name } })
    if (facts.isNotEmpty()) Column(Modifier.padding(horizontal = PageMargin, vertical = 24.dp).widthIn(max = 760.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionTitle(if (d.movie != null) "Movie details" else "Show details", Modifier.padding(bottom = 4.dp))
        facts.forEach { (label, value) ->
            Row {
                Text(label, Modifier.width(180.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(value, Modifier.weight(1f))
            }
        }
    }
}

/** The nine-sided cookie people have on the phone and TV, which Compose for desktop doesn't include. */
private val PersonShape = GenericShape { size, _ ->
    for (i in 0 until 180) {
        val a = i / 180f * 2f * PI.toFloat()
        val r = size.minDimension / 2f * (0.94f + 0.06f * cos(9f * a))
        val x = size.width / 2f + r * sin(a); val y = size.height / 2f - r * cos(a)
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

@Composable
private fun CastCard(person: Person) = Column(Modifier.width(112.dp), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(92.dp).clip(PersonShape).background(veil()), Alignment.Center) {
        if (person.photo != null) AsyncImage(person.photo, null, Modifier.fillMaxSize(), filterQuality = FilterQuality.High, contentScale = ContentScale.Crop)
        else Text(person.name.split(" ").mapNotNull { it.firstOrNull() }.take(2).joinToString(""), style = MaterialTheme.typography.titleMedium)
    }
    Spacer(Modifier.height(8.dp))
    Text(person.name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    person.role?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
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
    var menu by remember { mutableStateOf(false) }
    // Right-click opens the same menu as the ⋮ button.
    Column(Modifier.width(248.dp).onClick(matcher = PointerMatcher.mouse(PointerButton.Secondary)) { menu = true }) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).card(scale = 1.05f, onClick = onClick).background(veil())) {
            AsyncImage(ep.thumbnail ?: d.background, null, filterQuality = FilterQuality.High, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            if (done) Icon(Icons.Rounded.CheckCircle, "Watched", Modifier.align(Alignment.TopEnd).padding(8.dp).size(24.dp).background(Color.Black.copy(alpha = 0.5f), CircleShape), tint = Color.White)
            if (progress != null && progress > 0f && !done) ProgressLine(progress, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(10.dp))
        }
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${ep.number}. ${ep.title}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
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

/** The streams for an episode, in a panel over the right of the page, as on TV. A click beside it or Esc closes it. */
@Composable
private fun StreamPicker(nav: Nav, d: Details, ep: EpisodeItem, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit) {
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
    if (prefs?.oneTap == true && !oneTapTried) {
        // Asking the addons can take a while.
        Box(Modifier.fillMaxSize().padding(24.dp), Alignment.BottomCenter) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.inverseSurface) {
                Row(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = MaterialTheme.colorScheme.inverseOnSurface, strokeWidth = 2.dp)
                    Text("Finding a stream…")
                }
            }
        }
        return
    }
    DisposableEffect(Unit) { nav.over = onDismiss; onDispose { if (nav.over === onDismiss) nav.over = null } }
    val p = prefs ?: return
    val r = result
    StreamPanel(
        title = if (d.movie != null) d.item.title else "${Episodes.label(d, ep)} · ${ep.title}",
        options = r?.let { if (showAll) it.options else StreamRanking.apply(it.options, p) },
        hidden = if (r == null || showAll) 0 else StreamRanking.hiddenCount(r.options, p),
        failed = r?.failedAddons.orEmpty(), offline = offline, note = note,
        onShowAll = { showAll = true }, onDismiss = onDismiss, onPick = onPick,
    ) { o ->
        c.scope.launch {
            note = attempt { c.downloads.enqueue(d, ep, o) }.fold({ "Downloading. Follow it in Library → Downloads." }, { it.message ?: "Couldn't start the download" })
        }
    }
}

/** [options] is null while the addons are still being asked; [hidden] says how many the filters in Settings leave out. */
@Composable
internal fun StreamPanel(
    title: String, options: List<StreamOption>?, hidden: Int, failed: List<String>, offline: StreamOption?, note: String?,
    onShowAll: () -> Unit, onDismiss: () -> Unit, onPick: (StreamOption, byHand: Boolean) -> Unit, onDownload: (StreamOption) -> Unit,
) {
    val light = LocalPageLight.current
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    val plain = MaterialTheme.colorScheme.background
    val shown = remember { MutableTransitionState(false).apply { targetState = true } }
    AnimatedVisibility(shown, enter = fadeIn(), exit = fadeOut()) { Box(
        Modifier.fillMaxSize().drawBehind {
            val bg = light?.now?.page ?: plain
            val edge = size.width - PanelWidth.toPx()
            drawRect(Brush.horizontalGradient(0f to bg.copy(alpha = 0.2f), 0.6f to bg.copy(alpha = 0.85f), 1f to bg, startX = edge - 420.dp.toPx(), endX = edge))
        }.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Close", onClick = onDismiss),
    ) {
        // Clicks in the panel itself stay in it.
        Column(Modifier.align(Alignment.CenterEnd).width(PanelWidth).fillMaxHeight().pointerInput(Unit) { detectTapGestures {} }.padding(top = TopBarHeight, end = PageMargin)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                RoundButton(Icons.Rounded.Close, "Close", size = 36.dp, onClick = onDismiss)
            }
            note?.let { Text(it, Modifier.padding(top = 8.dp), color = quiet) }
            LazyColumn(contentPadding = PaddingValues(top = 16.dp, bottom = 40.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Playable at once, before the addons answer (or without a connection).
                if (offline != null) item { StreamLine({ onPick(offline, false) }, "Saved", "Play the downloaded copy", listOfNotNull(offline.detail)) }
                when {
                    options == null -> item { Row(Modifier.padding(vertical = 12.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp); Text("Finding streams…", color = quiet) } }
                    options.isEmpty() && hidden > 0 -> item { Text("Your stream filters hide all $hidden streams.", color = quiet) }
                    options.isEmpty() -> item { Text("No playable streams found." + if (failed.isNotEmpty()) " Couldn't reach: ${failed.joinToString()}." else "", color = quiet) }
                }
                val many = options.orEmpty().map { it.addonName }.distinct().size > 1
                items(options.orEmpty()) { o ->
                    val info = remember(o) { StreamInfo.of(o) }
                    val flags = listOfNotNull(
                        info.audioFlags.takeIf { it.isNotEmpty() }?.let { "Audio ${it.joinToString(" ")}" },
                        info.subtitleFlags.takeIf { it.isNotEmpty() }?.let { "Subs ${it.joinToString(" ")}" },
                        info.bitrate, o.addonName.takeIf { many },
                    )
                    StreamLine({ onPick(o, true) }, info.quality ?: "—", info.title ?: o.label, listOf(info.tags.joinToString(" · "), flags.joinToString("   ")).filter { it.isNotBlank() }) {
                        if (Downloads.canDownload(o)) RoundButton(Icons.Rounded.Download, "Download", fill = Color.Transparent) { onDownload(o) }
                    }
                }
                if (hidden > 0) item { PageButton("Show all ($hidden hidden)", onClick = onShowAll) }
            }
        }
    } }
}

private val PanelWidth = 560.dp

@Composable
private fun StreamLine(onClick: () -> Unit, quality: String, title: String, lines: List<String>, action: @Composable () -> Unit = {}) {
    val interaction = remember { MutableInteractionSource() }
    val on = interaction.isOn()
    Row(
        Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(veil(if (on) 0.2f else 0.1f))
            .clickable(interaction, null, role = Role.Button, onClick = onClick).heightIn(min = 64.dp).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(quality, Modifier.background(veil(0.12f), CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            lines.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
        action()
    }
}
