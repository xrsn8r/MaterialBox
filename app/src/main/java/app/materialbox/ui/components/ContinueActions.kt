package app.materialbox.ui.components

import app.materialbox.ui.GlassSheet
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.WatchEntry
import app.materialbox.player.LiveOpener
import app.materialbox.ui.LocalAppContainer
import coil3.compose.AsyncImage
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Carries on watching without going through the details page. */
@Stable
class Resumer internal constructor(private val start: (WatchEntry, Resumer) -> Job) {
    /** Title whose stream is being found. */
    var busyId by mutableStateOf<String?>(null)
        internal set
    private var job: Job? = null

    fun play(entry: WatchEntry) {
        job?.cancel()
        busyId = entry.item.id
        job = start(entry, this)
    }
}

@Composable
fun rememberResumer(): Resumer {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    return remember {
        Resumer { entry, self ->
            scope.launch {
                val problem = LiveOpener.open(container, entry.item, entry.videoId, entry.positionMs, hint = null, fromRoom = false)
                self.busyId = null
                if (problem != null) Toast.makeText(context, problem, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

/** Long-press menu of a Continue watching card. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContinueSheet(
    entry: WatchEntry,
    onWatchlist: Boolean,
    onResume: () -> Unit,
    onDetails: () -> Unit,
    onToggleWatchlist: () -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassSheet(onDismissRequest = onDismiss) {
        Column(Modifier.navigationBarsPadding().padding(bottom = 8.dp)) {
            Row(Modifier.padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                AsyncImage(
                    model = entry.item.poster ?: entry.item.background,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.width(56.dp).height(84.dp).clip(MaterialTheme.shapes.medium).background(MaterialTheme.colorScheme.surfaceContainerHighest),
                )
                Column(Modifier.padding(start = 16.dp)) {
                    Text(entry.item.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(entry.episodeLabel, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            @Composable
            fun Action(icon: ImageVector, label: String, note: String? = null, onClick: () -> Unit) = ListItem(
                headlineContent = { Text(label) },
                supportingContent = note?.let { { Text(it) } },
                leadingContent = { Icon(icon, null) },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { onDismiss(); onClick() },
            )
            Action(Icons.Rounded.PlayArrow, "Resume", onClick = onResume)
            Action(Icons.Rounded.Info, "Details and episodes", onClick = onDetails)
            Action(
                if (onWatchlist) Icons.Rounded.BookmarkRemove else Icons.Rounded.BookmarkAdd,
                if (onWatchlist) "Remove from watchlist" else "Add to watchlist",
                onClick = onToggleWatchlist,
            )
            Action(Icons.Rounded.Close, "Remove from Continue watching", "Comes back if you watch it again", onClick = onRemove)
        }
    }
}
