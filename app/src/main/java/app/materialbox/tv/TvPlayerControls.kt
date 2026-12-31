package app.materialbox.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipSegment
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.engine

@Composable
internal fun Controls(
    request: PlaybackRequest,
    position: Long,
    seek: TvSeek? = null,
    segments: List<SkipSegment> = emptyList(),
    duration: Long,
    playing: Boolean,
    engine: PlayerEngine,
    hasNext: Boolean,
    playFocus: FocusRequester,
    menuFocus: FocusRequester = remember { FocusRequester() },
    onToggle: () -> Unit,
    /** Forward or back, and how long the button has been held. */
    onSeek: (Boolean, Int) -> Unit,
    /** Jumps now if a seek is waiting; false when there's none. */
    onCommit: () -> Boolean = { false },
    onMenu: () -> Unit,
    onNext: () -> Unit,
    onSwitchEngine: () -> Unit,
    streamsFocus: FocusRequester = remember { FocusRequester() },
    /** Opens the other streams; null when they can't be looked up. */
    onStreams: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.7f), 0.25f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f),
        )))
        Column(Modifier.align(Alignment.TopStart).padding(start = TvSideMargin, top = TvTopMargin + 8.dp)) {
            Text(request.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = request.episode?.title?.takeIf { request.details?.movie == null }
            Text(listOfNotNull(request.episodeLabel.takeIf { it != "Movie" }, ep).joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = TvSideMargin, vertical = TvTopMargin)) {
            var barFocused by remember { mutableStateOf(false) }
            SeekBar(
                position, duration, seek, segments,
                Modifier
                    .onFocusChanged { barFocused = it.isFocused }
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> { onSeek(false, ev.nativeKeyEvent.repeatCount); true }
                            Key.DirectionRight -> { onSeek(true, ev.nativeKeyEvent.repeatCount); true }
                            Key.DirectionCenter, Key.Enter -> { if (!onCommit()) onToggle(); true }
                            else -> false
                        }
                    }
                    .focusable(),
                focused = barFocused,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundControl(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.focusRequester(playFocus), onToggle)
                RoundControl(Icons.Rounded.Replay10, "Back 10 seconds") { onSeek(false, 0) }
                RoundControl(Icons.Rounded.Forward10, "Forward 10 seconds") { onSeek(true, 0) }
                Spacer(Modifier.width(12.dp))
                TvButton("Audio & subtitles", Icons.Rounded.ClosedCaption, modifier = Modifier.focusRequester(menuFocus), onClick = onMenu)
                if (hasNext) TvButton("Next episode", Icons.Rounded.SkipNext, onClick = onNext)
                if (onStreams != null) TvButton("Streams", Icons.Rounded.Layers, modifier = Modifier.focusRequester(streamsFocus), onClick = onStreams)
                TvButton(engine.label, Icons.Rounded.SwapHoriz, onClick = onSwitchEngine)
            }
        }
    }
}

@Composable
private fun RoundControl(icon: ImageVector, description: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(52.dp)
            .tvFocus(CircleShape, scale = 1.08f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(28.dp))
    }
}
