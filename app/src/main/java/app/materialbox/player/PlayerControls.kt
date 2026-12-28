@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import kotlin.math.roundToInt
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.State
import app.materialbox.ui.clock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.foundation.layout.height
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import app.materialbox.data.model.EpisodeItem
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.materialbox.data.PlayerEngine
import androidx.compose.ui.semantics.Role

/** A dark pane over the video: see-through black, or [frost] where there's a blurred copy of the picture for it. */
@Composable
internal fun Modifier.pane(shape: Shape, frost: State<ImageBitmap?>? = null): Modifier {
    var at by remember { mutableStateOf(Offset.Zero) }
    var screen by remember { mutableStateOf(Size.Zero) }
    return onGloballyPositioned { c ->
        if (frost == null) return@onGloballyPositioned
        at = c.positionInRoot(); screen = c.findRootCoordinates().size.toSize()
    }.clip(shape).drawBehind {
        val copy = frost?.value
        if (copy == null) drawRect(Color.Black.copy(alpha = 0.5f)) else {
            drawImage(copy, dstOffset = IntOffset(-at.x.roundToInt(), -at.y.roundToInt()), dstSize = IntSize(screen.width.roundToInt(), screen.height.roundToInt()), filterQuality = FilterQuality.High)
            drawRect(Color.Black.copy(alpha = 0.42f))
        }
    }
}

/** A round button on the video. The one that matters is white. */
@Composable
internal fun VideoButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    main: Boolean = false,
    on: Boolean = false,
    busy: Boolean = false,
    size: Dp = 52.dp,
) {
    val lit = main || on
    Box(
        modifier.size(size).clip(CircleShape).background(if (lit) Color.White else Color.White.copy(alpha = 0.16f)).clickable(enabled = !busy, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) @OptIn(ExperimentalMaterial3ExpressiveApi::class) LoadingIndicator(Modifier.size(size * 0.6f), color = Color.White)
        else Icon(icon, label, Modifier.size(size * if (main) 0.58f else 0.46f), tint = if (lit) Color.Black else Color.White)
    }
}

/**
 * The controls, as on the TV: what's playing at the bottom left, one fine line in the show's colour, and one row of buttons.
 * The picture stays clear above them.
 */
@Composable
internal fun Controls(
    title: String,
    episode: String?,
    label: String,
    logo: @Composable () -> Unit,
    state: PlaybackState,
    glow: Color,
    /** Something in "More" is on: another speed, a sleep timer or a room. */
    moreOn: Boolean,
    /** Shrinks to the mini-player. */
    onMinimise: () -> Unit,
    /** Opens the title's own page. */
    onTitle: () -> Unit,
    /** Null for films. */
    onEpisodes: (() -> Unit)?,
    /** Null when there is no next episode. */
    onNext: (() -> Unit)?,
    /** Looking for a stream for the next episode. */
    findingNext: Boolean,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onOpen: (Sheet) -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            // Shade only where the controls are.
            .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.25f to Color.Transparent, 0.4f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical)).padding(horizontal = videoSide())
    ) {
        VideoButton(Icons.Rounded.ExpandMore, "Minimise", onMinimise, Modifier.padding(top = 14.dp), size = 46.dp)
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = 16.dp)) {
            Column(
                Modifier.clip(RoundedCornerShape(16.dp)).clickable(onClickLabel = "Open its page", role = Role.Button, onClick = onTitle)
                    .semantics { contentDescription = title }.padding(vertical = 4.dp),
            ) {
                logo()
                if (episode != null) Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(episode, color = Color.White, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(label, color = Color.White.copy(alpha = 0.65f), style = MaterialTheme.typography.bodyLarge, maxLines = 1, modifier = Modifier.padding(start = 14.dp))
                }
            }
            SeekLine(state.positionMs, state.durationMs, glow, onSeek, Modifier.padding(vertical = 4.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                VideoButton(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", onTogglePlay, main = true)
                VideoButton(Icons.Rounded.Replay10, "Back 10 seconds", { onSeekBy(-10_000) })
                VideoButton(Icons.Rounded.Forward10, "Forward 10 seconds", { onSeekBy(10_000) })
                if (onNext != null) VideoButton(Icons.Rounded.SkipNext, "Next episode", onNext, busy = findingNext)
                Spacer(Modifier.weight(1f))
                VideoButton(Icons.Rounded.ClosedCaption, "Subtitles", { onOpen(Sheet.SUBTITLES) })
                VideoButton(Icons.Rounded.GraphicEq, "Audio language", { onOpen(Sheet.AUDIO) })
                if (onEpisodes != null) VideoButton(Icons.AutoMirrored.Rounded.FormatListBulleted, "Episodes", onEpisodes)
                VideoButton(Icons.Rounded.MoreHoriz, "More", { onOpen(Sheet.MORE) }, on = moreOn)
            }
        }
    }
}

