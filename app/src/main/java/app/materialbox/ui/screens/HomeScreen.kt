package app.materialbox.ui.screens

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
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.materialbox.AppContainer
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.ErrorBox
import app.materialbox.ui.components.LoadingBox
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.UiState
import coil3.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class HomeViewModel(private val container: AppContainer) : ViewModel() {
    private val _rows = MutableStateFlow<UiState<List<HomeRow>>>(UiState.Loading)
    val rows: StateFlow<UiState<List<HomeRow>>> = _rows
    val refreshing = MutableStateFlow(false)
    val history: StateFlow<List<WatchEntry>> =
        container.library.history.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init { load() }

    fun load(pullToRefresh: Boolean = false) {
        viewModelScope.launch {
            if (pullToRefresh) refreshing.value = true else _rows.value = UiState.Loading
            _rows.value = runCatching { container.content.home() }
                .fold({ UiState.Ready(it) }, { UiState.Error(it.message ?: "Unknown error") })
            refreshing.value = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val vm = viewModel { HomeViewModel(container) }
    val state by vm.rows.collectAsStateWithLifecycle()
    val refreshing by vm.refreshing.collectAsStateWithLifecycle()
    val history by vm.history.collectAsStateWithLifecycle()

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
                item { Spacer(Modifier.windowInsetsTopHeight(WindowInsets.statusBars)) }
                item {
                    Text(
                        "MaterialBox",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                val featured = s.data.flatMap { it.items.take(4) }.filter { it.background != null || it.poster != null }.take(10)
                if (featured.isNotEmpty()) item { FeaturedCarousel(featured, onOpen) }
                if (history.isNotEmpty()) item { ContinueWatchingRow(history, onOpen) }
                items(s.data, key = { it.title }) { row -> MediaRow(row, onOpen) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FeaturedCarousel(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    HorizontalMultiBrowseCarousel(
        state = rememberCarouselState { items.size },
        preferredItemWidth = 300.dp,
        itemSpacing = 8.dp,
        contentPadding = PaddingValues(horizontal = 16.dp),
        modifier = Modifier.fillMaxWidth().height(220.dp),
    ) { index ->
        val item = items[index]
        Box(
            Modifier
                .fillMaxSize()
                .maskClip(MaterialTheme.shapes.extraLarge)
                .clickable { onOpen(item) }
        ) {
            AsyncImage(
                model = item.background ?: item.poster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            )
            Text(
                item.title,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(16.dp),
            )
        }
    }
}

@Composable
private fun ContinueWatchingRow(history: List<WatchEntry>, onOpen: (MediaItem) -> Unit) {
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
                    onClick = { onOpen(entry.item) },
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.width(240.dp),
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
        }
    }
}
