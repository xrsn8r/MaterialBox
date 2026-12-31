package app.materialbox.ui.screens

import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.BookmarkAdded
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.background
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.RoundButton
import app.materialbox.ui.components.Pick
import app.materialbox.ui.components.MainButton
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import app.materialbox.data.ai.Pick as AiPick
import kotlinx.coroutines.flow.map
import androidx.compose.material.icons.rounded.SearchOff
import app.materialbox.ui.components.EmptyState
import app.materialbox.ui.components.ErrorBox
import androidx.compose.foundation.layout.Row
import app.materialbox.data.model.MediaKind
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.UiState

/** What a search found: the best match as a page of its own, everything else under it. */
@Composable
internal fun Found(
    best: MediaItem?,
    rows: List<HomeRow>,
    kinds: List<MediaKind>,
    genres: List<String>,
    kind: MediaKind?,
    genre: String?,
    bottom: Dp,
    saved: Boolean,
    onKind: (MediaKind?) -> Unit,
    onGenre: (String?) -> Unit,
    onSave: (MediaItem, Boolean) -> Unit,
    onPlay: (MediaItem) -> Unit,
    onOpen: (MediaItem) -> Unit,
) {
    val rest = remember(rows, best) { rows.map { r -> r.copy(items = r.items.filter { it.id != best?.id }) }.filter { it.items.isNotEmpty() } }
    val list = rememberLazyListState()
    LaunchedEffect(best?.id) { list.scrollToItem(0) }
    LazyColumn(state = list, contentPadding = PaddingValues(bottom = bottom), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        if (best != null) item(key = "best") {
            val art = rememberTmdbArt(best)
            Column {
                TitleTop(
                    best, best.background ?: art?.backdrop ?: best.poster, best.logo ?: art?.logo, lit = listOf("Best match"),
                    facts = listOfNotNull(best.year, best.runtime, best.rating?.let { "IMDb $it" }), about = best.description,
                )
                Row(Modifier.padding(horizontal = 16.dp).padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MainButton("Play", { onPlay(best) }, icon = Icons.Rounded.PlayArrow)
                    RoundButton(
                        if (saved) Icons.Rounded.BookmarkAdded else Icons.Rounded.BookmarkAdd, if (saved) "Remove from watchlist" else "Add to watchlist",
                        { onSave(best, !saved) }, on = saved,
                    )
                    RoundButton(Icons.Rounded.Info, "Open ${best.title}", { onOpen(best) })
                }
            }
        } else item(key = "none") { Text("Nothing matches these filters.", Modifier.statusBarsPadding().padding(start = 16.dp, end = 16.dp, top = 24.dp), style = MaterialTheme.typography.bodyLarge) }
        if (kinds.size > 1 || genres.size > 1) item(key = "filters") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Pick("All", kind == null && genre == null, { onKind(null) }) }
                if (kinds.size > 1) items(kinds, key = { it.name }) { k -> Pick(SearchFilters.kindLabel(k), kind == k, { onKind(if (kind == k) null else k) }) }
                items(genres, key = { "g:$it" }) { g -> Pick(g, genre == g, { onGenre(if (genre == g) null else g) }) }
            }
        }
        items(rest, key = { it.key + it.title }) { row -> MediaRow(if (rest.size == 1) row.copy(title = "Also found") else row, onOpen) }
    }
}

/** What the model came up with for a question, best match first. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun AnswerPage(state: UiState<List<AiPick>>, bottom: Dp, onRetry: () -> Unit, onOpen: (MediaItem) -> Unit) = when (state) {
    UiState.Loading -> Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
    ) {
        LoadingIndicator(Modifier.size(56.dp))
        Text("Finding titles that fit. This can take a minute.", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    }
    is UiState.Error -> ErrorBox(state, onRetry)
    is UiState.Ready -> if (state.data.isEmpty()) {
        EmptyState(Icons.Rounded.SearchOff, "Nothing to show", "Your addons don't have the titles the model suggested. Try describing it another way.")
    } else LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bottom + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(state.data, key = { it.item.id }) { PickCard(it, onClick = { onOpen(it.item) }) }
    }
}

@Composable
internal fun SearchHint(text: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
