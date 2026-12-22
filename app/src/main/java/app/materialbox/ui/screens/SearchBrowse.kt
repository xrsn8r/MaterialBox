package app.materialbox.ui.screens

import app.materialbox.ui.rememberMorphShape
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.HomeLayout
import app.materialbox.data.RowStyle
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
                        selected = false,
                        onClick = { onPick(q) },
                        label = { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp)) },
                        leadingIcon = { Icon(Icons.Rounded.History, null, Modifier.size(18.dp)) },
                        trailingIcon = {
                            Icon(Icons.Rounded.Close, "Remove $q", Modifier.size(18.dp).clip(MaterialTheme.shapes.small).clickable { onForget(q) })
                        },
                    )
                }
            }
        }
        if (trending != null) item(key = "trending") {
            MediaRow(trending, onOpen, style = if (trending.items.size >= HomeLayout.TOP) RowStyle.RANKED else RowStyle.POSTERS)
        }
        if (genres.isNotEmpty()) {
            item(key = "genres") { RowTitle("Browse by genre") }
            itemsIndexed(genres.chunked(2), key = { _, it -> it.first() }) { row, pair ->
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEachIndexed { i, g -> GenreTile(g, row * 2 + i, { onGenre(g) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** A colourful tile with a large Material shape peeking out of the corner. [index] spreads the colours out. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun GenreTile(genre: String, index: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    // Steps of the golden angle keep neighbours well apart.
    val hue = (260f + index * 137.5f) % 360f
    val press = remember { MutableInteractionSource() }
    val shapes = listOf(
        MaterialShapes.Cookie9Sided, MaterialShapes.Clover4Leaf, MaterialShapes.SoftBurst, MaterialShapes.Flower,
        MaterialShapes.Cookie4Sided, MaterialShapes.Clover8Leaf, MaterialShapes.Sunny, MaterialShapes.Gem,
    )
    // Holding a tile turns its shape into the next one.
    val shape = rememberMorphShape(press, shapes[index % 8], shapes[(index + 1) % 8])
    Box(
        modifier
            .height(96.dp)
            .clip(MaterialTheme.shapes.extraLarge)
            .background(Brush.linearGradient(listOf(Color.hsv(hue, 0.68f, 0.62f), Color.hsv((hue + 40f) % 360f, 0.72f, 0.42f))))
            .clickable(press, LocalIndication.current, onClick = onClick),
    ) {
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .offset(x = 22.dp, y = 26.dp)
                .size(92.dp)
                .graphicsLayer { rotationZ = -18f }
                .background(Brush.linearGradient(listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.08f))), shape),
        )
        Text(
            genre,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 18.dp, top = 16.dp, end = 40.dp),
        )
    }
}

/** Everything the addons have for one genre, a row per catalog. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GenrePage(
    genre: String,
    state: UiState<List<HomeRow>>?,
    bottom: Dp,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(start = 12.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledTonalIconButton(onClick = onBack, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back to browse") }
            Text(genre, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 12.dp))
        }
        when (state) {
            null, UiState.Loading -> PosterRowsPlaceholder(Modifier.padding(top = 16.dp), rows = 2)
            is UiState.Error -> ErrorBox(state, onRetry)
            is UiState.Ready -> if (state.data.isEmpty()) {
                EmptyState(Icons.Rounded.SearchOff, "Nothing here", "None of your addons' catalogs returned any $genre titles.")
            } else {
                val styles = HomeLayout.styles(state.data)
                LazyColumn(
                    contentPadding = PaddingValues(top = 12.dp, bottom = bottom + 16.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    items(state.data, key = { it.key }) { row -> MediaRow(row, onOpen, style = styles[row.key] ?: RowStyle.POSTERS) }
                }
            }
        }
    }
}
