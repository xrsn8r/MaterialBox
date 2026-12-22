@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package app.materialbox.ui.screens

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.ai.Pick
import app.materialbox.data.ai.SuggestionsRepository.Saved
import app.materialbox.data.ai.SuggestionsRepository.Status
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import app.materialbox.ui.components.EmptyState
import app.materialbox.ui.components.MediaRow
import app.materialbox.ui.components.Placeholder
import app.materialbox.ui.components.RowTitle
import app.materialbox.ui.components.ScreenTitle
import coil3.compose.AsyncImage
import kotlinx.coroutines.launch

/** The For you rows on Home, under Continue watching. Their titles open the page with the reasons. */
internal fun LazyListScope.suggestionRows(saved: Saved?, status: Status, onOpen: (MediaItem) -> Unit, onMore: () -> Unit) {
    val rows = saved?.rows.orEmpty()
    if (rows.isEmpty()) {
        if (status is Status.Working) item(key = "ai:loading") {
            Column {
                RowTitle("For you")
                Row(Modifier.padding(start = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    repeat(4) { Placeholder(Modifier.width(120.dp).height(180.dp), MaterialTheme.shapes.large) }
                }
            }
        }
        if (status is Status.Failed) item(key = "ai:failed") {
            NoteCard("Couldn't get suggestions", status.message, Modifier.padding(horizontal = 16.dp), onClick = onMore)
        }
    }
    rows.forEachIndexed { i, row ->
        item(key = "ai:$i") { MediaRow(HomeRow(row.heading, row.picks.map { it.item }), onOpen, onTitle = onMore) }
    }
}

/** Suggestions with why each was picked. */
@Composable
fun ForYouScreen(contentPadding: PaddingValues, onOpen: (MediaItem) -> Unit, onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val suggestions = container.suggestions
    val saved by suggestions.saved.collectAsStateWithLifecycle()
    val status by suggestions.status.collectAsStateWithLifecycle()
    ForYouPage(
        saved ?: return, status, contentPadding, onOpen, onBack,
        onRefresh = suggestions::refresh,
        onDecline = { container.appScope.launch { suggestions.decline(it) } },
    )
}

@Composable
internal fun ForYouPage(
    saved: Saved,
    status: Status,
    contentPadding: PaddingValues,
    onOpen: (MediaItem) -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onDecline: (MediaItem) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().statusBarsPadding(),
        contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenTitle("For you", Modifier.padding(horizontal = 16.dp), onBack = onBack) }
        item { RefreshLine(saved, status, onRefresh, Modifier.padding(horizontal = 16.dp)) }
        if (saved.rows.isEmpty() && status is Status.Idle) item {
            EmptyState(Icons.Rounded.AutoAwesome, "No suggestions yet", "Refresh to get a set based on what you've watched and saved.")
        }
        saved.rows.forEachIndexed { i, row ->
            // The page itself is already called For you.
            if (i > 0) item(key = "title:$i") { RowTitle(row.heading) }
            items(row.picks, key = { "$i:${it.item.id}" }) { pick ->
                PickCard(pick, Modifier.padding(horizontal = 16.dp).animateItem(), onClick = { onOpen(pick.item) }, onDecline = { onDecline(pick.item) })
            }
        }
    }
}

/** Who picked these and when, with a button for a new set. */
@Composable
internal fun RefreshLine(saved: Saved, status: Status, onRefresh: () -> Unit, modifier: Modifier = Modifier) {
    val working = status is Status.Working
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val text = when {
            working -> "Finding titles for you. This can take a minute."
            status is Status.Failed -> status.message
            saved.at == 0L -> "Nothing picked yet"
            else -> {
                val ago = DateUtils.getRelativeTimeSpanString(saved.at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS)
                "Picked by ${saved.modelName}\n$ago" + saved.cost?.takeIf { it > 0 }?.let { "  ·  cost ${costLabel(it)}" }.orEmpty()
            }
        }
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = if (status is Status.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        if (working) LoadingIndicator(Modifier.size(40.dp))
        else FilledTonalButton(onClick = onRefresh, shapes = ButtonDefaults.shapes()) { Text("Refresh") }
    }
}

internal fun costLabel(dollars: Double): String =
    if (dollars < 0.001) "under 0.1¢" else "%.1f¢".format(dollars * 100)

/** One suggestion as a card: poster, title and the reason for it. */
@Composable
internal fun PickCard(pick: Pick, modifier: Modifier = Modifier, onClick: () -> Unit, onDecline: (() -> Unit)? = null) {
    Surface(onClick, modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            AsyncImage(
                model = pick.item.poster,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(64.dp).height(96.dp).clip(MaterialTheme.shapes.medium)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(pick.item.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(pick.item.year, pick.item.genres.firstOrNull() ?: SearchFilters.kindLabel(pick.item.kind)).joinToString("  ·  "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
                if (pick.reason.isNotBlank()) Text(pick.reason, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            }
            if (onDecline != null) IconButton(onClick = onDecline) {
                Icon(Icons.Rounded.Close, "Not interested in ${pick.item.title}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** A tappable card with an icon, a line of text and a quieter one under it. */
@Composable
internal fun NoteCard(title: String, text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
