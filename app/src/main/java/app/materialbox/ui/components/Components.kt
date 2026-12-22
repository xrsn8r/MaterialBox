package app.materialbox.ui.components

import androidx.compose.animation.core.animateFloat
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.background
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.Icons
import app.materialbox.ui.sharedArtwork
import app.materialbox.ui.SharedOrigin
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import coil3.compose.AsyncImage
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import app.materialbox.data.Failure

/** Loading / error / content for screens backed by one request. */
sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Error(val message: String, val title: String = "Something went wrong", val offline: Boolean = false) : UiState<Nothing>
    data class Ready<T>(val data: T) : UiState<T>
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        LoadingIndicator(Modifier.size(56.dp))
    }
}

@Composable
fun ErrorBox(
    message: String,
    onRetry: (() -> Unit)?,
    modifier: Modifier = Modifier,
    title: String = "Something went wrong",
    offline: Boolean = false,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(
            if (offline) Icons.Rounded.CloudOff else Icons.Rounded.ErrorOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(48.dp),
        )
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(message, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        if (onRetry != null) Button(onClick = onRetry) { Text("Try again") }
    }
}

/** [ErrorBox] for a failed [UiState]. */
@Composable
fun ErrorBox(error: UiState.Error, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) =
    ErrorBox(error.message, onRetry, modifier, error.title, error.offline)

fun Failure.toUi() = UiState.Error(message, title, offline)

@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    width: Dp = 120.dp,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    /** The row it's in, so only the tapped copy of a title animates into its details page. */
    rowKey: String? = null,
) {
    val token = "$rowKey|${item.id}"
    Column(
        modifier.width(width).combinedClickable(
            onClick = { SharedOrigin.tapped(rowKey, item.id); onClick() },
            onLongClick = onLongClick,
        )
    ) {
        Card(
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.sharedArtwork(item.id, active = SharedOrigin.token == token),
        ) {
            AsyncImage(
                model = item.poster,
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(MaterialTheme.shapes.large),
            )
        }
        Text(
            item.title,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 6.dp, start = 2.dp, end = 2.dp),
        )
    }
}

@Composable
fun MediaRow(row: HomeRow, onOpen: (MediaItem) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(
            row.title,
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(row.items, key = { it.id }) { item ->
                PosterCard(item, onClick = { onOpen(item) }, rowKey = row.key)
            }
        }
    }
}

/** A friendly empty screen: an icon in a soft circle, a title and a short explanation. */
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(88.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.size(40.dp))
        }
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Text(
            message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        action?.invoke()
    }
}

/** A softly pulsing placeholder block for content that's still loading. */
@Composable
fun Placeholder(modifier: Modifier = Modifier, shape: Shape = MaterialTheme.shapes.medium) {
    val pulse = rememberInfiniteTransition(label = "placeholder")
    val alpha by pulse.animateFloat(
        initialValue = 0.45f,
        targetValue = 0.9f,
        animationSpec = infiniteRepeatable(
            tween(900),
            RepeatMode.Reverse,
        ),
        label = "alpha",
    )
    Box(modifier.graphicsLayer { this.alpha = alpha }.background(MaterialTheme.colorScheme.surfaceContainerHighest, shape))
}

/** Rows of poster placeholders, for Home and search while they load. */
@Composable
fun PosterRowsPlaceholder(modifier: Modifier = Modifier, rows: Int = 3, posterWidth: Dp = 120.dp) {
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
        repeat(rows) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Placeholder(Modifier.padding(start = 16.dp).width(140.dp).height(20.dp), MaterialTheme.shapes.small)
                Row(
                    Modifier.padding(start = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    repeat(4) { Placeholder(Modifier.width(posterWidth).height(posterWidth * 1.5f)) }
                }
            }
        }
    }
}
