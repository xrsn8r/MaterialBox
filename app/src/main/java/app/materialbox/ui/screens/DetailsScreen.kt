package app.materialbox.ui.screens

import app.materialbox.data.live.LiveDevice
import app.materialbox.ui.playOn
import app.materialbox.ui.DevicePickerDialog
import app.materialbox.ui.rememberOtherDevices
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material.icons.automirrored.rounded.List
import app.materialbox.data.StreamPrefs
import app.materialbox.data.StreamRanking
import androidx.compose.material.icons.rounded.CloudOff
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import app.materialbox.ui.components.toUi
import app.materialbox.data.explain
import app.materialbox.ui.components.episodeMarks
import app.materialbox.ui.components.EpisodeMark
import app.materialbox.ui.components.EpisodeActionsSheet
import app.materialbox.data.setEpisodesWatched
import app.materialbox.ui.sharedArtwork
import app.materialbox.ui.SharedOrigin
import app.materialbox.ui.components.PosterCard
import app.materialbox.data.resolveRelated
import app.materialbox.data.model.RelatedTitle
import app.materialbox.data.model.ScoreRating
import app.materialbox.data.StreamInfo
import app.materialbox.data.setWatchlisted
import kotlinx.coroutines.flow.combine
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Download
import app.materialbox.data.DownloadRepository
import app.materialbox.data.DownloadRecord
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import app.materialbox.data.model.Company
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
import app.materialbox.data.model.Trailer
import app.materialbox.ui.ArtworkTheme
import app.materialbox.ui.rememberArtworkSeed
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.SheetValue
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.AppContainer
import app.materialbox.data.StreamRepository
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackPlanner
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.UiState
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.withHalo
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class DetailsViewModel(private val container: AppContainer, val initial: MediaItem) : ViewModel() {
    private val _details = MutableStateFlow<UiState<Details>>(UiState.Loading)
    val details: StateFlow<UiState<Details>> = _details

    /** Streams for the episode whose picker is open; null when the picker is closed. */
    val streams = MutableStateFlow<StreamSheet?>(null)

    val resume: StateFlow<WatchEntry?> = container.library.history
        .map { list -> list.firstOrNull { it.item.id == initial.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Video IDs of this title marked watched. */
    val watched: StateFlow<Set<String>> = container.library.watched
        .map { all -> all.filter { it.startsWith(initial.id + "|") }.map { it.substringAfter('|') }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val onWatchlist: StateFlow<Boolean> = container.library.watchlist.map { list -> list.any { it.id == initial.id } }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun toggleWatchlist(item: MediaItem) {
        val add = !onWatchlist.value
        container.appScope.launch { container.setWatchlisted(item, add) }
    }

    fun markEpisodes(details: Details, mark: EpisodeMark) {
        container.appScope.launch { container.setEpisodesWatched(details.item, mark.episodes, mark.watched) }
    }

    /** TMDB extras (credits, studios, trailers…); null until loaded or without a TMDB key. */
    val tmdb = MutableStateFlow<ExtraInfo?>(null)
    val ratings = MutableStateFlow<List<ScoreRating>>(emptyList())

    data class StreamSheet(
        val episode: EpisodeItem,
        val state: UiState<StreamRepository.Result>,
        val noAddons: Boolean = false,
        /** Every stream, when the filters hid some (for "Show all"). */
        val all: List<StreamOption>? = null,
        val hidden: Int = 0,
        /** One-tap play is looking for a stream; the sheet only opens if it can't pick one. */
        val auto: Boolean = false,
        /** One-tap play found nothing within the filters. */
        val noMatch: Boolean = false,
    )

    /** A stream one-tap play picked; the screen starts it. */
    val autoPlay = kotlinx.coroutines.flow.MutableSharedFlow<Pair<EpisodeItem, StreamOption>>(extraBufferCapacity = 1)

    /** Start position chosen in the resume prompt: null resumes as usual, 0 starts over. */
    var startOverride: Long? = null

    /** The saved spot in [episode], when it's worth asking whether to resume. */
    suspend fun resumePoint(details: Details, episode: EpisodeItem): Long? {
        if (!container.settings.askResume.first()) return null
        val e = container.library.history.first()
            .firstOrNull { it.item.id == details.item.id && it.videoId == episode.videoId } ?: return null
        if (e.positionMs < 30_000 || e.durationMs <= 0 || e.positionMs > e.durationMs * 0.92) return null
        return e.positionMs
    }

    fun showAllStreams() {
        val s = streams.value ?: return
        val all = s.all ?: return
        val result = (s.state as? UiState.Ready)?.data ?: return
        streams.value = s.copy(state = UiState.Ready(result.copy(options = all)), all = null, hidden = 0, noMatch = false)
    }

    fun rememberChoice(option: StreamOption) {
        viewModelScope.launch { container.settings.rememberStreamChoice(option) }
    }

    init {
        load()
        // Refresh a saved copy or a failed load once the connection comes back.
        viewModelScope.launch {
            container.network.online.drop(1).filter { it }.collect {
                if (savedCopy.value || _details.value is UiState.Error) load()
            }
        }
        viewModelScope.launch { tmdb.value = container.tmdb.info(initial) }
        viewModelScope.launch { ratings.value = container.mdblist.ratings(initial) }
    }

    /** True while the page shows the saved copy because the addon couldn't be reached. */
    val savedCopy = MutableStateFlow(false)

    fun load() {
        viewModelScope.launch {
            if (_details.value !is UiState.Ready) _details.value = UiState.Loading
            runCatching { container.content.details(initial) }
                .onSuccess {
                    _details.value = UiState.Ready(it)
                    savedCopy.value = false
                    container.detailsCache.write(it)
                }
                .onFailure { e ->
                    if (_details.value is UiState.Ready) return@onFailure
                    val saved = container.detailsCache.read(initial.id)
                    if (saved != null) {
                        _details.value = UiState.Ready(saved)
                        savedCopy.value = true
                    } else {
                        _details.value = explain(e, container.network.online.value, "this title").toUi()
                    }
                }
        }
    }

    val downloads: StateFlow<List<DownloadRecord>> = container.downloads.records
        .map { all -> all.filter { it.item.id == initial.id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun download(details: Details, episode: EpisodeItem, option: StreamOption, onResult: (String) -> Unit) {
        viewModelScope.launch {
            val label = episodeLabel(details, episode)
            val title = if (details.movie == null) episode.title else null
            runCatching { container.downloads.enqueue(details.item, episode.videoId, label, title, option) }
                .onSuccess { onResult("Downloading ${if (details.movie == null) label else details.item.title}") }
                .onFailure { onResult(it.message ?: "Couldn't start the download") }
        }
    }

    /** The downloaded copy of an episode as a stream option, if it has finished. */
    private fun offlineOption(details: Details, episode: EpisodeItem): StreamOption? {
        val (record, file) = container.downloads.completedFile(downloads.value, details.item.id, episode.videoId) ?: return null
        return StreamOption(
            addonName = "Downloaded",
            label = "Play offline",
            detail = record.fileName,
            url = android.net.Uri.fromFile(file).toString(),
            infoHash = null,
            headers = emptyMap(),
            subtitles = record.subtitles,
            quality = null,
        )
    }

    fun openStreams(details: Details, episode: EpisodeItem, auto: Boolean = false) {
        viewModelScope.launch {
            val addons = container.addons.addons.first()
            val offline = offlineOption(details, episode)
            if (offline != null && auto) {
                autoPlay.tryEmit(episode to offline)
                return@launch
            }
            if (offline != null) {
                // Offer the download straight away; online streams follow if the addons answer.
                streams.value = StreamSheet(episode, UiState.Ready(StreamRepository.Result(listOf(offline), emptyList())))
                val online = runCatching { container.streams.streams(addons, details, episode) }.getOrNull()
                if (streams.value?.episode == episode && online != null) {
                    streams.value = StreamSheet(episode, UiState.Ready(online.copy(options = listOf(offline) + online.options)))
                }
                return@launch
            }
            if (addons.isEmpty()) {
                streams.value = StreamSheet(episode, UiState.Ready(StreamRepository.Result(emptyList(), emptyList())), noAddons = true)
                return@launch
            }
            streams.value = StreamSheet(episode, UiState.Loading, auto = auto)
            val result = runCatching { container.streams.streams(addons, details, episode) }
            // Ignore the result if the user closed or switched the sheet meanwhile.
            if (streams.value?.episode != episode) return@launch
            val found = result.getOrElse {
                streams.value = StreamSheet(episode, explain(it, container.network.online.value, "streams for this").toUi())
                return@launch
            }
            val prefs = container.settings.streamPrefs.first()
            if (auto) {
                val pick = StreamRanking.pick(found.options, prefs, container.settings.streamHabit.first())
                if (pick != null) {
                    streams.value = null
                    autoPlay.tryEmit(episode to pick)
                    return@launch
                }
            }
            val shown = StreamRanking.apply(found.options, prefs)
            val hidden = found.options.size - shown.size
            streams.value = StreamSheet(
                episode,
                UiState.Ready(found.copy(options = shown)),
                all = found.options.takeIf { hidden > 0 },
                hidden = hidden,
                noMatch = auto,
            )
        }
    }

    fun closeStreams() { streams.value = null }

    suspend fun prepare(details: Details, episode: EpisodeItem, option: StreamOption): PlaybackRequest {
        val request = PlaybackPlanner.request(container, details, episode, option)
        val start = startOverride
        startOverride = null
        return if (start != null) request.copy(startPositionMs = start) else request
    }

    companion object {
        fun episodeLabel(details: Details, episode: EpisodeItem): String = PlaybackPlanner.episodeLabel(details, episode)
    }
}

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
            android.widget.Toast.makeText(context, if (ok) "Playing on ${device.name}" else "Couldn't reach ${device.name}", android.widget.Toast.LENGTH_SHORT).show()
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
                text = { Text(DetailsViewModel.episodeLabel(d, episode) + " · stopped at " + formatClock(point)) },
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
        // The whole page is the shared element: it grows out of the tapped poster and shrinks
        // back into it, following the predictive back swipe.
        Surface(
            Modifier.sharedArtwork(initial.id, active = SharedOrigin.itemId == initial.id).fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Box(Modifier.fillMaxSize()) {
                BlurredBackground(backdrop)
                when (val s = state) {
                    UiState.Loading -> {
                        Backdrop(initial, backdrop, logo = initial.logo ?: art?.logo, genres = initial.genres)
                        LoadingIndicator(Modifier.align(Alignment.Center).size(56.dp))
                    }
                    is UiState.Error -> ErrorBox(s, onRetry = vm::load)
                    is UiState.Ready -> DetailsContent(
                        details = s.data,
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
                                else android.widget.Toast.makeText(context, "Couldn't find ${title.title} in your addons", android.widget.Toast.LENGTH_SHORT).show()
                            }
                        },
                    )
                }
                FilledTonalIconButton(
                    onClick = onBack,
                    modifier = Modifier.statusBarsPadding().padding(8.dp),
                ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
                if (savedCopy && ready != null) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 14.dp),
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
                    title = DetailsViewModel.episodeLabel(ready, actionsFor) + " · " + actionsFor.title,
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
                    title = DetailsViewModel.episodeLabel(ready, current.episode) +
                        if (ready.movie == null) " · ${current.episode.title}" else "",
                    onDismiss = vm::closeStreams,
                    onOpenSettings = { vm.closeStreams(); onOpenSettings() },
                    onDownload = { option ->
                        vm.download(ready, current.episode, option) {
                            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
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
private fun DetailsContent(
    details: Details,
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
    val allEpisodes = remember(details) { details.seasons.flatMap { it.episodes } }
    val resumeEpisode = allEpisodes.firstOrNull { it.videoId == resume?.videoId }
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
        } catch (_: android.content.ActivityNotFoundException) {
            // No browser or YouTube app; nothing sensible to do.
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(bottom = 32.dp),
        modifier = Modifier.fillMaxSize().navigationBarsPadding(),
    ) {
        item { Backdrop(details.item, backdrop, logo, details.genres) }

        // Play / resume.
        item {
            val target: EpisodeItem? = details.movie ?: resumeEpisode
                ?: nextUnwatched(details, watched)
                ?: allEpisodes.firstOrNull()
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (target != null) {
                    val resuming = resume?.videoId == target.videoId && resume.positionMs > 0
                    val label = buildString {
                        append(if (resuming) "Resume" else "Play")
                        if (details.movie == null) append("  ·  ").append(DetailsViewModel.episodeLabel(details, target))
                    }
                    Button(onClick = { onEpisode(target) }, modifier = Modifier.weight(1f).height(56.dp)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(8.dp))
                        Text(label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (onChooseStream != null) {
                        FilledTonalIconButton(onClick = { onChooseStream(target) }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.AutoMirrored.Rounded.List, "Choose a stream")
                        }
                    }
                    if (onPlayOnTv != null) {
                        FilledTonalIconButton(onClick = { onPlayOnTv(target) }, modifier = Modifier.size(56.dp)) {
                            Icon(Icons.Rounded.Tv, "Play on TV")
                        }
                    }
                } else {
                    Spacer(Modifier.weight(1f))
                }
                FilledTonalIconToggleButton(
                    checked = onWatchlist,
                    onCheckedChange = { onToggleWatchlist() },
                    modifier = Modifier.size(56.dp),
                ) {
                    Icon(
                        if (onWatchlist) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd,
                        if (onWatchlist) "Remove from watchlist" else "Add to watchlist",
                    )
                }
            }
        }

        // Year, runtime, certification, seasons; then ratings.
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    details.year?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    details.runtime?.let { Text(it, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
                    extra.certification?.let { Badge(it) }
                    if (details.movie == null) {
                        val n = details.seasons.count { it.number > 0 }
                        if (n > 1) Text("$n seasons", style = MaterialTheme.typography.titleMedium)
                    }
                }
                if (details.rating != null || extra.tmdbScore != null || ratings.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        // MDBList's IMDb score replaces the addon's when both exist.
                        if (ratings.none { it.source == "IMDb" }) details.rating?.let { Rating("IMDb", it, Color(0xFFF5C518)) }
                        ratings.firstOrNull { it.source == "IMDb" }?.let { Rating(it.source, it.value, Color(it.accent)) }
                        extra.tmdbScore?.let { Rating("TMDB", "$it%", Color(0xFF01B4E4)) }
                        ratings.filter { it.source != "IMDb" }.forEach { Rating(it.source, it.value, Color(it.accent)) }
                    }
                }
            }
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
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 16.dp),
                    ) {
                        items(details.seasons.size) { i ->
                            FilterChip(
                                selected = i == seasonIndex,
                                onClick = { seasonIndex = i },
                                label = { Text(details.seasons[i].label) },
                            )
                        }
                    }
                }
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
                            label = DetailsViewModel.episodeLabel(details, ep),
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
                    items(extra.cast, key = { it.name + it.role }) { CastMember(it) }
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

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
    )
}

@Composable
private fun Badge(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        modifier = Modifier
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

@Composable
private fun Rating(source: String, value: String, accent: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(source, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Black, color = accent)
        Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LabelValue(label: String, value: String) {
    Row {
        Text(
            "$label:",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(140.dp),
        )
        Text(value, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ExpandableText(text: String, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var overflows by remember { mutableStateOf(false) }
    Column(modifier.animateContentSize()) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            maxLines = if (expanded) Int.MAX_VALUE else 4,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
        )
        if (overflows || expanded) {
            Text(
                if (expanded) "Show less" else "Show more",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 6.dp).clickable { expanded = !expanded },
            )
        }
    }
}

@Composable
private fun EpisodeCard(
    episode: EpisodeItem,
    label: String,
    progress: Float?,
    watched: Boolean,
    downloaded: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    Column(
        Modifier
            .width(260.dp)
            .clip(MaterialTheme.shapes.large)
            // Long-press toggles watched.
            .combinedClickable(
                onClick = onClick,
                onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
                onLongClickLabel = if (watched) "Mark unwatched" else "Mark watched",
            )
    ) {
        Box {
            AsyncImage(
                model = episode.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            if (downloaded) {
                Icon(
                    Icons.Rounded.DownloadDone,
                    contentDescription = "Downloaded",
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(8.dp)
                        .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                        .padding(3.dp)
                        .size(18.dp),
                )
            }
            if (watched) {
                Icon(
                    Icons.Rounded.CheckCircle,
                    contentDescription = "Watched",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                        .padding(2.dp)
                        .size(20.dp),
                )
            } else progress?.let {
                LinearProgressIndicator(
                    progress = { it },
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp),
                )
            }
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
        )
        Text(
            episode.title,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 2.dp),
        )
        episode.overview?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 2.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun CastMember(person: Person) {
    Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(88.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) {
            // Initials show until (or instead of) the photo.
            Text(
                person.name.split(" ").mapNotNull { it.firstOrNull()?.uppercase() }.take(2).joinToString(""),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (person.photo != null) {
                AsyncImage(
                    model = person.photo,
                    contentDescription = person.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            person.name,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 6.dp),
        )
        person.role?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
private fun TrailerCard(trailer: Trailer, onClick: () -> Unit) {
    Column(Modifier.width(240.dp).clip(MaterialTheme.shapes.large).clickable(onClick = onClick)) {
        Box(contentAlignment = Alignment.Center) {
            AsyncImage(
                model = trailer.thumbnail,
                contentDescription = trailer.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Box(
                Modifier.size(44.dp).background(Color.Black.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Rounded.PlayArrow, null, tint = Color.White) }
        }
        Text(
            trailer.name,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp, end = 2.dp),
        )
        trailer.year?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 2.dp))
        }
    }
}

@Composable
private fun CompanyCard(company: Company) {
    // Studio logos are mostly dark-on-transparent, so they sit on a light card like Nuvio's.
    Box(
        Modifier
            .width(150.dp)
            .height(84.dp)
            .clip(MaterialTheme.shapes.large)
            .background(Color(0xFFEDEDED))
            .padding(14.dp),
        contentAlignment = Alignment.Center,
    ) {
        var failed by remember(company.logo) { mutableStateOf(company.logo == null) }
        if (!failed) {
            AsyncImage(
                model = company.logo,
                contentDescription = company.name,
                contentScale = ContentScale.Fit,
                onError = { failed = true },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Text(
                company.name,
                style = MaterialTheme.typography.titleSmall,
                color = Color(0xFF1F1F1F),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StreamPickerSheet(
    sheet: DetailsViewModel.StreamSheet,
    title: String,
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit,
    onDownload: (StreamOption) -> Unit,
    onChoose: (StreamOption) -> Unit,
    onRetry: () -> Unit = {},
    onShowAll: () -> Unit = {},
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        when (val s = sheet.state) {
            UiState.Loading -> Column(
                Modifier.fillMaxWidth().height(200.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                LoadingIndicator(Modifier.size(48.dp))
                if (sheet.auto) Text("Finding the best stream…", style = MaterialTheme.typography.bodyMedium)
            }
            is UiState.Error -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(s.title, style = MaterialTheme.typography.titleMedium)
                Text(s.message, style = MaterialTheme.typography.bodyMedium)
                Button(onClick = onRetry, modifier = Modifier.padding(top = 8.dp)) { Text("Try again") }
            }
            is UiState.Ready -> {
                val result = s.data
                when {
                    sheet.noAddons -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Add an addon that provides streams in Settings to watch this.")
                        Button(onClick = onOpenSettings) { Text("Open settings") }
                    }
                    result.options.isEmpty() && sheet.hidden == 0 -> Text(
                        "No playable streams found. MaterialBox plays direct links, so make sure your addon has a debrid " +
                            "service or other direct source configured." +
                            if (result.failedAddons.isNotEmpty()) "\n\nNot reachable: ${result.failedAddons.joinToString()}." else "",
                        modifier = Modifier.padding(24.dp),
                    )
                    else -> {
                        if (sheet.noMatch || sheet.hidden > 0) {
                            Row(
                                Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    when {
                                        sheet.noMatch && sheet.hidden > 0 -> "No stream matched your filters for one-tap play. ${sheet.hidden} hidden."
                                        sheet.noMatch -> "Couldn't pick a stream automatically. Choose one below."
                                        else -> "${sheet.hidden} hidden by your filters"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.weight(1f),
                                )
                                if (sheet.hidden > 0) TextButton(onClick = onShowAll) { Text("Show all") }
                            }
                        }
                        val manyAddons = result.options.map { it.addonName }.distinct().size > 1
                        LazyColumn(
                            Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            items(result.options) { option ->
                                StreamRow(
                                    option,
                                    showAddon = manyAddons,
                                    onClick = { onChoose(option) },
                                    onDownload = if (option.addonName != "Downloaded" && DownloadRepository.canDownload(option)) {
                                        { onDownload(option) }
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRow(option: StreamOption, showAddon: Boolean, onClick: () -> Unit, onDownload: (() -> Unit)?) {
    val info = remember(option) { StreamInfo.of(option) }
    val offline = option.addonName == "Downloaded"
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = if (offline) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val badge = if (offline) "Offline" else info.quality
                    badge?.let {
                        Text(
                            it,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Text(
                        if (offline) "Downloaded copy" else info.title ?: option.label,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (info.tags.isNotEmpty()) {
                    Text(
                        info.tags.joinToString("  ·  "),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val langs = listOfNotNull(
                    info.audioFlags.takeIf { it.isNotEmpty() }?.let { "Audio " + it.joinToString(" ") },
                    info.subtitleFlags.takeIf { it.isNotEmpty() }?.let { "Subs " + it.joinToString(" ") },
                    info.bitrate,
                    option.addonName.takeIf { showAddon && !offline },
                )
                if (langs.isNotEmpty()) {
                    Text(
                        langs.joinToString("   "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onDownload != null) IconButton(onClick = onDownload) { Icon(Icons.Rounded.Download, "Download") }
        }
    }
}

/**
 * Page background: the artwork heavily blurred and dimmed with the page colour (Nuvio-style).
 * Real blur on Android 12+ (all supported devices); the scrim keeps text readable in both modes.
 */
@Composable
private fun BlurredBackground(backdrop: String?) {
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize()) {
        AsyncImage(
            model = backdrop,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .blur(60.dp, BlurredEdgeTreatment.Rectangle),
        )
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

/** The episode after the furthest one watched (specials aside), or the first episode if none are watched. */
internal fun nextUnwatched(details: Details, watched: Set<String>): EpisodeItem? {
    val ordered = details.seasons.filter { it.number > 0 }.sortedBy { it.number }.flatMap { s -> s.episodes.sortedBy { it.number } }
    val last = ordered.indexOfLast { it.videoId in watched }
    return ordered.getOrNull(last + 1) ?: ordered.firstOrNull().takeIf { last < 0 }
}

/** 1:02:03 or 23:41. */
private fun formatClock(ms: Long): String {
    val t = ms / 1000
    val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}
