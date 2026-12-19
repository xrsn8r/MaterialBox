package app.materialbox.ui.screens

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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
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
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.player.PlaybackHandoff
import app.materialbox.player.PlaybackRequest
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.UiState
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

    data class StreamSheet(val episode: EpisodeItem, val state: UiState<StreamRepository.Result>, val noAddons: Boolean = false)

    init { load() }

    fun load() {
        viewModelScope.launch {
            _details.value = UiState.Loading
            _details.value = runCatching { container.content.details(initial) }
                .fold({ UiState.Ready(it) }, { UiState.Error(it.message ?: "Couldn't load details") })
        }
    }

    fun openStreams(details: Details, episode: EpisodeItem) {
        viewModelScope.launch {
            val addons = container.addons.addons.first()
            if (addons.isEmpty()) {
                streams.value = StreamSheet(episode, UiState.Ready(StreamRepository.Result(emptyList(), emptyList())), noAddons = true)
                return@launch
            }
            streams.value = StreamSheet(episode, UiState.Loading)
            val result = runCatching { container.streams.streams(addons, details, episode) }
            // Ignore the result if the user closed or switched the sheet meanwhile.
            if (streams.value?.episode == episode) {
                streams.value = StreamSheet(
                    episode,
                    result.fold({ UiState.Ready(it) }, { UiState.Error(it.message ?: "Couldn't load streams") }),
                )
            }
        }
    }

    fun closeStreams() { streams.value = null }

    /** Builds the player request: engine from settings for this kind, resume point from the library. */
    suspend fun prepare(details: Details, episode: EpisodeItem, option: StreamOption): PlaybackRequest {
        val engine = container.settings.engines.first()[details.item.kind]
            ?: container.settings.defaultEngine(details.item.kind)
        return PlaybackRequest(
            item = details.item,
            videoId = episode.videoId,
            episodeLabel = episodeLabel(details, episode),
            title = details.item.title,
            url = option.url!!,
            headers = option.headers,
            subtitles = option.subtitles,
            engine = engine,
            startPositionMs = container.library.resumePosition(details.item.id, episode.videoId),
        )
    }

    companion object {
        fun episodeLabel(details: Details, episode: EpisodeItem): String = when {
            details.movie != null -> "Movie"
            details.item.kind == MediaKind.ANIME -> "Episode ${episode.number}"
            else -> "S${episode.season} · E${episode.number}"
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun DetailsScreen(
    initial: MediaItem,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val container = LocalAppContainer.current
    val vm = viewModel(key = initial.id) { DetailsViewModel(container, initial) }
    val state by vm.details.collectAsStateWithLifecycle()
    val sheet by vm.streams.collectAsStateWithLifecycle()
    val resume by vm.resume.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Box(Modifier.fillMaxSize()) {
        when (val s = state) {
            UiState.Loading -> {
                Header(initial, null)
                LoadingIndicator(Modifier.align(Alignment.Center).size(56.dp))
            }
            is UiState.Error -> ErrorBox(s.message, onRetry = vm::load)
            is UiState.Ready -> DetailsContent(
                details = s.data,
                resume = resume,
                onEpisode = { vm.openStreams(s.data, it) },
            )
        }
        FilledTonalIconButton(
            onClick = onBack,
            modifier = Modifier.statusBarsPadding().padding(8.dp),
        ) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back") }
    }

    val ready = (state as? UiState.Ready)?.data
    val current = sheet
    if (current != null && ready != null) {
        StreamPickerSheet(
            sheet = current,
            title = DetailsViewModel.episodeLabel(ready, current.episode) +
                if (ready.movie == null) " · ${current.episode.title}" else "",
            onDismiss = vm::closeStreams,
            onOpenSettings = { vm.closeStreams(); onOpenSettings() },
            onChoose = { option ->
                scope.launch {
                    PlaybackHandoff.current = vm.prepare(ready, current.episode, option)
                    vm.closeStreams()
                    onPlay()
                }
            },
        )
    }
}

@Composable
private fun Header(item: MediaItem, details: Details?) {
    Box(Modifier.fillMaxWidth().height(320.dp)) {
        AsyncImage(
            model = details?.background ?: item.background ?: item.poster,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            Modifier.fillMaxSize().background(
                Brush.verticalGradient(listOf(Color.Transparent, MaterialTheme.colorScheme.surface))
            )
        )
        Row(
            Modifier.align(Alignment.BottomStart).padding(16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            AsyncImage(
                model = item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(110.dp).aspectRatio(2f / 3f).clip(MaterialTheme.shapes.large),
            )
            Column(Modifier.padding(start = 16.dp)) {
                Text(item.title, style = MaterialTheme.typography.headlineMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                val meta = listOfNotNull(details?.year, details?.runtime, details?.rating?.let { "★ $it" }).joinToString("  ·  ")
                if (meta.isNotEmpty()) {
                    Text(meta, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun DetailsContent(details: Details, resume: WatchEntry?, onEpisode: (EpisodeItem) -> Unit) {
    var seasonIndex by rememberSaveable(details.item.id) {
        mutableIntStateOf(
            // Open on the season of the last-watched episode, if any.
            details.seasons.indexOfFirst { s -> s.episodes.any { it.videoId == resume?.videoId } }.coerceAtLeast(0)
        )
    }
    val season = details.seasons.getOrNull(seasonIndex)

    LazyColumn(contentPadding = PaddingValues(bottom = 32.dp), modifier = Modifier.navigationBarsPadding()) {
        item { Header(details.item, details) }
        if (details.genres.isNotEmpty()) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(details.genres) { SuggestionChip(onClick = {}, label = { Text(it) }) }
                }
            }
        }
        details.movie?.let { movie ->
            item {
                val resuming = resume?.videoId == movie.videoId && resume.positionMs > 0
                Button(
                    onClick = { onEpisode(movie) },
                    modifier = Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
                ) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (resuming) "Resume" else "Play")
                }
            }
        }
        if (details.movie == null && resume != null) {
            val ep = details.seasons.flatMap { it.episodes }.firstOrNull { it.videoId == resume.videoId }
            if (ep != null) {
                item {
                    OutlinedButton(
                        onClick = { onEpisode(ep) },
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).height(52.dp),
                    ) { Text("Resume ${resume.episodeLabel}") }
                }
            }
        }
        details.description?.let {
            item {
                Text(it, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.padding(16.dp))
            }
        }
        if (details.seasons.size > 1) {
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(details.seasons.size) { i ->
                        FilterChip(
                            selected = i == seasonIndex,
                            onClick = { seasonIndex = i },
                            label = { Text(details.seasons[i].label) },
                        )
                    }
                }
            }
        }
        season?.let { s ->
            items(s.episodes, key = { it.videoId }) { ep ->
                EpisodeRow(ep, watched = resume?.videoId == ep.videoId, onClick = { onEpisode(ep) })
            }
        }
    }
}

@Composable
private fun EpisodeRow(episode: EpisodeItem, watched: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            model = episode.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .width(140.dp)
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                "${episode.number}. ${episode.title}",
                style = MaterialTheme.typography.titleSmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            episode.overview?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (watched) {
                Text("Last watched", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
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
    onChoose: (StreamOption) -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        )) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        when (val s = sheet.state) {
            UiState.Loading -> Box(Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                LoadingIndicator(Modifier.size(48.dp))
            }
            is UiState.Error -> Text(s.message, modifier = Modifier.padding(24.dp))
            is UiState.Ready -> {
                val result = s.data
                when {
                    sheet.noAddons -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text("Add a stream addon in Settings to watch this.")
                        Button(onClick = onOpenSettings) { Text("Open settings") }
                    }
                    result.options.isEmpty() -> Text(
                        "No streams found." + if (result.failedAddons.isNotEmpty()) " Not reachable: ${result.failedAddons.joinToString()}." else "",
                        modifier = Modifier.padding(24.dp),
                    )
                    else -> {
                        val playable = result.options.count { it.playable }
                        if (playable == 0) {
                            Text(
                                "Only torrent streams were found. MaterialBox plays direct links: configure a debrid service " +
                                    "in your addon (e.g. Torrentio) or add an addon that serves HTTP streams.",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                            )
                        }
                        LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(bottom = 24.dp)) {
                            items(result.options) { option ->
                                StreamRow(option, onClick = { if (option.playable) onChoose(option) })
                                HorizontalDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamRow(option: StreamOption, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        enabled = option.playable,
        supportingContent = option.detail?.let { { Text(it, maxLines = 4, overflow = TextOverflow.Ellipsis) } },
        overlineContent = { Text(option.addonName + if (!option.playable) " · torrent (not playable)" else "") },
        trailingContent = option.quality?.let { { Text(if (it >= 2160) "4K" else "${it}p", style = MaterialTheme.typography.labelLarge) } },
        modifier = Modifier.alpha(if (option.playable) 1f else 0.45f),
    ) {
        Text(option.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
