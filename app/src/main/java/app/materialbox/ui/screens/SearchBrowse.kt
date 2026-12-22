package app.materialbox.ui.screens

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.HomeLayout
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.components.*

/** Search before anything is typed: recent searches, what's popular, and genres to wander through. */
@Composable
internal fun BrowsePage(
    recent: List<String>,
    trending: HomeRow?,
    genres: List<String>,
    bottom: Dp,
    onPick: (String) -> Unit,
    onForget: (String) -> Unit,
    onClear: () -> Unit,
    onGenre: (String) -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    LazyColumn(contentPadding = PaddingValues(bottom = bottom + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (recent.isNotEmpty()) item(key = "recent") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RowTitle("Recent", Modifier.weight(1f))
                TextButton(onClick = onClear, modifier = Modifier.padding(end = 8.dp)) { Text("Clear all") }
            }
            Row(
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                recent.forEach { q ->
                    InputChip(
                        shape = CircleShape,
                        selected = false,
                        onClick = { onPick(q) },
                        label = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                        leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            Icon(Icons.Rounded.Close, "Remove $q", Modifier.size(18.dp).clip(CircleShape).clickable { onForget(q) })
                        },
                    )
                }
            }
        }
        if (trending != null) item(key = "trending") {
            MediaRow(trending, onOpen, ranked = trending.items.size >= HomeLayout.TOP)
        }
        if (genres.isNotEmpty()) {
            item(key = "genres") { RowTitle("Browse by genre") }
            items(genres.chunked(2), key = { it.first() }) { pair ->
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { g -> GenreTile(g, { onGenre(g) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GenreTile(genre: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(onClick, modifier.height(64.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Box(Modifier.padding(horizontal = 16.dp), contentAlignment = Alignment.CenterStart) {
            Text(genre, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Everything the addons have for one genre, a row per catalog. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GenrePage(
    genre: String,
    state: UiState<List<HomeRow>>?,
    bottom: Dp,
    onRetry: () -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        when (state) {
            null, UiState.Loading -> PosterRowsPlaceholder(Modifier.padding(top = 16.dp), rows = 2)
            is UiState.Error -> ErrorBox(state, onRetry)
            is UiState.Ready -> if (state.data.isEmpty()) {
                EmptyState(Icons.Rounded.SearchOff, "Nothing here", "None of your addons' catalogs returned any $genre titles.")
            } else {
                val ranked = HomeLayout.rankedKey(state.data)
                LazyColumn(
                    contentPadding = PaddingValues(top = 12.dp, bottom = bottom + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(state.data, key = { it.key }) { row -> MediaRow(row, onOpen, ranked = row.key == ranked) }
                }
            }
        }
    }
}
