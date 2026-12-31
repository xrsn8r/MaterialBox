package app.materialbox.ui.screens

import app.materialbox.ui.LocalPageLight
import app.materialbox.ui.glassTint
import app.materialbox.ui.frosted
import app.materialbox.common.seenThroughGlass
import app.materialbox.common.rememberTouch
import app.materialbox.common.Cut
import app.materialbox.common.liquid
import app.materialbox.common.liquidSource
import app.materialbox.common.rememberLiquidSource
import app.materialbox.common.LiquidArea
import app.materialbox.common.LocalLiquidGlass
import kotlinx.serialization.json.Json
import app.materialbox.common.FamilyApp
import app.materialbox.common.Family
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.platform.LocalConfiguration
import app.materialbox.ui.components.TitleFacts
import app.materialbox.ui.melt
import app.materialbox.ui.colourSource
import app.materialbox.ui.LitBy
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import dev.chrisbanes.haze.rememberHazeState
import dev.chrisbanes.haze.hazeSource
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
import app.materialbox.data.episodeMarks
import app.materialbox.ui.components.EpisodeActionsSheet
import app.materialbox.data.resolveRelated
import android.content.Intent
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import app.materialbox.ui.ArtworkTheme
import app.materialbox.ui.rememberArtworkSeed
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.player.PlaybackHandoff
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.UiState
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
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
    // Opened with a Play button somewhere else: start as soon as the page knows what to play.
    LaunchedEffect(ready != null) {
        if (ready != null && PlayOnOpen.take(initial.id)) playTarget(ready, resume, watched)?.let { startEpisode(ready, it.episode) }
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
    val music = remember { container.family.has(FamilyApp.MUSIC) }
    // MB Books looks it up, so the button only shows when there is a book.
    val book by produceState<String?>(null, ready?.item?.id) { val d = ready; value = if (d != null && container.family.has(FamilyApp.BOOKS)) container.family.bookOf(d.item.title, d.item.forFamily()) else null }
    val backdrop = ready?.background ?: initial.background ?: art?.backdrop ?: initial.poster
    LitBy(initial)
    val seed = rememberArtworkSeed(initial.colourSource ?: backdrop)

    ArtworkTheme(seed) {
        Surface(Modifier.fillMaxSize(), color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onBackground) {
            val list = rememberLazyListState()
            val haze = rememberHazeState(); val liquid = rememberLiquidSource(); val glass = LocalLiquidGlass.current
            Box(Modifier.fillMaxSize()) {
                LiquidArea { Box(Modifier.fillMaxSize().then(if (glass) Modifier.liquidSource(liquid) else Modifier.hazeSource(haze))) {
                when (val s = state) {
                    UiState.Loading -> {
                        TitleTop(initial, backdrop, initial.logo ?: art?.logo, emptyList(), listOfNotNull(initial.year, initial.genres.take(2).joinToString(", ").ifBlank { null }), initial.description)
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
                        onSoundtrack = if (music) { { container.family.open(FamilyApp.MUSIC) { about(s.data) } } } else null,
                        onBook = if (book != null) { { container.family.open(FamilyApp.BOOKS) { about(s.data) } } } else null,
                        ratings = ratings,
                        onRelated = { title ->
                            scope.launch {
                                val item = resolveRelated(container.tmdb, container.content, title)
                                if (item != null) onOpen(item)
                                else Toast.makeText(context, "Couldn't find ${title.title} in your addons", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) }
                }
                } }
                DetailsHeader(
                    title = ready?.item?.title ?: initial.title,
                    list = list,
                    glass = if (glass) Modifier.liquid(liquid, Cut.Bar, touch = rememberTouch()) else Modifier.frosted(haze, tint = LocalPageLight.current?.tones?.lit ?: glassTint()),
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
                    about = actionsFor.overview,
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

/** The artwork melting into the page, with the title, the facts and what it's about on the left. */
@Composable
internal fun TitleTop(item: MediaItem, backdrop: String?, logo: String?, lit: List<String>, facts: List<String>, about: String?) {
    val tall = (LocalConfiguration.current.screenHeightDp * 0.58f).dp.coerceIn(360.dp, 560.dp)
    Box(Modifier.fillMaxWidth()) {
        Box(Modifier.seenThroughGlass(Color.Black)) { AsyncImage(backdrop, null, Modifier.fillMaxWidth().height(tall).melt(), contentScale = ContentScale.Crop) }
        // Shade for the clock.
        Box(Modifier.fillMaxWidth().height(120.dp).background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.background.copy(alpha = 0.5f), Color.Transparent))))
        Column(Modifier.fillMaxWidth().heightIn(min = tall).padding(horizontal = 16.dp), verticalArrangement = Arrangement.Bottom) {
            // At least this much of the picture stays clear, however long the words are.
            Spacer(Modifier.height(tall * 0.62f))
            TitleLogo(
                item, logo, maxHeight = 92.dp, textStyle = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Start,
                alignment = Alignment.BottomStart, modifier = Modifier.widthIn(max = 270.dp),
            )
            TitleFacts(lit, facts, Modifier.padding(top = 14.dp))
            if (about != null) ExpandableText(about, Modifier.padding(top = 8.dp).widthIn(max = 600.dp))
        }
    }
}

/** Tells another app which film or show it's about, and lets it find the way back. */
internal fun Intent.about(details: Details) {
    putExtra(Family.TITLE, details.item.title); putExtra(Family.SHOW, details.movie == null)
    putExtra(Family.ITEM, details.item.forFamily())
}
private fun MediaItem.forFamily() = Json.encodeToString(MediaItem.serializer(), copy(description = null))

/** Lets a Play button on another page open a title and start it. */
object PlayOnOpen {
    private var id: String? = null
    fun ask(item: MediaItem) { id = item.id }
    fun take(id: String) = (this.id == id).also { this.id = null }
}