/** The same margin on both sides, clear of the camera, so everything stays centred over the video. */
@Composable
internal fun videoSide(): Dp {
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing
    return with(density) { maxOf(safe.getLeft(density, direction), safe.getRight(density, direction)).toDp() }.coerceAtLeast(28.dp)
}

/** A fine line with the time on either side. It thickens under the finger, and the video moves once you let go. */
@Composable
internal fun SeekLine(positionMs: Long, durationMs: Long, glow: Color, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val duration = durationMs.coerceAtLeast(1)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction else (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val thick by animateDpAsState(if (dragging) 9.dp else 5.dp, label = "line")
    val shownMs = (fraction * duration).toLong()
    val times = MaterialTheme.typography.labelLarge.clock()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(formatTime(shownMs), color = Color.White.copy(alpha = 0.8f), style = times)
        Spacer(
            Modifier.weight(1f).height(40.dp)
                .pointerInput(duration) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        dragging = true
                        dragFraction = (down.position.x / size.width).coerceIn(0f, 1f)
                        horizontalDrag(down.id) { change ->
                            dragFraction = (change.position.x / size.width).coerceIn(0f, 1f)
                            change.consume()
                        }
                        onSeek((dragFraction * duration).toLong())
                        dragging = false
                    }
                }
                .drawBehind {
                    val h = thick.toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h / 2)
                    drawRoundRect(Color.White.copy(alpha = 0.26f), Offset(0f, y), Size(size.width, h), r)
                    drawRoundRect(glow, Offset(0f, y), Size(size.width * fraction, h), r)
                    drawCircle(Color.White, h * 1.6f, Offset((size.width * fraction).coerceIn(h * 1.6f, size.width - h * 1.6f), size.height / 2))
                },
        )
        Text("-" + formatTime((durationMs - shownMs).coerceAtLeast(0)), color = Color.White.copy(alpha = 0.8f), style = times)
    }
}

@Composable
internal fun ErrorPanel(
    message: String,
    otherEngine: PlayerEngine,
    onSwitch: (PlayerEngine) -> Unit,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .padding(24.dp)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.large)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("This stream didn't play", style = MaterialTheme.typography.titleLarge)
        Text(message, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(onClick = onRetry) { Text("Try again") }
            OutlinedButton(onClick = { onSwitch(otherEngine) }) { Text("Use ${otherEngine.label}") }
            OutlinedButton(onClick = onExit) { Text("Choose another stream") }
        }
    }
}

internal fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** Offers the next episode from the credits on. Glass, tinted enough to read over a bright picture. */
@Composable
internal fun UpNextCard(
    frost: State<ImageBitmap?>?,
    episode: EpisodeItem?,
    label: String?,
    loading: Boolean,
    failed: Boolean,
    countdown: Int?,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (episode == null) return
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Column(Modifier.width(320.dp).pane(MaterialTheme.shapes.large, frost).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                episode.thumbnail?.let {
                    AsyncImage(
                        model = it,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.width(96.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text("Up next", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(alpha = 0.7f))
                    Text(label.orEmpty(), style = MaterialTheme.typography.labelLarge)
                    Text(episode.title, style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                when {
                    failed -> Text(
                        "No stream found for the next episode",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    loading -> Text("Finding a stream…", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    else -> Button(onClick = onPlay, modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(Color.White, Color.Black)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (countdown != null) "Play in $countdown" else "Play now")
                    }
                }
                TextButton(onClick = onDismiss, colors = ButtonDefaults.textButtonColors(contentColor = Color.White)) { Text("Cancel") }
            }
        }
    }
}
