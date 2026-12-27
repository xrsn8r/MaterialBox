package app.materialbox.ui.screens

import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.rememberLazyListState
import app.materialbox.ui.PasskeyTip
import app.materialbox.data.attempt
import kotlinx.coroutines.delay
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.compose.LifecycleStartEffect
import app.materialbox.ui.LocalPowerSave
import app.materialbox.data.setWatchlisted
import app.materialbox.data.HomeLayout
import app.materialbox.ui.components.rememberResumer
import app.materialbox.ui.components.Resumer
import app.materialbox.ui.components.ContinueSheet
import app.materialbox.ui.components.ContinueCard
import app.materialbox.ui.components.RowTitle
import app.materialbox.ui.LiveHomeSection
import app.materialbox.ui.BatteryTip
import app.materialbox.ui.components.PosterRowsPlaceholder
import app.materialbox.ui.components.Placeholder
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.drop
import app.materialbox.ui.components.toUi
import app.materialbox.data.featuredItems
import app.materialbox.data.explain
import app.materialbox.data.arrangeByOrder
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsTopHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.UiState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.RectangleShape
import app.materialbox.player.PlayerSession
import app.materialbox.widget.ContinueWatchingWidget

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
        // Coming back online after a failed load: try again without waiting for a tap.
        viewModelScope.launch {
            container.network.online.drop(1).filter { it }.collect {
                if (_rows.value is UiState.Error && !needsAddon.value) load()
            }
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
            val result = attempt { container.content.home(fresh = pullToRefresh) }
            needsAddon.value = result.exceptionOrNull() is NoAddonsException
            result.onSuccess { rows ->
                _rows.value = UiState.Ready(rows)
                container.homeCache.write(addonUrls, rows)
            }.onFailure { e ->
                // Keep showing cached rows if the refresh fails (offline); otherwise show the error.
                if (!showing || needsAddon.value) _rows.value = explain(e, container.network.online.value, "Home").toUi()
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
    onForYou: () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(container) }
    val state by vm.rows.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val heroTrailers by LocalAppContainer.current.settings.heroTrailers.collectAsStateWithLifecycle(initialValue = false)
    val history by vm.history.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<WatchEntry?>(null) }
    val resumer = rememberResumer()
    BatteryTip()
    PasskeyTip()
    val powerSave = LocalPowerSave.current
    val context = LocalContext.current
    val needsAddon by vm.needsAddon.collectAsStateWithLifecycle()
    val heroHidden by vm.heroHidden.collectAsStateWithLifecycle()
    val rowOrder by vm.rowOrder.collectAsStateWithLifecycle()
    val rowsHidden by vm.rowsHidden.collectAsStateWithLifecycle()

    val suggestions = container.suggestions
    val aiReady by suggestions.ready.collectAsStateWithLifecycle(initialValue = false)
    val aiOnHome by suggestions.onHome.collectAsStateWithLifecycle(initialValue = false)
    val aiSaved by suggestions.saved.collectAsStateWithLifecycle()
    val aiStatus by suggestions.status.collectAsStateWithLifecycle()
    // Once Home has settled (and a sync has had time to finish), see whether new suggestions are due.
    if (aiReady && aiOnHome && !powerSave) LifecycleStartEffect(Unit) {
        val check = lifecycleScope.launch { delay(8_000); suggestions.refreshIfDue() }
        onStopOrDispose { check.cancel() }
    }

    if (needsAddon) {
        Onboarding(onOpenSettings)
        return
    }
    when (val s = state) {
        UiState.Loading -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Placeholder(Modifier.fillMaxWidth().height(460.dp), RectangleShape)
            PosterRowsPlaceholder(rows = 2)
        }
        is UiState.Error -> ErrorBox(s, onRetry = { vm.load() })
        is UiState.Ready -> PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { vm.load(pullToRefresh = true) },
            modifier = Modifier.fillMaxSize(),
        ) {
            val list = rememberLazyListState()
            LazyColumn(
                state = list,
                contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val featured = featuredItems(s.data.filter { it.key !in heroHidden })
                if (featured.isNotEmpty()) {
                    item(key = "hero") {
                        val tall = with(LocalDensity.current) { LocalConfiguration.current.screenHeightDp.dp.toPx() * 0.72f }
                        HeroPager(
                            featured, onOpen, trailers = heroTrailers && !powerSave && !PlayerSession.active,
                            scrolled = { if (list.firstVisibleItemIndex > 0) 1f else list.firstVisibleItemScrollOffset / tall },
                        )
                    }
                } else {
                    item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
                }
                item(key = "live") { LiveHomeSection() }
                if (history.isNotEmpty()) item { ContinueWatchingRow(history, onOpen, resumer, onMore = { menuFor = it }) }
                if (aiReady && aiOnHome) suggestionRows(aiSaved, aiStatus, onOpen, onForYou)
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
                val ranked = HomeLayout.rankedKey(rows)
                items(rows, key = { it.key }) { row -> MediaRow(row, onOpen, ranked = row.key == ranked) }
            }
        }
    }

    menuFor?.let { entry ->
        val watchlist by container.library.watchlist.collectAsStateWithLifecycle(emptyList())
        val saved = watchlist.any { it.id == entry.item.id }
        ContinueSheet(
            entry,
            onWatchlist = saved,
            onResume = { resumer.play(entry) },
            onDetails = { onOpen(entry.item) },
            onToggleWatchlist = { container.appScope.launch { container.setWatchlisted(entry.item, !saved) } },
            onRemove = {
                container.appScope.launch {
                    container.library.removeFromContinue(entry.item.id)
                    ContinueWatchingWidget.refresh(context.applicationContext)
                }
            },
            onDismiss = { menuFor = null },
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

@Composable
private fun ContinueWatchingRow(
    history: List<WatchEntry>,
    onOpen: (MediaItem) -> Unit,
    resumer: Resumer,
    onMore: (WatchEntry) -> Unit,
) {
    Column {
        RowTitle("Continue watching")
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(history, key = { it.item.id }) { entry ->
                ContinueCard(
                    entry,
                    onOpen = { onOpen(entry.item) },
                    onPlay = { resumer.play(entry) },
                    busy = resumer.busyId == entry.item.id,
                    onLongClick = { onMore(entry) },
                )
            }
        }
    }
}
