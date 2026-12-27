package app.materialbox.ui.screens

import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.foundation.lazy.itemsIndexed
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.foundation.Image
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import app.materialbox.ui.rememberSoftArt
import app.materialbox.player.Episodes
import app.materialbox.data.live.LiveDevice
import app.materialbox.ui.playOn
import app.materialbox.ui.DevicePickerDialog
import app.materialbox.ui.rememberOtherDevices
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.automirrored.rounded.List
import app.materialbox.data.StreamPrefs
import androidx.compose.material.icons.rounded.CloudOff
import kotlinx.coroutines.flow.filter
import app.materialbox.data.episodeMarks
import app.materialbox.ui.components.EpisodeActionsSheet
import app.materialbox.ui.components.PosterCard
import app.materialbox.data.resolveRelated
import app.materialbox.data.model.RelatedTitle
import app.materialbox.data.model.ScoreRating
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Trailer
import app.materialbox.ui.ArtworkTheme
import app.materialbox.ui.rememberArtworkSeed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackHandoff
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.UiState
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.withHalo
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import android.content.ActivityNotFoundException
import android.widget.Toast

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun DetailsScreen(
    initial: MediaItem,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpen: (MediaItem) -> Unit = {},
) {
    val container = LocalAppContainer.current
    val vm = viewModel(key = initial.id) { DetailsViewModel(container, initial) }
    val state by vm.details.collectAsStateWithLifecycle()
    val sheet by vm.streams.collectAsStateWithLifecycle()
    val resume by vm.resume.collectAsStateWithLifecycle()
    val tmdb by vm.tmdb.collectAsStateWithLifecycle()
    val ratings by vm.ratings.collectAsStateWithLifecycle()
    val watched by vm.watched.collectAsStateWithLifecycle()
    var episodeActions by remember { mutableStateOf<EpisodeItem?>(null) }
    val onWatchlist by vm.onWatchlist.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val savedCopy by vm.savedCopy.collectAsStateWithLifecycle()
    val downloads by vm.downloads.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val streamPrefs by container.settings.streamPrefs.collectAsStateWithLifecycle(StreamPrefs())
    var resumeAsk by remember { mutableStateOf<Pair<EpisodeItem, Long>?>(null) }
    var manualPick by remember { mutableStateOf(false) }

    val ready = (state as? UiState.Ready)?.data

    // Opening an episode: ask about the saved spot first (if any), then play the best stream
    // (one-tap) or show the stream list.
    fun go(details: Details, episode: EpisodeItem, start: Long?, manual: Boolean) {
        vm.startOverride = start
        vm.openStreams(details, episode, auto = streamPrefs.oneTap && !manual)
    }
    val tvs = rememberOtherDevices(tvOnly = true)
    var playOnPick by remember { mutableStateOf<Pair<MediaItem, EpisodeItem>?>(null) }
    fun sendToTv(device: LiveDevice, item: MediaItem, episode: EpisodeItem) {
        scope.launch {
            val pos = container.library.resumePosition(item.id, episode.videoId)
            val ok = playOn(device, item, episode.videoId, pos, null, container.live)
            Toast.makeText(context, if (ok) "Playing on ${device.name}" else "Couldn't reach ${device.name}", Toast.LENGTH_SHORT).show()
        }
    }
    playOnPick?.let { (item, ep) ->
        DevicePickerDialog("Play on", tvs, onPick = { d -> playOnPick = null; sendToTv(d, item, ep) }, onDismiss = { playOnPick = null })
    }
    fun startEpisode(details: Details, episode: EpisodeItem, manual: Boolean = false) {
        scope.launch {
            val point = vm.resumePoint(details, episode)
            if (point != null) { manualPick = manual; resumeAsk = episode to point } else go(details, episode, null, manual)
        }
    }
    LaunchedEffect(vm) {
        vm.autoPlay.collect { (episode, option) ->
            val d = (vm.details.value as? UiState.Ready)?.data ?: return@collect
            PlaybackHandoff.current = vm.prepare(d, episode, option)
            onPlay()
        }
    }
    resumeAsk?.let { (episode, point) ->
        val d = ready
        if (d != null) {
            AlertDialog(
                onDismissRequest = { resumeAsk = null },
                title = { Text("Resume watching?") },
                text = { Text(Episodes.label(d, episode) + " · stopped at " + formatClock(point)) },
                confirmButton = {
                    TextButton(onClick = { resumeAsk = null; go(d, episode, null, manualPick) }) { Text("Resume from ${formatClock(point)}") }
                },
                dismissButton = {
                    TextButton(onClick = { resumeAsk = null; go(d, episode, 0L, manualPick) }) { Text("Start over") }
                },
            )
        }
    }
    val art = rememberTmdbArt(initial)
    val backdrop = ready?.background ?: initial.background ?: art?.backdrop ?: initial.poster
    // The page takes its colours from the artwork, like the Home hero.
    val seed = rememberArtworkSeed(backdrop)

    ArtworkTheme(seed) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val list = rememberLazyListState()
            val haze = rememberHazeState()
            Box(Modifier.fillMaxSize()) {
                Box(Modifier.fillMaxSize().hazeSource(haze)) {
                BlurredBackground(backdrop)
                when (val s = state) {
                    UiState.Loading -> {
                        Backdrop(initial, backdrop, logo = initial.logo ?: art?.logo, genres = initial.genres)
                        LoadingIndicator(Modifier.align(Alignment.Center).size(56.dp))
                    }
                    is UiState.Error -> ErrorBox(s, onRetry = vm::load)
                    is UiState.Ready -> PullToRefreshBox(refreshing, onRefresh = vm::refresh, modifier = Modifier.fillMaxSize()) { DetailsContent(
                        details = s.data,
                        list = list,
                        extra = tmdb?.orElse(s.data.extra) ?: s.data.extra,
                        backdrop = backdrop,
                        logo = s.data.logo ?: initial.logo ?: art?.logo,
                        resume = resume,
                        watched = watched,
                        downloaded = downloads.map { it.videoId }.toSet(),
                        onWatchlist = onWatchlist,
                        onToggleWatchlist = { vm.toggleWatchlist(s.data.item) },
                        onToggleWatched = { episodeActions = it },
                        onEpisode = { startEpisode(s.data, it) },
                        onChooseStream = if (streamPrefs.oneTap) { ep -> startEpisode(s.data, ep, manual = true) } else null,
                        onPlayOnTv = if (tvs.isNotEmpty()) { ep -> if (tvs.size == 1) sendToTv(tvs.first(), s.data.item, ep) else playOnPick = s.data.item to ep } else null,
                        ratings = ratings,
                        onRelated = { title ->
                            scope.launch {
                                val item = container.resolveRelated(title)
                                if (item != null) onOpen(item)
                                else Toast.makeText(context, "Couldn't find ${title.title} in your addons", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) }
                }
                }
                DetailsHeader(
                    title = ready?.item?.title ?: initial.title,
                    list = list,
                    haze = haze,
                    play = ready?.let { playTarget(it, resume, watched) },
                    onBack = onBack,
                    onPlay = { ep -> ready?.let { startEpisode(it, ep) } },
                )
                if (savedCopy && ready != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 72.dp),
                    ) {
                        Row(
                            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.CloudOff, null, Modifier.size(16.dp))
                            Text("Offline · showing saved details", style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }

            val actionsFor = episodeActions
            if (actionsFor != null && ready != null) {
                val season = ready.seasons.firstOrNull { it.number == actionsFor.season }?.episodes.orEmpty().sortedBy { it.number }
                EpisodeActionsSheet(
                    title = Episodes.label(ready, actionsFor) + " · " + actionsFor.title,
                    marks = episodeMarks(actionsFor, season, watched),
                    onMark = { vm.markEpisodes(ready, it) },
                    onDismiss = { episodeActions = null },
                )
            }

            val current = sheet
            if (current != null && ready != null) {
                StreamPickerSheet(
                    sheet = current,
                    onRetry = { vm.openStreams(ready, current.episode) },
                    onShowAll = vm::showAllStreams,
                    title = Episodes.label(ready, current.episode) +
                        if (ready.movie == null) " · ${current.episode.title}" else "",
                    onDismiss = vm::closeStreams,
                    onOpenSettings = { vm.closeStreams(); onOpenSettings() },
                    onDownload = { option ->
                        vm.download(ready, current.episode, option) {
                            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                        }
                    },
                    onChoose = { option ->
                        vm.rememberChoice(option)
                        scope.launch {
                            PlaybackHandoff.current = vm.prepare(ready, current.episode, option)
                            vm.closeStreams()
                            onPlay()
                        }
                    },
                )
            }
        }
    }
}

/** Large artwork with the title logo and genres, fading into the page. */
@Composable
private fun Backdrop(item: MediaItem, backdrop: String?, logo: String?, genres: List<String>) {
    Box(Modifier.fillMaxWidth().height(460.dp)) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                // Fade the artwork's own alpha towards the bottom so it melts into the blurred
                // page background, with no visible edge.
                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            0f to Color.Black,
                            0.55f to Color.Black,
                            1f to Color.Transparent,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                },
        )
        // Darken the top for the status bar and back button.
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.4f),
                    0.25f to Color.Transparent,
                )
            )
        )
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TitleLogo(
                item = item,
                logo = logo,
                maxHeight = 110.dp,
                textStyle = MaterialTheme.typography.displaySmall,
                modifier = Modifier.fillMaxWidth(0.75f),
            )
            if (genres.isNotEmpty()) {
                Text(
                    genres.take(3).joinToString("  •  "),
                    style = MaterialTheme.typography.titleSmall.withHalo(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

@Composable
internal fun DetailsContent(
    details: Details,
    list: LazyListState,
    extra: ExtraInfo,
    backdrop: String?,
    logo: String?,
    resume: WatchEntry?,
    watched: Set<String>,
    downloaded: Set<String>,
    onWatchlist: Boolean,
    onToggleWatchlist: () -> Unit,
    ratings: List<ScoreRating>,
    onRelated: (RelatedTitle) -> Unit,
    onToggleWatched: (EpisodeItem) -> Unit,
    onEpisode: (EpisodeItem) -> Unit,
    /** With one-tap play on: open the stream list instead of playing straight away. */
    onChooseStream: ((EpisodeItem) -> Unit)? = null,
    /** Shown when a TV is online: plays this episode there instead. */
    onPlayOnTv: ((EpisodeItem) -> Unit)? = null,
) {
    val context = LocalContext.current
    var seasonIndex by rememberSaveable(details.item.id) {
        mutableIntStateOf(
            // Open on the season of the last-watched episode, else the first real season.
            details.seasons.indexOfFirst { s -> s.episodes.any { it.videoId == resume?.videoId } }
                .takeIf { it >= 0 }
                ?: details.seasons.indexOfFirst { it.number > 0 }.coerceAtLeast(0)
        )
    }
    val season = details.seasons.getOrNull(seasonIndex)
    fun openTrailer(t: Trailer) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(t.url)))
        } catch (_: ActivityNotFoundException) {
            // No browser or YouTube app; nothing sensible to do.
        }
    }

    LazyColumn(
        state = list,
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        item { Backdrop(details.item, backdrop, logo, details.genres) }

        item {
            DetailsActions(
                target = playTarget(details, resume, watched),
                onWatchlist = onWatchlist,
                onPlay = onEpisode,
                onToggleWatchlist = onToggleWatchlist,
                onChooseStream = onChooseStream,
                onPlayOnTv = onPlayOnTv,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        // Year, runtime, certification, seasons; then ratings.
        val seasons = details.seasons.count { it.number > 0 }.takeIf { details.movie == null && it > 1 }
        val facts = listOfNotNull(details.year, details.runtime, extra.certification, seasons?.let { "$it seasons" })
        if (facts.isNotEmpty()) item { FactPills(facts, Modifier.padding(top = 8.dp)) }
        val scores = buildList {
            // MDBList's IMDb score replaces the addon's when both exist.
            val imdb = ratings.firstOrNull { it.source == "IMDb" }
            if (imdb != null) add(imdb) else details.rating?.let { add(ScoreRating("IMDb", it, 0xFFF5C518)) }
            extra.tmdbScore?.let { add(ScoreRating("TMDB", "$it%", 0xFF01B4E4)) }
            addAll(ratings.filter { it.source != "IMDb" })
        }
        if (scores.isNotEmpty()) item {
            LazyRow(
                Modifier.padding(top = 12.dp, bottom = 4.dp),
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) { items(scores.size) { i -> scores[i].let { RatingTile(it.source, it.value, Color(it.accent)) } } }
        }

        extra.tagline?.let { tagline ->
            item {
                Text(
                    tagline,
                    style = MaterialTheme.typography.titleMedium,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
        }

        // Credits lines.
        val creditLines = listOfNotNull(
            extra.directors.takeIf { it.isNotEmpty() }?.let { (if (it.size > 1) "Directors" else "Director") to it },
            extra.creators.takeIf { it.isNotEmpty() }?.let { "Created by" to it },
            extra.writers.takeIf { it.isNotEmpty() }?.let { (if (it.size > 1) "Writers" else "Writer") to it },
        )
        if (creditLines.isNotEmpty()) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    creditLines.forEach { (label, names) -> LabelValue(label, names.take(3).joinToString()) }
                }
            }
        }

        (details.description ?: extra.overview)?.let { description ->
            item { ExpandableText(description, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        }

        // Episodes, as a horizontal shelf per season.
        if (details.movie == null && season != null) {
            if (details.seasons.size > 1) {
                item { SeasonPicker(details.seasons.map { it.label }, seasonIndex, { seasonIndex = it }, Modifier.padding(top = 20.dp, bottom = 4.dp)) }
            } else {
                item { SectionHeader("Episodes") }
            }
            item(key = "episodes-${season.number}") {
                val listState = rememberLazyListState(
                    initialFirstVisibleItemIndex = season.episodes.indexOfFirst { it.videoId == resume?.videoId }.coerceAtLeast(0)
                )
                LazyRow(
                    state = listState,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(season.episodes, key = { it.videoId }) { ep ->
                        EpisodeCard(
                            episode = ep,
                            label = Episodes.label(details, ep),
                            progress = resume?.takeIf { it.videoId == ep.videoId }?.progress,
                            watched = ep.videoId in watched,
                            downloaded = ep.videoId in downloaded,
                            onClick = { onEpisode(ep) },
                            onLongClick = { onToggleWatched(ep) },
                        )
                    }
                }
            }
        }

        if (extra.cast.isNotEmpty()) {
            item { SectionHeader("Cast") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(extra.cast, key = { _, it -> it.name + it.role }) { i, it -> CastMember(it) }
                }
            }
        }

        if (extra.trailers.isNotEmpty()) {
            item { SectionHeader("Trailers & videos") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.trailers, key = { it.youtubeId }) { TrailerCard(it, onClick = { openTrailer(it) }) }
                }
            }
        }

        if (extra.collection.isNotEmpty()) {
            item { SectionHeader(extra.collectionName ?: "Collection") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.collection, key = { "c" + it.tmdbId }) { t -> PosterCard(t.preview(), onClick = { onRelated(t) }) }
                }
            }
        }

        if (extra.similar.isNotEmpty()) {
            item { SectionHeader("More like this") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.similar, key = { "s" + it.tmdbId }) { t -> PosterCard(t.preview(), onClick = { onRelated(t) }) }
                }
            }
        }

        if (extra.companies.isNotEmpty()) {
            item { SectionHeader("Production") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(extra.companies, key = { it.name }) { CompanyCard(it) }
                }
            }
        }

        if (extra.facts.isNotEmpty()) {
            item { SectionHeader(if (details.movie != null) "Movie details" else "Show details") }
            item {
                Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    extra.facts.forEach { (label, value) -> LabelValue(label, value) }
                }
            }
        }
    }
}

/**
 * Page background: the artwork heavily blurred and dimmed with the page colour (Nuvio-style).
 * The scrim keeps text readable in both modes.
 */
@Composable
private fun BlurredBackground(backdrop: String?) {
    val bg = MaterialTheme.colorScheme.background
    val art = rememberSoftArt(backdrop)
    Box(Modifier.fillMaxSize()) {
        Crossfade(art, animationSpec = tween(400), label = "background") { image ->
            if (image != null) Image(
                image, null,
                contentScale = ContentScale.Crop,
                filterQuality = FilterQuality.High,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(
                    0f to bg.copy(alpha = 0.55f),
                    0.5f to bg.copy(alpha = 0.72f),
                    1f to bg.copy(alpha = 0.85f),
                )
            )
        )
    }
}

/** 1:02:03 or 23:41. */
private fun formatClock(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
