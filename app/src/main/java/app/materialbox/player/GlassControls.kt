package app.materialbox.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.materialbox.common.pane

/** Only the icon, with nothing around it. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlainButton(icon: ImageVector, label: String, onClick: () -> Unit, size: Dp = 48.dp, iconSize: Dp = 25.dp, on: Boolean = false, busy: Boolean = false) = Box(
    Modifier.size(size).clip(CircleShape).background(if (on) Color.White else Color.Transparent).clickable(enabled = !busy, role = Role.Button, onClick = onClick), Alignment.Center,
) { if (busy) LoadingIndicator(Modifier.size(iconSize), color = Color.White) else Icon(icon, label, Modifier.size(iconSize), tint = if (on) Color.Black else Color.White) }

/** Video goes straight to the screen, where no lens can reach it. So this is as clear as it gets: hardly a tint, and a bright rim. */
@Composable
private fun Capsule(modifier: Modifier = Modifier, content: @Composable () -> Unit) =
    Row(modifier.pane(CircleShape, Color.White.copy(alpha = 0.10f)).padding(horizontal = 2.dp), verticalAlignment = Alignment.CenterVertically) { content() }

/** The controls in the Liquid glass style: play in the middle, everything else in the corners, and the line below what's playing. */
@Composable
internal fun GlassControls(
    title: String, episode: String?, label: String, logo: @Composable () -> Unit, state: PlaybackState, moreOn: Boolean, onMinimise: () -> Unit, onTitle: () -> Unit,
    onEpisodes: (() -> Unit)?, onNext: (() -> Unit)?, findingNext: Boolean, onTogglePlay: () -> Unit, onSeek: (Long) -> Unit, onSeekBy: (Long) -> Unit, onOpen: (Sheet) -> Unit,
) {
    Box(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.3f to Color.Black.copy(alpha = 0.12f), 0.6f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black.copy(alpha = 0.8f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).padding(horizontal = videoSide()),
    ) {
        Capsule(Modifier.align(Alignment.TopStart).padding(top = 14.dp)) { PlainButton(Icons.Rounded.ExpandMore, "Minimise", onMinimise, iconSize = 28.dp) }
        Capsule(Modifier.align(Alignment.TopEnd).padding(top = 14.dp)) {
            PlainButton(Icons.Rounded.ClosedCaption, "Subtitles", { onOpen(Sheet.SUBTITLES) })
            PlainButton(Icons.Rounded.GraphicEq, "Audio language", { onOpen(Sheet.AUDIO) })
            PlainButton(Icons.Rounded.MoreHoriz, "More", { onOpen(Sheet.MORE) }, on = moreOn)
        }
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(44.dp), Alignment.CenterVertically) {
            PlainButton(Icons.Rounded.Replay10, "Back 10 seconds", { onSeekBy(-10_000) }, 68.dp, 42.dp)
            PlainButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", onTogglePlay, 84.dp, 66.dp)
            PlainButton(Icons.Rounded.Forward10, "Forward 10 seconds", { onSeekBy(10_000) }, 68.dp, 42.dp)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Box(Modifier.weight(1f)) {
                    Column(Modifier.clip(RoundedCornerShape(14.dp)).clickable(onClickLabel = "Open its page", role = Role.Button, onClick = onTitle).semantics { contentDescription = title }.padding(vertical = 4.dp)) {
                        logo()
                        if (episode != null) Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(episode, Modifier.weight(1f, fill = false), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(label, Modifier.padding(start = 12.dp), color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        }
                    }
                }
                if (onEpisodes != null || onNext != null) Capsule {
                    if (onEpisodes != null) PlainButton(Icons.AutoMirrored.Rounded.FormatListBulleted, "Episodes", onEpisodes)
                    if (onNext != null) PlainButton(Icons.Rounded.SkipNext, "Next episode", onNext, iconSize = 29.dp, busy = findingNext)
                }
            }
            SeekLine(state.positionMs, state.durationMs, Color.White, onSeek, Modifier.padding(top = 2.dp))
        }
    }
}
