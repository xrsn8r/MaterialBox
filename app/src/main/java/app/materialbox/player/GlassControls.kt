package app.materialbox.player

import kotlin.math.roundToInt
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.State
import app.materialbox.common.rememberTouch
import app.materialbox.common.rememberLiquidSource
import app.materialbox.common.liquidSource
import app.materialbox.common.liquid
import app.materialbox.common.bends
import app.materialbox.common.LiquidSource
import app.materialbox.common.Cut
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

/** Only the icon, on whatever it's in. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlainButton(icon: ImageVector, label: String, onClick: () -> Unit, size: Dp = 48.dp, iconSize: Dp = 25.dp, on: Boolean = false, busy: Boolean = false) = Box(
    Modifier.size(size).clip(CircleShape).background(if (on) Color.White else Color.Transparent).clickable(enabled = !busy, role = Role.Button, onClick = onClick), Alignment.Center,
) { if (busy) LoadingIndicator(Modifier.size(iconSize), color = Color.White) else Icon(icon, label, Modifier.size(iconSize), tint = if (on) Color.Black else Color.White) }

/** A lens over the video. Without a copy of the video to bend it's hardly a tint, with a bright rim. */
@Composable
private fun Lens(video: LiquidSource?, modifier: Modifier = Modifier, side: Dp = 2.dp, content: @Composable () -> Unit) {
    val touch = rememberTouch()
    val glass = if (video != null) Modifier.liquid(video, Cut.Clear, touch = touch) else Modifier.pane(CircleShape, Color.White.copy(alpha = 0.10f))
    Row(modifier.then(glass).padding(horizontal = side), verticalAlignment = Alignment.CenterVertically) { content() }
}

/** Skipping and play: one lens each. */
@Composable
private fun LensButton(video: LiquidSource?, icon: ImageVector, label: String, size: Dp, iconSize: Dp, onClick: () -> Unit) =
    Lens(video, side = 0.dp) { PlainButton(icon, label, onClick, size, iconSize) }

private val Shade = Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.3f to Color.Black.copy(alpha = 0.12f), 0.6f to Color.Black.copy(alpha = 0.12f), 1f to Color.Black.copy(alpha = 0.8f))

/** What the lenses look at: the copy of the video, exactly where the video is, with the same shade over it. It isn't on the screen itself. */
@Composable
private fun BehindGlass(source: LiquidSource, live: State<LivePicture?>) {
    var here by remember { mutableStateOf(Offset.Zero) }
    Box(Modifier.fillMaxSize().onGloballyPositioned { here = it.positionInWindow() }.liquidSource(source, hidden = true).drawBehind {
        live.value?.let { drawImage(it.image, dstOffset = IntOffset((it.place.left - here.x).roundToInt(), (it.place.top - here.y).roundToInt()), dstSize = IntSize(it.place.width(), it.place.height())) }
        drawRect(Shade)
    })
}

/** The controls in the Liquid glass style: play in the middle, everything else in the corners, and the line below what's playing. */
@Composable
internal fun GlassControls(
    live: State<LivePicture?>?,
    title: String, episode: String?, label: String, logo: @Composable () -> Unit, state: PlaybackState, moreOn: Boolean, onMinimise: () -> Unit, onTitle: () -> Unit,
    onEpisodes: (() -> Unit)?, onNext: (() -> Unit)?, findingNext: Boolean, onTogglePlay: () -> Unit, onSeek: (Long) -> Unit, onSeekBy: (Long) -> Unit, onOpen: (Sheet) -> Unit,
) {
    val source = rememberLiquidSource(); val seen by remember(live) { derivedStateOf { live?.value != null } }
    if (live != null && bends) BehindGlass(source, live)
    val video = source.takeIf { seen && bends }
    Box(
        Modifier.fillMaxSize()
            .background(Shade)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).padding(horizontal = videoSide()),
    ) {
        Lens(video, Modifier.align(Alignment.TopStart).padding(top = 14.dp)) { PlainButton(Icons.Rounded.ExpandMore, "Minimise", onMinimise, iconSize = 28.dp) }
        Lens(video, Modifier.align(Alignment.TopEnd).padding(top = 14.dp)) {
            PlainButton(Icons.Rounded.ClosedCaption, "Subtitles", { onOpen(Sheet.SUBTITLES) })
            PlainButton(Icons.Rounded.GraphicEq, "Audio language", { onOpen(Sheet.AUDIO) })
            PlainButton(Icons.Rounded.MoreHoriz, "More", { onOpen(Sheet.MORE) }, on = moreOn)
        }
        Row(Modifier.align(Alignment.Center), Arrangement.spacedBy(30.dp), Alignment.CenterVertically) {
            LensButton(video, Icons.Rounded.Replay10, "Back 10 seconds", 68.dp, 34.dp) { onSeekBy(-10_000) }
            LensButton(video, if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", 96.dp, 54.dp, onTogglePlay)
            LensButton(video, Icons.Rounded.Forward10, "Forward 10 seconds", 68.dp, 34.dp) { onSeekBy(10_000) }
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
                if (onEpisodes != null || onNext != null) Lens(video) {
                    if (onEpisodes != null) PlainButton(Icons.AutoMirrored.Rounded.FormatListBulleted, "Episodes", onEpisodes)
                    if (onNext != null) PlainButton(Icons.Rounded.SkipNext, "Next episode", onNext, iconSize = 29.dp, busy = findingNext)
                }
            }
            SeekLine(state.positionMs, state.durationMs, Color.White, onSeek, Modifier.padding(top = 2.dp))
        }
    }
}
