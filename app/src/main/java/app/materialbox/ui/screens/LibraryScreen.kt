package app.materialbox.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.SimklStatus
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.PosterCard
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** Simkl's lists from the last sync; null while loading or when not signed in. */
private sealed interface SimklState {
    data object Off : SimklState
    data object Loading : SimklState
    data class Ready(val lists: Map<SimklStatus, List<MediaItem>>) : SimklState
    data object Failed : SimklState
}

@Composable
fun LibraryScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit) {
    val container = LocalAppContainer.current
    val history by container.library.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val watchlist by container.library.watchlist.collectAsStateWithLifecycle(initialValue = emptyList())
    val account by container.simkl.account.collectAsStateWithLifecycle(initialValue = null)
    val scope = rememberCoroutineScope()

    val simkl by produceState<SimklState>(SimklState.Off, account?.signedIn) {
        if (account?.signedIn != true) { value = SimklState.Off; return@produceState }
        value = SimklState.Loading
        value = runCatching { container.simkl.lists() }.fold({ SimklState.Ready(it) }, { SimklState.Failed })
    }
    val simklLists = (simkl as? SimklState.Ready)?.lists.orEmpty()
    // Your watchlist plus Simkl's Plan to Watch, without duplicates.
    val combinedWatchlist = (watchlist + simklLists[SimklStatus.PLAN_TO_WATCH].orEmpty()).distinctBy { it.id }

    val nothing = history.isEmpty() && combinedWatchlist.isEmpty() && simklLists.values.all { it.isEmpty() }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text("Library", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.padding(16.dp))
        when (simkl) {
            SimklState.Loading -> SyncNote("Syncing with Simkl…")
            SimklState.Failed -> SyncNote("Couldn't reach Simkl. Showing what's on this phone.")
            else -> Unit
        }
        if (nothing && simkl != SimklState.Loading) {
            Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Text(
                    "Things you start watching show up here so you can pick up where you left off. " +
                        "Tap the bookmark on any title to save it to your watchlist.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            return@Column
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (history.isNotEmpty()) {
                item { Header("Continue watching") }
                item {
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(history, key = { it.item.id }) { entry ->
                            ContinueCard(entry, onOpen = { onOpen(entry.item) }) {
                                scope.launch { container.library.remove(entry.item.id) }
                            }
                        }
                    }
                }
            }
            if (combinedWatchlist.isNotEmpty()) {
                item { Header("Watchlist") }
                item { PosterRow(combinedWatchlist, onOpen) }
            }
            for (status in listOf(SimklStatus.WATCHING, SimklStatus.ON_HOLD, SimklStatus.COMPLETED, SimklStatus.DROPPED)) {
                val items = simklLists[status].orEmpty()
                if (items.isEmpty()) continue
                item(key = status.name + "-h") { Header(status.label) }
                item(key = status.name) { PosterRow(items, onOpen) }
            }
        }
    }
}

@Composable
private fun SyncNote(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
    )
}

@Composable
private fun Header(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun PosterRow(items: List<MediaItem>, onOpen: (MediaItem) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items, key = { it.id }) { item -> PosterCard(item, onClick = { onOpen(item) }) }
    }
}

@Composable
private fun ContinueCard(entry: WatchEntry, onOpen: () -> Unit, onRemove: () -> Unit) {
    Card(onClick = onOpen, shape = MaterialTheme.shapes.large, modifier = Modifier.width(300.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AsyncImage(
                model = entry.item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(72.dp).height(108.dp).clip(MaterialTheme.shapes.large),
            )
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(entry.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(entry.episodeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                LinearProgressIndicator(progress = { entry.progress }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
            }
            IconButton(onClick = onRemove) { Icon(Icons.Rounded.Close, "Remove from Continue watching") }
        }
    }
}
