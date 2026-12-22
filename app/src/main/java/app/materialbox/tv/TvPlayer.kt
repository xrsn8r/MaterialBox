package app.materialbox.tv

import app.materialbox.player.rememberUpNext
import app.materialbox.player.rememberSkipState
import app.materialbox.player.currentState
import app.materialbox.player.UpNextRules
import app.materialbox.player.KeepProgress
import app.materialbox.player.ApplySavedTracks
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.foundation.layout.widthIn
import kotlinx.coroutines.flow.first
import androidx.compose.foundation.shape.CircleShape
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import app.materialbox.player.ExoController
import app.materialbox.player.LiveBridge
import app.materialbox.player.RoomBubbles
import app.materialbox.player.MpvController
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.TrackInfo
import app.materialbox.player.TrackMatcher
import app.materialbox.player.TrackType
import app.materialbox.player.VideoController
import app.materialbox.player.applySubtitleStyle
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import kotlin.math.abs

/**
 * Full-screen player for the remote. With the controls hidden: OK pauses or plays (or skips an
 * opening / starts Up Next when that button shows), left/right seek (hold to speed up), up/down
 * show the controls. Back hides the controls, then leaves.
 */
@Composable
fun TvPlayer(initial: PlaybackRequest, onExit: () -> Unit) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf(initial) }
    var toast by remember { mutableStateOf<String?>(null) }

    val controller: VideoController = remember(request) {
        when (request.engine) {
            PlayerEngine.EXOPLAYER -> ExoController(context, container.http, request)
            PlayerEngine.MPV -> runCatching { MpvController(context, request, container.playerPrefs.value, lowPower = true) }.getOrElse {
                toast = "mpv unavailable, using ExoPlayer"
                ExoController(context, container.http, request)
            }
        }
    }
    val state = controller.currentState()
    val activeEngine = if (controller is MpvController) PlayerEngine.MPV else PlayerEngine.EXOPLAYER

    // mpv sometimes can't play a file on the TV's hardware (it sits on the first frame at 0:00, often
    // with 4K HDR or Dolby Vision files). If nothing moves for 20 seconds, play it in ExoPlayer instead.
    // Only once the file has loaded, it isn't paused or buffering, and the clock hasn't moved at all for
    // 15 seconds; a slow start, a pause or a seek from the phone's remote doesn't count.
    LaunchedEffect(controller) {
        if (controller !is MpvController) return@LaunchedEffect
        val from = request.startPositionMs
        var still = 0
        var last = -1L
        var moved = false
        while (still < 15 && !moved) {
            delay(1_000)
            val s = controller.state.value
            if (s.error != null || s.ended) return@LaunchedEffect
            val ready = s.durationMs > 0 && s.isPlaying && !s.isBuffering
            when {
                !ready -> { still = 0; last = -1 }
                last >= 0 && abs(s.positionMs - last) > 300 -> moved = true
                else -> { still++; last = s.positionMs }
            }
        }
        if (!moved) {
            toast = "mpv couldn't play this here, switched to ExoPlayer"
            request = request.copy(engine = PlayerEngine.EXOPLAYER, startPositionMs = from)
        }
    }

    KeepProgress(controller, request)
    val view = LocalView.current
    DisposableEffect(Unit) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    ApplySavedTracks(controller, request)

    // Skip opening/ending and Up Next.
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)
    val skip = rememberSkipState(controller, request, state, skipMode) { toast = it }
    val activeSegment = skip.active(state.positionMs)
    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val upNext = rememberUpNext(request, state, skip.segments)
    // Played on OK, or by itself when the episode ends.
    fun playNext() { upNext.request?.let { request = it } }
    LaunchedEffect(state.ended) {
        if (!state.ended) return@LaunchedEffect
        if (upNext.episode == null || !UpNextRules.longEnough(state.durationMs)) onExit()
        else if (autoplay) {
            // Still looking for the next stream: wait for it briefly.
            if (withTimeoutOrNull(10_000) { upNext.find() } != null) playNext() else onExit()
        }
    }
    val showUpNext = upNext.request != null && upNext.visible(state, skip.segments)
    LiveBridge(
        controller = controller,
        request = request,
        skipLabel = activeSegment?.kind?.label,
        onSkip = { activeSegment?.let { controller.seekTo(it.endMs) } },
        onSwitch = { request = it },
        onStop = onExit,
        onToast = { toast = it },
    )

    // Controls.
    var controlsVisible by remember { mutableStateOf(true) }
    var interaction by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<TrackType?>(null) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }

    fun show() { controlsVisible = true; interaction++ }
    fun hide() { controlsVisible = false; panel = null; runCatching { rootFocus.requestFocus() } }

    LaunchedEffect(controlsVisible, interaction, state.isPlaying, panel) {
        if (controlsVisible && state.isPlaying && panel == null) {
            delay(5_000)
            hide()
        }
    }
    LaunchedEffect(controlsVisible) {
        delay(50)
        runCatching { if (controlsVisible) playFocus.requestFocus() else rootFocus.requestFocus() }
    }
    // Skip / Up Next buttons take focus when they appear with the controls hidden, so OK presses them.
    LaunchedEffect(activeSegment != null && skipMode == SkipMode.BUTTON, showUpNext) {
        if (!controlsVisible && (activeSegment != null || showUpNext)) runCatching { actionFocus.requestFocus() }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2_500); toast = null } }
    // Clears the seek preview a moment after the last press.
    LaunchedEffect(seekPreview) {
        val target = seekPreview ?: return@LaunchedEffect
        delay(700)
        controller.seekTo(target)
        delay(300)
        seekPreview = null
    }

    fun seekStep(forward: Boolean, repeat: Int) {
        val step = 10_000L * (1 + repeat / 4).coerceAtMost(6)
        val from = seekPreview ?: state.positionMs
        val to = (from + if (forward) step else -step).coerceIn(0, (state.durationMs - 1_000).coerceAtLeast(0))
        seekPreview = to
    }

    BackHandler {
        when {
            activeSegment != null && skipMode == SkipMode.BUTTON && panel == null && !controlsVisible -> {
                skip.dismiss(activeSegment); runCatching { rootFocus.requestFocus() }
            }
            panel != null -> { panel = null; runCatching { playFocus.requestFocus() } }
            controlsVisible -> hide()
            else -> onExit()
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { ev ->
                val native = ev.nativeKeyEvent
                when (ev.key) {
                    Key.MediaPlayPause -> { if (ev.type == KeyEventType.KeyDown) { controller.togglePlay(); show() }; return@onPreviewKeyEvent true }
                    Key.MediaPlay -> { if (ev.type == KeyEventType.KeyDown) controller.play(); return@onPreviewKeyEvent true }
                    Key.MediaPause -> { if (ev.type == KeyEventType.KeyDown) { controller.pause(); show() }; return@onPreviewKeyEvent true }
                    Key.MediaFastForward -> { if (ev.type == KeyEventType.KeyDown) seekStep(true, native.repeatCount); return@onPreviewKeyEvent true }
                    Key.MediaRewind -> { if (ev.type == KeyEventType.KeyDown) seekStep(false, native.repeatCount); return@onPreviewKeyEvent true }
                    Key.MediaNext -> { if (ev.type == KeyEventType.KeyDown) playNext(); return@onPreviewKeyEvent true }
                }
                if (controlsVisible) {
                    if (ev.type == KeyEventType.KeyDown) interaction++
                    return@onPreviewKeyEvent false
                }
                // Controls hidden: the action button (skip / up next) handles OK itself.
                if ((activeSegment != null && skipMode == SkipMode.BUTTON) || showUpNext) {
                    if (ev.key == Key.DirectionCenter || ev.key == Key.Enter) return@onPreviewKeyEvent false
                }
                // Left/right move between Skip and its dismiss X while the skip button shows.
                if (activeSegment != null && skipMode == SkipMode.BUTTON && !showUpNext &&
                    (ev.key == Key.DirectionLeft || ev.key == Key.DirectionRight)
                ) return@onPreviewKeyEvent false
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent ev.key in hiddenKeys
                when (ev.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> { controller.togglePlay(); show(); true }
                    Key.DirectionLeft -> { seekStep(false, native.repeatCount); true }
                    Key.DirectionRight -> { seekStep(true, native.repeatCount); true }
                    Key.DirectionUp, Key.DirectionDown -> { show(); true }
                    else -> false
                }
            },
    ) {
        TvVideoSurface(controller)

        if (state.isBuffering && !state.ended && state.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = Color.White)
        }
        state.error?.let {
            Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(16.dp)).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Playback failed", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 3)
            }
        }

        // Seek preview while the controls are hidden.
        AnimatedVisibility(seekPreview != null && !controlsVisible, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            SeekBar(seekPreview ?: state.positionMs, state.durationMs, Modifier.padding(horizontal = TvSideMargin, vertical = TvTopMargin + 8.dp), focused = false)
        }

        AnimatedVisibility(controlsVisible, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                request = request,
                position = seekPreview ?: state.positionMs,
                duration = state.durationMs,
                playing = state.isPlaying,
                engine = activeEngine,
                hasNext = upNext.episode != null,
                playFocus = playFocus,
                onToggle = { controller.togglePlay(); interaction++ },
                onSeekBy = { d -> seekStep(d > 0, 0) },
                onTracks = { panel = it },
                onNext = {
                    if (upNext.request != null) playNext() else scope.launch {
                        toast = "Finding the next episode…"
                        if (upNext.find() != null) playNext() else toast = "No stream found for the next episode"
                    }
                },
                onSwitchEngine = {
                    val other = if (activeEngine == PlayerEngine.MPV) PlayerEngine.EXOPLAYER else PlayerEngine.MPV
                    request = request.copy(engine = other, startPositionMs = controller.state.value.positionMs)
                    toast = "Switched to ${other.label}"
                },
            )
        }

        // Skip opening / Up next, bottom right.
        val action: Pair<String, () -> Unit>? = when {
            showUpNext -> "Up next · ${upNext.request!!.episodeLabel}" to { playNext() }
            activeSegment != null && skipMode == SkipMode.BUTTON -> activeSegment.kind.label to {
                controller.seekTo(activeSegment.endMs)
                if (!controlsVisible) runCatching { rootFocus.requestFocus() }
            }
            else -> null
        }
        if (action != null && panel == null) {
            Box(Modifier.align(Alignment.BottomEnd).padding(end = TvSideMargin, bottom = if (controlsVisible) 150.dp else TvTopMargin + 20.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (!showUpNext && activeSegment != null) {
                        // Dismiss: hides this skip button for the rest of the segment.
                        Box(
                            Modifier.size(48.dp)
                                .tvFocus(shape = CircleShape, onClick = {
                                    skip.dismiss(activeSegment)
                                    runCatching { if (controlsVisible) playFocus.requestFocus() else rootFocus.requestFocus() }
                                })
                                .background(Color.Black.copy(alpha = 0.6f)),
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = Color.White) }
                    }
                    TvButton(action.first, if (showUpNext) Icons.Rounded.SkipNext else Icons.AutoMirrored.Rounded.ArrowForward, primary = true,
                        modifier = Modifier.focusRequester(actionFocus)) { action.second() }
                }
            }
        }

        panel?.let { type ->
            TrackPanel(
                type = type,
                tracks = remember(type, panel) { controller.tracks(type) },
                onPick = { track ->
                    controller.selectTrack(type, track?.id)
                    container.appScope.launch { container.settings.rememberTrack(request.item.id, type, TrackMatcher.choiceFor(track)) }
                    panel = null
                    interaction++
                },
            )
        }

        RoomBubbles(Modifier.align(Alignment.CenterEnd).padding(end = 32.dp).widthIn(max = 320.dp))
        toast?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = TvTopMargin + 8.dp)
                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(50)).padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
}

