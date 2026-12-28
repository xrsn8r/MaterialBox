@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.State
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.SkipSegment

/** Skip opening/ending, with an X to hide it for this segment. */
@Composable
internal fun SkipButton(segment: SkipSegment?, visible: Boolean, frost: State<ImageBitmap?>?, onSkip: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    // Keeps its label while it fades out.
    var label by remember { mutableStateOf("Skip") }
    if (segment != null) label = segment.kind.label
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Not wanted this time: hide the button for this segment.
            Box(Modifier.size(40.dp).pane(CircleShape, frost).clickable(role = Role.Button, onClick = onDismiss), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Close, "Hide skip button", tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Row(
                Modifier
                    .height(48.dp)
                    .pane(CircleShape, frost)
                    .clickable(onClick = onSkip)
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
                Text(label, color = Color.White, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

/** The mini-player's card: title, play/pause and close beside the picture, fading in as it shrinks. */
@Composable
internal fun BoxScope.MiniPlayerBar(
    request: PlaybackRequest,
    state: PlaybackState,
    /** 0 in fullscreen, 1 when fully shrunk. */
    progress: Float,
    videoWidth: Dp,
    showClose: Boolean,
    onTogglePlay: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxSize()
            .padding(start = videoWidth + 12.dp, end = 4.dp)
            .graphicsLayer { alpha = ((progress - 0.5f) * 2f).coerceIn(0f, 1f) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(request.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
            if (request.episodeLabel.isNotBlank() && request.episodeLabel != "Movie") {
                Text(request.episodeLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        IconButton(onClick = onTogglePlay) {
            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", tint = MaterialTheme.colorScheme.onSurface)
        }
        // Beside the compact nav bar there's only room for play/pause (swipe it away to close).
        if (showClose) IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close player", tint = MaterialTheme.colorScheme.onSurface) }
    }
    val fraction = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(2.dp).graphicsLayer { alpha = progress }.background(MaterialTheme.colorScheme.primary))
}

/** What stays on the picture while the episodes are beside it: play and pause, and how far it is. Tap the picture to have it back full size. */
@Composable
internal fun BoxScope.SmallControls(state: PlaybackState, glow: Color, alpha: Float, onTogglePlay: () -> Unit, onSeek: (Long) -> Unit, onExpand: () -> Unit) {
    Box(
        Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }
            .background(Brush.verticalGradient(0.55f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.75f)))
            .clickable(null, null, onClickLabel = "Back to full screen", onClick = onExpand),
    )
    Row(
        Modifier.align(Alignment.BottomCenter).fillMaxWidth().graphicsLayer { this.alpha = alpha }.padding(start = 14.dp, end = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        VideoButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", onTogglePlay, main = true, size = 42.dp)
        SeekLine(state.positionMs, state.durationMs, glow, onSeek, Modifier.weight(1f))
    }
}

/** A short message at the top of the picture. */
@Composable
internal fun PlayerToast(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        color = Color.White,
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.large)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    )
}
