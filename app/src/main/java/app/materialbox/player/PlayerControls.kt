@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.material.icons.rounded.CastConnected
import app.materialbox.ui.rememberOtherDevices
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.foundation.layout.height
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import android.view.Surface
import androidx.compose.ui.draw.blur
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import app.materialbox.ui.LocalAppContainer
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.semantics.Role

/** Frosted glass over the video (blurs what's underneath; tinted so it reads even when it can't blur). */
@Composable
internal fun Modifier.glass(haze: HazeState, shape: Shape): Modifier = this
    .clip(shape)
    .hazeBlur(HazeInput.Sources(haze), HazeMaterials.ultraThin(Color.Black))
    .border(1.dp, Color.White.copy(alpha = 0.14f), shape)

@Composable
internal fun GlassIconButton(
    haze: HazeState,
    onClick: () -> Unit,
    size: Dp = 48.dp,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.size(size).glass(haze, CircleShape).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides Color.White) { content() } }
}

@Composable
internal fun Controls(
    title: String,
    subtitle: String,
    engine: PlayerEngine,
    state: PlaybackState,
    speed: Float,
    sleepActive: Boolean,
    haze: HazeState,
    /** The smaller 16:9 player of the watch view. */
    compact: Boolean,
    onBack: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onOpen: (Sheet) -> Unit,
) {
    // Equal margins left and right (the larger of the two cutout insets) so the controls stay
    // centred over the video instead of shifting away from the camera side.
    val density = LocalDensity.current
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.safeDrawing
    val side = with(density) { maxOf(safe.getLeft(density, direction), safe.getRight(density, direction)).toDp() }

    Box(
        Modifier
            .fillMaxSize()
            // Shade only the top and bottom edges; the picture stays visible in the middle.
            .background(
                Brush.verticalGradient(
                    0f to Color.Black.copy(alpha = 0.55f),
                    0.28f to Color.Transparent,
                    0.62f to Color.Transparent,
                    1f to Color.Black.copy(alpha = 0.6f),
                )
            )
            .then(if (compact) Modifier else Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Vertical)).padding(horizontal = side))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 16.dp, vertical = if (compact) 6.dp else 12.dp).align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            GlassIconButton(haze, onBack, size = if (compact) 36.dp else 48.dp) {
                // Watch view: minimise to the mini-player. Fullscreen: back to the watch view.
                if (compact) Icon(Icons.Rounded.ExpandMore, "Minimise") else Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back")
            }
            // The watch view shows the title below the player instead.
            if (compact) Spacer(Modifier.weight(1f)) else Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            // One glass pill for the player switch and track pickers.
            Row(
                Modifier.height(if (compact) 36.dp else 48.dp).glass(haze, CircleShape).padding(horizontal = if (compact) 2.dp else 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.clip(CircleShape).clickable { onOpen(Sheet.ENGINE) }.padding(horizontal = if (compact) 8.dp else 12.dp, vertical = if (compact) 6.dp else 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(Icons.Rounded.SwapHoriz, null, tint = Color.White, modifier = Modifier.size(18.dp))
                    Text(engine.label, color = Color.White, style = if (compact) MaterialTheme.typography.labelMedium else MaterialTheme.typography.labelLarge)
                }
                Box(Modifier.width(1.dp).height(20.dp).background(Color.White.copy(alpha = 0.2f)))
                val pillButton = if (compact) Modifier.size(34.dp) else Modifier
                val pillIcon = if (compact) Modifier.size(19.dp) else Modifier
                IconButton(onClick = { onOpen(Sheet.AUDIO) }, modifier = pillButton) { Icon(Icons.Rounded.RecordVoiceOver, "Audio language", tint = Color.White, modifier = pillIcon) }
                IconButton(onClick = { onOpen(Sheet.SUBTITLES) }, modifier = pillButton) { Icon(Icons.Rounded.ClosedCaption, "Subtitles", tint = Color.White, modifier = pillIcon) }
                if (speed != 1f) {
                    Text(
                        speedLabel(speed),
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.clip(CircleShape).clickable { onOpen(Sheet.SPEED) }.padding(horizontal = 10.dp, vertical = 12.dp),
                    )
                } else {
                    IconButton(onClick = { onOpen(Sheet.SPEED) }, modifier = pillButton) { Icon(Icons.Rounded.Speed, "Playback speed", tint = Color.White, modifier = pillIcon) }
                }
                IconButton(onClick = { onOpen(Sheet.SLEEP) }, modifier = pillButton) {
                    Icon(
                        Icons.Rounded.Bedtime,
                        if (sleepActive) "Sleep timer on" else "Sleep timer",
                        tint = if (sleepActive) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = pillIcon,
                    )
                }
                val inRoom = LocalAppContainer.current.live.room.collectAsStateWithLifecycle().value != null
                IconButton(onClick = { onOpen(Sheet.TOGETHER) }, modifier = pillButton) {
                    Icon(
                        Icons.Rounded.Groups,
                        if (inRoom) "Watch Together (in a room)" else "Watch Together",
                        tint = if (inRoom) MaterialTheme.colorScheme.primary else Color.White,
                        modifier = pillIcon,
                    )
                }
                if (rememberOtherDevices().isNotEmpty()) {
                    IconButton(onClick = { onOpen(Sheet.PLAY_ON) }, modifier = pillButton) {
                        Icon(Icons.Rounded.CastConnected, "Switch device", tint = Color.White, modifier = pillIcon)
                    }
                }
            }
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (compact) 24.dp else 36.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(haze, { onSeekBy(-10_000) }, size = if (compact) 38.dp else 60.dp) {
                Icon(Icons.Rounded.Replay10, "Back 10 seconds", modifier = Modifier.size(if (compact) 20.dp else 30.dp))
            }
            GlassIconButton(haze, onTogglePlay, size = if (compact) 50.dp else 84.dp) {
                AnimatedContent(state.isPlaying, label = "playPause") { playing ->
                    Icon(
                        if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        if (playing) "Pause" else "Play",
                        modifier = Modifier.size(if (compact) 28.dp else 44.dp),
                    )
                }
            }
            GlassIconButton(haze, { onSeekBy(10_000) }, size = if (compact) 38.dp else 60.dp) {
                Icon(Icons.Rounded.Forward10, "Forward 10 seconds", modifier = Modifier.size(if (compact) 20.dp else 30.dp))
            }
        }

        Row(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .padding(horizontal = if (compact) 12.dp else 24.dp, vertical = if (compact) 2.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GlassSeekBar(
                positionMs = state.positionMs,
                durationMs = state.durationMs,
                haze = haze,
                onSeek = onSeek,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onToggleFullscreen) {
                Icon(
                    if (compact) Icons.Rounded.Fullscreen else Icons.Rounded.FullscreenExit,
                    if (compact) "Fullscreen" else "Exit fullscreen",
                    tint = Color.White,
                )
            }
        }
    }
}

