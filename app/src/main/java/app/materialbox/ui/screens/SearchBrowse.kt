package app.materialbox.ui.screens

import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.interaction.DragInteraction
import app.materialbox.ui.components.ScreenTitle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.background
import coil3.compose.AsyncImage
import com.materialkolor.hct.Hct
import app.materialbox.ui.LocalDarkTheme
import androidx.compose.foundation.shape.CircleShape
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
    /** A poster for each genre there is one for. */
    posters: Map<String, String>,
    bottom: Dp,
    onPick: (String) -> Unit,
    onForget: (String) -> Unit,
    onClear: () -> Unit,
    onGenre: (String) -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    val list = rememberLazyListState()
    // The rows come in one by one, and a new one above mustn't push the page down. Once you've scrolled, it stays put.
    var touched by remember { mutableStateOf(false) }
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) touched = true } }
    LaunchedEffect(trending != null, recent.isNotEmpty(), genres.isNotEmpty()) { if (!touched) list.scrollToItem(0) }
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = PaddingValues(bottom = bottom + 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(key = "title") { ScreenTitle("Search", Modifier.statusBarsPadding().padding(horizontal = 16.dp)) }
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
                    pair.forEach { g -> GenreTile(g, posters[g], { onGenre(g) }, Modifier.weight(1f)) }
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

/** A genre in a colour of its own, with one of its posters peeking in. */
@Composable
private fun GenreTile(genre: String, poster: String?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val dark = LocalDarkTheme.current
    val ground = remember(genre, dark) { Color(Hct.from(genreHue(genre), 38.0, if (dark) 32.0 else 84.0).toInt()) }
    Box(modifier.height(112.dp).clip(RoundedCornerShape(28.dp)).background(ground).clickable(role = Role.Button, onClick = onClick)) {
        if (poster != null) AsyncImage(
            poster, null, contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.BottomEnd).offset(12.dp, 26.dp).graphicsLayer { rotationZ = 14f }.size(78.dp, 117.dp).clip(MaterialTheme.shapes.medium),
        )
        Text(
            genre, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (dark) Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 16.dp, top = 14.dp).fillMaxWidth(if (poster != null) 0.68f else 0.9f),
        )
    }
}

/** Well-known genres in fitting colours; the rest get one from their name. */
internal fun genreHue(genre: String): Double {
    val g = genre.lowercase()
    return GenreHues.firstOrNull { (word, _) -> word in g }?.second ?: (Math.floorMod(g.hashCode(), 360)).toDouble()
}

private val GenreHues = listOf(
    "action" to 28.0, "adventure" to 90.0, "animation" to 300.0, "anime" to 200.0, "comedy" to 75.0, "crime" to 255.0, "documentary" to 170.0, "drama" to 130.0,
    "family" to 110.0, "fantasy" to 285.0, "horror" to 15.0, "music" to 325.0, "mystery" to 270.0, "romance" to 355.0, "sci" to 225.0, "slice" to 150.0,
    "sport" to 145.0, "supernatural" to 310.0, "thriller" to 240.0, "war" to 60.0, "western" to 50.0, "history" to 65.0,
)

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
