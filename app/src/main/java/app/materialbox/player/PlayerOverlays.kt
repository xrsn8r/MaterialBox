@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.data.SkipSegment
import app.materialbox.data.model.EpisodeItem
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.launch

/** Skip opening/ending, with an X to hide it for this segment. */
@Composable
internal fun SkipButton(segment: SkipSegment?, visible: Boolean, large: Boolean, haze: HazeState, onSkip: () -> Unit, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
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
            GlassIconButton(haze, onClick = onDismiss, size = if (large) 40.dp else 32.dp) {
                Icon(Icons.Rounded.Close, "Hide skip button", tint = Color.White, modifier = Modifier.size(if (large) 20.dp else 16.dp))
            }
            Row(
                Modifier
                    .height(if (large) 48.dp else 32.dp)
                    .glass(haze, CircleShape)
                    .clickable(onClick = onSkip)
                    .padding(horizontal = if (large) 18.dp else 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (large) 24.dp else 18.dp))
                Text(label, color = Color.White, style = if (large) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** The mini-player's card: title, play/pause and close beside the picture, fading in as it shrinks. */
@Composable
internal fun BoxScope.MiniPlayerBar(
    request: PlaybackRequest,
    state: PlaybackState,
    /** 0 in the watch view, 1 when fully shrunk. */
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

/** Fullscreen episode overlay (swipe up on the video). Playback continues behind it. */
@Composable
internal fun BoxScope.EpisodeOverlay(
    motion: PlayerMotion,
    info: WatchInfo,
    currentVideoId: String,
    loadingVideoId: String?,
    onPlayEpisode: (EpisodeItem) -> Unit,
    onEpisodeActions: (EpisodeItem) -> Unit,
) {
    val r = motion.reveal.value
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = r }
            .background(Color.Black.copy(alpha = 0.45f))
            .pointerInput(Unit) { detectTapGestures { motion.closeOverlay() } }
    )
    info.details?.let { d ->
        var panelH by remember { mutableFloatStateOf(1f) }
        EpisodeOverlayPanel(
            details = d,
            currentVideoId = currentVideoId,
            loadingVideoId = loadingVideoId,
            progress = info.progress,
            onPlayEpisode = onPlayEpisode,
            onEpisodeActions = onEpisodeActions,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged { panelH = it.height.toFloat().coerceAtLeast(1f) }
                .graphicsLayer { translationY = (1f - r) * size.height; alpha = r }
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.2f to Color.Black.copy(alpha = 0.75f), 1f to Color.Black.copy(alpha = 0.92f)))
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = { motion.scope.launch { motion.reveal.animateTo(if (motion.reveal.value > 0.7f) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow)) } },
                        onDragCancel = { motion.scope.launch { motion.reveal.animateTo(1f) } },
                    ) { change, dy ->
                        change.consume()
                        motion.scope.launch { motion.reveal.snapTo((motion.reveal.value - dy / panelH).coerceIn(0f, 1f)) }
                    }
                }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(top = 40.dp, bottom = 16.dp),
        )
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