/**
 * Apple Music-style scrubber: a thick frosted bar (blurring the picture under it) with a solid fill,
 * no thumb. It thickens while dragged; elapsed time sits left and time remaining right.
 */
@Composable
private fun GlassSeekBar(positionMs: Long, durationMs: Long, haze: HazeState, onSeek: (Long) -> Unit, modifier: Modifier = Modifier) {
    val duration = durationMs.coerceAtLeast(1)
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (dragging) dragFraction else (positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val barHeight by animateDpAsState(if (dragging) 16.dp else 10.dp, label = "seekHeight")
    val shownMs = (fraction * duration).toLong()

    Column(modifier) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(36.dp)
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
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.fillMaxWidth().height(barHeight).glass(haze, CircleShape)) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(fraction)
                        .background(Color.White.copy(alpha = if (dragging) 1f else 0.92f), CircleShape)
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 2.dp)) {
            val timeStyle = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum")
            Text(formatTime(shownMs), color = Color.White.copy(alpha = 0.85f), style = timeStyle)
            Spacer(Modifier.weight(1f))
            Text("-" + formatTime((durationMs - shownMs).coerceAtLeast(0)), color = Color.White.copy(alpha = 0.85f), style = timeStyle)
        }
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
            .background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.extraLarge)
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

internal const val UP_NEXT_COUNTDOWN_S = 10

@Composable
internal fun UpNextCard(
    episode: EpisodeItem?,
    label: String?,
    loading: Boolean,
    failed: Boolean,
    countdown: Int?,
    onPlay: () -> Unit,
    onDismiss: () -> Unit,
) {
    if (episode == null) return
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
        modifier = Modifier.width(320.dp),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
                    Text("Up next", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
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
                    else -> Button(onClick = onPlay, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text(if (countdown != null) "Play in $countdown" else "Play now")
                    }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    }
}