private val hiddenKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)

/** SurfaceView for both engines: the cheapest path, and the one that lets the TV's hardware compose video. */
@OptIn(UnstableApi::class)
@Composable
private fun TvVideoSurface(controller: VideoController) {
    val prefs = LocalAppContainer.current.playerPrefs
    // Read once per player: changing it mid-playback would rebuild the video view.
    val style = remember(controller) { prefs.value.subtitleStyle }
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    isFocusable = false
                    player = controller.player
                    subtitleView?.let { applySubtitleStyle(it, style) }
                }
            },
            update = { it.player = controller.player },
            modifier = Modifier.fillMaxSize(),
        )
        is MpvController -> AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    isFocusable = false
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.attachSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                            controller.surfaceSizeChanged(width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.detachSurface()
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

@Composable
internal fun Controls(
    request: PlaybackRequest,
    position: Long,
    duration: Long,
    playing: Boolean,
    engine: PlayerEngine,
    hasNext: Boolean,
    playFocus: FocusRequester,
    onToggle: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onTracks: (TrackType) -> Unit,
    onNext: () -> Unit,
    onSwitchEngine: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.7f), 0.25f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f),
        )))
        Column(Modifier.align(Alignment.TopStart).padding(start = TvSideMargin, top = TvTopMargin + 8.dp)) {
            Text(request.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = request.episode?.title?.takeIf { request.details?.movie == null }
            Text(listOfNotNull(request.episodeLabel.takeIf { it != "Movie" }, ep).joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = TvSideMargin, vertical = TvTopMargin)) {
            var barFocused by remember { mutableStateOf(false) }
            SeekBar(
                position, duration,
                Modifier
                    .onFocusChanged { barFocused = it.isFocused }
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> { onSeekBy(-10_000); true }
                            Key.DirectionRight -> { onSeekBy(10_000); true }
                            Key.DirectionCenter, Key.Enter -> { onToggle(); true }
                            else -> false
                        }
                    }
                    .focusable(),
                focused = barFocused,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundControl(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.focusRequester(playFocus), onToggle)
                RoundControl(Icons.Rounded.Replay10, "Back 10 seconds") { onSeekBy(-10_000) }
                RoundControl(Icons.Rounded.Forward10, "Forward 10 seconds") { onSeekBy(10_000) }
                Spacer(Modifier.width(12.dp))
                TvButton("Audio", Icons.Rounded.RecordVoiceOver) { onTracks(TrackType.AUDIO) }
                TvButton("Subtitles", Icons.Rounded.ClosedCaption) { onTracks(TrackType.SUBTITLE) }
                if (hasNext) TvButton("Next episode", Icons.Rounded.SkipNext, onClick = onNext)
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
            .tvFocus(RoundedCornerShape(50), scale = 1.08f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f), RoundedCornerShape(50)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(28.dp))
    }
}

