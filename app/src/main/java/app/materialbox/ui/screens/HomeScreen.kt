package app.materialbox.ui.screens

import app.materialbox.data.arrangeByOrder
import kotlinx.coroutines.flow.first
import app.materialbox.ui.SharedOrigin
import app.materialbox.ui.sharedArtwork
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.combinedClickable
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.data.SimklStatus
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.materialbox.ui.rememberArtworkSeed
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.AppContainer
import app.materialbox.data.NoAddonsException
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.HeroPager
import app.materialbox.ui.components.LoadingBox
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.UiState
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val _rows = MutableStateFlow<UiState<List<HomeRow>>>(UiState.Loading)
    val rows: StateFlow<UiState<List<HomeRow>>> = _rows
    val refreshing = MutableStateFlow(false)
    val history: StateFlow<List<WatchEntry>> =
        container.library.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val rowOrder: StateFlow<List<String>> =
        container.settings.rowOrder.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
    val rowsHidden: StateFlow<Set<String>> =
        container.settings.rowsHidden.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
    val heroHidden: StateFlow<Set<String>> =
        container.settings.heroHidden.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    /** True when no addon is installed, so Home shows setup instead of rows. */
    val needsAddon = MutableStateFlow(false)

    init {
        // Reload whenever the set of installed addons changes (including first launch).
        viewModelScope.launch {
            container.addons.addons.map { list -> list.map { it.manifestUrl to it.manifest } }
                .distinctUntilChanged()
                .collect { load() }
        }
    }

    fun load(pullToRefresh: Boolean = false) {
        viewModelScope.launch {
            val addonUrls = container.addons.addons.first().map { it.manifestUrl }
            // Last session's rows first, so Home is instant; fresh rows replace them quietly.
            if (_rows.value !is UiState.Ready) {
                container.homeCache.read(addonUrls)?.let { _rows.value = UiState.Ready(it) }
            }
            val showing = _rows.value is UiState.Ready
            if (pullToRefresh) refreshing.value = true else if (!showing) _rows.value = UiState.Loading
            val result = runCatching { container.content.home() }
            needsAddon.value = result.exceptionOrNull() is NoAddonsException
            result.onSuccess { rows ->
                _rows.value = UiState.Ready(rows)
                container.homeCache.write(addonUrls, rows)
            }.onFailure { e ->
                // Keep showing cached rows if the refresh fails (offline); otherwise show the error.
                if (!showing || needsAddon.value) _rows.value = UiState.Error(e.message ?: "Unknown error")
            }
            refreshing.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    contentPadding: PaddingValues,
    onOpen: (MediaItem) -> Unit,
    onOpenSettings: () -> Unit,
    onThemeSeed: (Int?) -> Unit,
) {
    val container = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(container) }
    val state by vm.rows.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val heroTrailers by LocalAppContainer.current.settings.heroTrailers.collectAsStateWithLifecycle(initialValue = false)
    val history by vm.history.collectAsStateWithLifecycle()
    // Shows you're watching on Simkl (from any app) that aren't already in the local list.
    val simklLists by container.simkl.cachedLists.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { runCatching { container.simkl.refreshLists() } }
    val hidden by container.library.continueHidden.collectAsStateWithLifecycle(initialValue = emptySet())
    val simklWatching = remember(simklLists, history, hidden) {
        val local = history.map { it.item.id }.toSet()
        simklLists?.get(SimklStatus.WATCHING).orEmpty().filter { it.id !in local && it.id !in hidden }
    }
    var removing by remember { mutableStateOf<MediaItem?>(null) }
    val context = LocalContext.current
    val needsAddon by vm.needsAddon.collectAsStateWithLifecycle()
    val heroHidden by vm.heroHidden.collectAsStateWithLifecycle()
    val rowOrder by vm.rowOrder.collectAsStateWithLifecycle()
    val rowsHidden by vm.rowsHidden.collectAsStateWithLifecycle()

    // The app's colours follow the artwork of the hero currently on screen.
    var heroBackdrop by remember { mutableStateOf<String?>(null) }
    val seed = rememberArtworkSeed(heroBackdrop)
    LaunchedEffect(seed) { onThemeSeed(seed) }

    if (needsAddon) {
        Onboarding(onOpenSettings)
        return
    }
    when (val s = state) {
        UiState.Loading -> LoadingBox()
        is UiState.Error -> ErrorBox(s.message, onRetry = { vm.load() })
        is UiState.Ready -> PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.load(pullToRefresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val featured = featuredItems(s.data.filter { it.key !in heroHidden })
                if (featured.isNotEmpty()) {
                    item(key = "hero") { HeroPager(featured, onOpen, onCurrentBackdrop = { heroBackdrop = it }, trailers = heroTrailers && !app.materialbox.player.PlayerSession.active) }
                } else {
                    item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
                }
                if (history.isNotEmpty() || simklWatching.isNotEmpty()) item { ContinueWatchingRow(history, simklWatching, onOpen, onRemove = { removing = it }) }
                if (s.data.isEmpty()) {
                    item {
                        Text(
                            "Your addons don't provide any catalogs. Enable catalogs in your AIOStreams configuration, then pull to refresh.",
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.padding(16.dp),
                        )
                    }
                }
                val rows = arrangeByOrder(s.data.filter { it.key !in rowsHidden }, rowOrder) { it.key }
                items(rows, key = { it.key }) { row -> MediaRow(row, onOpen) }
            }
        }
    }

    removing?.let { item ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove from Continue watching?") },
            text = { Text("${item.title} comes back if you watch it again. Your watch history and Simkl aren't changed.") },
            confirmButton = {
                TextButton(onClick = {
                    removing = null
                    container.appScope.launch {
                        container.library.removeFromContinue(item.id)
                        app.materialbox.widget.ContinueWatchingWidget.refresh(context.applicationContext)
                    }
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Onboarding(onOpenSettings: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Welcome to MaterialBox", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Everything you browse and watch comes from your own Stremio addon, such as your AIOStreams instance. " +
                "Add its manifest URL to get started.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
        )
        Button(onClick = onOpenSettings) { Text("Add addon") }
    }
}

/** Up to 8 hero items, mixed across rows, preferring ones with a backdrop. */
private fun featuredItems(rows: List<HomeRow>): List<MediaItem> {
    val candidates = rows.flatMap { it.items.take(3) }.distinctBy { it.id }
    return (candidates.filter { it.background != null } + candidates.filter { it.background == null })
        .take(8)
}

@Composable
private fun ContinueWatchingRow(
    history: List<WatchEntry>,
    simkl: List<MediaItem>,
    onOpen: (MediaItem) -> Unit,
    onRemove: (MediaItem) -> Unit,
) {
    Column {
        Text(
            "Continue watching",
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(history, key = { it.item.id }) { entry ->
                Card(
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.width(240.dp)
                        .sharedArtwork(entry.item.id, active = SharedOrigin.token == "continue|${entry.item.id}")
                        .clip(MaterialTheme.shapes.large)
                        .combinedClickable(onClick = { SharedOrigin.tapped("continue", entry.item.id); onOpen(entry.item) }, onLongClick = { onRemove(entry.item) }),
                ) {
                    AsyncImage(
                        model = entry.item.background ?: entry.item.poster,
                        contentDescription = entry.item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(135.dp),
                    )
                    LinearProgressIndicator(progress = { entry.progress }, modifier = Modifier.fillMaxWidth())
                    Column(Modifier.padding(12.dp)) {
                        Text(entry.item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(entry.episodeLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
            items(simkl, key = { "simkl-" + it.id }) { item ->
                // Simkl only has posters; TMDB (when set up) gives a proper landscape still.
                val art = rememberTmdbArt(item)
                Card(
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.width(240.dp)
                        .sharedArtwork(item.id, active = SharedOrigin.token == "continue|${item.id}")
                        .clip(MaterialTheme.shapes.large)
                        .combinedClickable(onClick = { SharedOrigin.tapped("continue", item.id); onOpen(item) }, onLongClick = { onRemove(item) }),
                ) {
                    AsyncImage(
                        model = item.background ?: art?.backdrop ?: item.poster,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().height(135.dp),
                    )
                    Column(Modifier.padding(12.dp)) {
                        Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("Watching on Simkl", style = MaterialTheme.typography.bodySmall, maxLines = 1)
                    }
                }
            }
        }
    }
}
