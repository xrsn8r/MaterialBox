package app.materialbox.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.util.Rational
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Audiotrack
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.materialbox.data.PlayerEngine
import app.materialbox.data.WatchEntry
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * Full-screen player. The engine comes from the request (mpv for anime by default),
 * and can be switched here if a stream doesn't play.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerScreen(onExit: () -> Unit) {
    val initial = PlaybackHandoff.current
    if (initial == null) {
        // Process was recreated and the in-memory request is gone; go back rather than show a blank player.
        LaunchedEffect(Unit) { onExit() }
        return
    }
    var request by remember { mutableStateOf(initial) }
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val container = LocalAppContainer.current

    var toast by remember { mutableStateOf<String?>(null) }
    val controller: VideoController = remember(request) {
        when (request.engine) {
            PlayerEngine.EXOPLAYER -> ExoController(context, container.http, request)
            // If libmpv can't initialise on this device, fall back instead of crashing.
            PlayerEngine.MPV -> runCatching { MpvController(context, request) }.getOrElse {
                toast = "mpv unavailable, using ExoPlayer"
                ExoController(context, container.http, request)
            }
        }
    }
    val state by controller.state.collectAsStateWithLifecycle()

    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableIntStateOf(0) }

    fun saveProgress() {
        val s = controller.state.value
        if (s.durationMs <= 0) return
        val entry = WatchEntry(
            item = request.item,
            videoId = request.videoId,
            episodeLabel = request.episodeLabel,
            positionMs = s.positionMs,
            durationMs = s.durationMs,
            updatedAt = System.currentTimeMillis(),
        )
        container.appScope.launch { container.library.record(entry) }
    }

    // Window: landscape, immersive, screen on, auto picture-in-picture (Android 12+).
    DisposableEffect(Unit) {
        val window = activity.window
        val previousOrientation = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        insets.hide(WindowInsetsCompat.Type.systemBars())
        activity.setPictureInPictureParams(
            PictureInPictureParams.Builder()
                .setAspectRatio(Rational(16, 9))
                .setAutoEnterEnabled(true)
                .setSeamlessResizeEnabled(true)
                .build()
        )
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(pipListener)
            activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
            insets.show(WindowInsetsCompat.Type.systemBars())
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            activity.requestedOrientation = previousOrientation
        }
    }

    DisposableEffect(controller) {
        onDispose {
            saveProgress()
            controller.release()
        }
    }

    // Periodic progress save so a crash or kill doesn't lose the resume point.
    LaunchedEffect(controller) {
        while (true) {
            delay(10_000)
            saveProgress()
        }
    }

    // Auto-hide controls 4 s after the last interaction while playing.
    LaunchedEffect(controlsVisible, lastInteraction, state.isPlaying) {
        if (controlsVisible && state.isPlaying) {
            delay(4_000)
            controlsVisible = false
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2_000)
            toast = null
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(controller) {
                detectTapGestures(
                    onTap = { controlsVisible = !controlsVisible; lastInteraction++ },
                    onDoubleTap = { offset ->
                        val forward = offset.x > size.width / 2
                        controller.seekBy(if (forward) 10_000 else -10_000)
                        toast = if (forward) "+10 s" else "−10 s"
                    },
                )
            }
    ) {
        VideoSurface(controller)

        if (state.isBuffering && state.error == null) {
            LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
        }

        state.error?.let { error ->
            ErrorPanel(
                message = error,
                otherEngine = if (request.engine == PlayerEngine.MPV) PlayerEngine.EXOPLAYER else PlayerEngine.MPV,
                onSwitch = { engine ->
                    request = request.copy(engine = engine, startPositionMs = state.positionMs)
                },
                onExit = onExit,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        toast?.let {
            Text(
                it,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 48.dp)
                    .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.large)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = controlsVisible && !inPip && state.error == null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize(),
        ) {
            Controls(
                title = request.title,
                subtitle = request.episodeLabel,
                engine = controller.engineName,
                state = state,
                onBack = onExit,
                onTogglePlay = { controller.togglePlay(); lastInteraction++ },
                onSeek = { controller.seekTo(it); lastInteraction++ },
                onSeekBy = { controller.seekBy(it); lastInteraction++ },
                onSubtitles = { toast = controller.cycleSubtitles(); lastInteraction++ },
                onAudio = { toast = controller.cycleAudio(); lastInteraction++ },
            )
        }
    }
}

@Composable
private fun VideoSurface(controller: VideoController) {
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = controller.player
                }
            },
            update = { it.player = controller.player },
            modifier = Modifier.fillMaxSize(),
        )
        is MpvController -> AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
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
private fun Controls(
    title: String,
    subtitle: String,
    engine: String,
    state: PlaybackState,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeek: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onSubtitles: () -> Unit,
    onAudio: () -> Unit,
) {
    var scrubbing by remember { mutableStateOf(false) }
    val duration = state.durationMs.coerceAtLeast(1)
    val slider = remember { SliderState() }
    // Follow playback unless the user is dragging.
    if (!scrubbing) slider.value = (state.positionMs.toFloat() / duration).coerceIn(0f, 1f)
    val shown = slider.value

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.45f))
            .safeDrawingPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(8.dp).align(Alignment.TopStart),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
            }
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("$subtitle · $engine", color = Color.White.copy(alpha = 0.7f), style = MaterialTheme.typography.bodySmall, maxLines = 1)
            }
            IconButton(onClick = onAudio) { Icon(Icons.Rounded.Audiotrack, "Audio track", tint = Color.White) }
            IconButton(onClick = onSubtitles) { Icon(Icons.Rounded.Subtitles, "Subtitles", tint = Color.White) }
        }

        Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { onSeekBy(-10_000) }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.Replay10, "Back 10 seconds", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            FilledIconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(80.dp),
                shape = if (state.isPlaying) MaterialTheme.shapes.large else IconButtonDefaults.filledShape,
            ) {
                Icon(
                    if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(40.dp),
                )
            }
            IconButton(onClick = { onSeekBy(10_000) }, modifier = Modifier.size(56.dp)) {
                Icon(Icons.Rounded.Forward10, "Forward 10 seconds", tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }

        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
            Slider(
                state = slider,
                onValueChange = { scrubbing = true; slider.value = it },
                onValueChangeFinished = {
                    onSeek((slider.value * duration).toLong())
                    scrubbing = false
                },
            )
            Row(Modifier.fillMaxWidth()) {
                Text(formatTime((shown * duration).toLong()), color = Color.White, style = MaterialTheme.typography.labelMedium)
                Spacer(Modifier.weight(1f))
                Text(formatTime(state.durationMs), color = Color.White, style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

@Composable
private fun ErrorPanel(
    message: String,
    otherEngine: PlayerEngine,
    onSwitch: (PlayerEngine) -> Unit,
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
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onExit) { Text("Choose another stream") }
            Button(onClick = { onSwitch(otherEngine) }) { Text("Try ${otherEngine.label}") }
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