@Composable
private fun SeekBar(position: Long, duration: Long, modifier: Modifier = Modifier, focused: Boolean) {
    val progress = if (duration > 0) position.toFloat() / duration else 0f
    Column(modifier.fillMaxWidth()) {
        Box(
            Modifier.fillMaxWidth().height(if (focused) 10.dp else 6.dp)
                .then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(50)) else Modifier)
                .background(Color.White.copy(alpha = 0.25f), RoundedCornerShape(50)),
        ) {
            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).fillMaxHeight().background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50)))
        }
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            Text(formatTime(position), color = Color.White, style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.weight(1f))
            Text("−" + formatTime((duration - position).coerceAtLeast(0)), color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.labelLarge)
        }
    }
}

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun TrackPanel(type: TrackType, tracks: List<TrackInfo>, onPick: (TrackInfo?) -> Unit) {
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); runCatching { first.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0.5f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.9f)))) {
        Column(Modifier.align(Alignment.CenterEnd).width(380.dp).fillMaxHeight().padding(top = TvTopMargin, end = TvSideMargin, bottom = TvTopMargin)) {
            Text(if (type == TrackType.AUDIO) "Audio" else "Subtitles", style = MaterialTheme.typography.titleLarge, color = Color.White)
            Spacer(Modifier.height(12.dp))
            val rows: List<TrackInfo?> = (if (type == TrackType.SUBTITLE) listOf(null) else emptyList<TrackInfo?>()) + tracks
            if (tracks.isEmpty() && type == TrackType.AUDIO) Text("No other audio tracks", color = Color.White.copy(alpha = 0.7f))
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(4.dp)) {
                items(rows.size) { i ->
                    val t = rows[i]
                    val selected = t?.selected ?: tracks.none { it.selected }
                    var focused by remember { mutableStateOf(false) }
                    Text(
                        (if (selected) "✓  " else "    ") + (t?.label ?: "Off"),
                        color = if (focused) Color.Black else Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                            .then(if (i == 0) Modifier.focusRequester(first) else Modifier)
                            .tvFocus(RoundedCornerShape(12.dp), scale = 1.02f, onFocus = { focused = it }) { onPick(t) }
                            .background(if (focused) Color.White else Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
