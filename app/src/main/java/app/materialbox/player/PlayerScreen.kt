@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.foundation.layout.widthIn
import app.materialbox.ui.playOn
import app.materialbox.ui.rememberOtherDevices
import app.materialbox.ui.WatchTogetherSheet
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.foundation.layout.FlowRow
import kotlinx.coroutines.flow.first
import app.materialbox.player.withDefaults
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import app.materialbox.ui.components.episodeMarks
import app.materialbox.ui.components.EpisodeActionsSheet
import app.materialbox.data.setEpisodesWatched
import android.os.Build
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.layout.layout
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import android.content.res.Configuration
import android.view.OrientationEventListener
import app.materialbox.data.model.MediaItem
import androidx.compose.material.icons.rounded.Close
import androidx.compose.runtime.mutableStateListOf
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
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import androidx.compose.foundation.layout.wrapContentSize
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.LayoutInflater
import android.view.Surface
import android.view.TextureView
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import app.materialbox.R
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.CaptionStyleCompat
import app.materialbox.data.SubtitleStyle
import app.materialbox.data.SubEdge
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import coil3.compose.AsyncImage
import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.EpisodeItem
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.util.Rational
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import kotlin.math.abs
import kotlin.math.roundToInt

private enum class Sheet { SUBTITLES, AUDIO, ENGINE, SPEED, SLEEP, TOGETHER, PLAY_ON }

/** What a drag is doing once it has picked a direction. */
private enum class DragMode { NONE, SEEK, BRIGHTNESS, VOLUME }

internal data class GestureFeedback(val icon: ImageVector?, val text: String, val level: Float?)

/**
 * Full-screen player. The engine comes from the request (mpv for anime by default) and can be
 * switched from the player at any time; playback resumes at the same position.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PlayerScreen(
    onExit: () -> Unit,
    onOpen: (MediaItem) -> Unit = {},
    /** Space to keep under the mini-player (the floating nav bar, when shown). */
    miniBottom: Dp = 16.dp,
    /** Space at each side of the mini-player (wider when it sits beside the compact nav bar). */
    miniSide: Dp = 12.dp,
    /** The app's content, blurred behind the mini-player card (Android 16+). */
    appHaze: HazeState? = null,
    /** Opens in the portrait watch view; turning the phone (or the fullscreen button) goes landscape. */
    startMode: PlayerMode = PlayerMode.WATCH,
) {
    // The space under the mini-player changes when the nav bar comes and goes: glide, don't jump.
    val pipHint = remember { arrayOfNulls<android.graphics.Rect>(1).let { a -> object { var value: android.graphics.Rect? get() = a[0]; set(v) { a[0] = v } } } }
    val miniBottomAnimated by animateDpAsState(miniBottom, spring(stiffness = Spring.StiffnessMediumLow), label = "miniBottom")
    val miniSideAnimated by animateDpAsState(miniSide, spring(stiffness = Spring.StiffnessMediumLow), label = "miniSide")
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
    // Bumped by "Try again" to rebuild the player on the same stream.
    var attempt by remember { mutableIntStateOf(0) }
    val controller: VideoController = remember(request, attempt) {
        when (request.engine) {
            PlayerEngine.EXOPLAYER -> ExoController(context, container.http, request)
            // If libmpv can't initialise on this device, fall back instead of crashing.
            PlayerEngine.MPV -> runCatching { MpvController(context, request, container.playerPrefs.value) }.getOrElse {
                toast = "mpv unavailable, using ExoPlayer"
                ExoController(context, container.http, request)
            }
        }
    }
    val state by controller.state.collectAsStateWithLifecycle()

    var inPip by remember { mutableStateOf(activity.isInPictureInPictureMode) }
    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableIntStateOf(0) }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var feedback by remember { mutableStateOf<GestureFeedback?>(null) }
    // The engine actually running (mpv may have fallen back to ExoPlayer).
    val activeEngine = if (controller is MpvController) PlayerEngine.MPV else PlayerEngine.EXOPLAYER

    // Fullscreen (landscape) or the portrait watch view. One player either way: only its size and
    // drag transform change, so neither engine is rebuilt and playback carries on.
    var mode by rememberSaveable { mutableStateOf(startMode) }
    // Portrait stays locked after leaving fullscreen until the phone is actually held upright;
    // from then on turning it sideways enters fullscreen again (like YouTube).
    var rotationUnlocked by remember { mutableStateOf(false) }
    var sawPortrait by remember { mutableStateOf(false) }
    val collapse = remember { Animatable(0f) } // fullscreen -> watch drag, 0..1
    val expand = remember { Animatable(0f) }   // watch -> fullscreen drag, 0..1
    val reveal = remember { Animatable(0f) }   // fullscreen episode overlay, 0..1
    val mini = remember { Animatable(0f) }     // watch view (0) -> mini-player (1)
    val dismissX = remember { Animatable(0f) } // mini-player swiped away
    val dismissY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val layoutFull = mode == PlayerMode.FULL || inPip
    val isMini = mode == PlayerMode.MINI && !inPip
    // The app's own orientation and status bar icons, restored for the mini-player and on close.
    val windowBase = remember {
        activity.requestedOrientation to WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars
    }

    fun retry() {
        val pos = controller.state.value.positionMs
        if (pos > 0) request = request.copy(startPositionMs = pos)
        attempt++
    }

    // A stream that failed because the connection dropped resumes by itself once it's back.
    LaunchedEffect(state.error, controller) {
        if (state.error != null && !container.network.online.value) {
            container.network.online.first { it }
            delay(1_000)
            retry()
        }
    }

    fun switchEngine(engine: PlayerEngine) {
        if (engine == activeEngine) return
        request = request.copy(engine = engine, startPositionMs = controller.state.value.positionMs)
        toast = "Switched to ${engine.label}"
    }

    // Takes the controller and request explicitly: when Up Next swaps episodes, the old one is
    // saved under its own episode, not the new one.
    fun saveProgress(c: VideoController, req: PlaybackRequest) {
        val s = c.state.value
        if (s.durationMs <= 0) return
        val entry = WatchEntry(
            item = req.item,
            videoId = req.videoId,
            episodeLabel = req.episodeLabel,
            positionMs = if (s.ended) s.durationMs else s.positionMs,
            durationMs = s.durationMs,
            updatedAt = System.currentTimeMillis(),
        )
        container.appScope.launch {
            // First time past the watched mark: sync it (no-op when not signed in to Simkl).
            if (container.library.record(entry)) {
                val ep = req.episode
                container.simkl.markWatched(req.item, ep?.season ?: 0, ep?.number ?: 0, isMovie = req.details?.movie != null)
            }
        }
    }

    // Ambient mode: sample the picture a few times a second and glow it into the black bars.
    val ambient = remember { container.playerPrefs.value.ambient }
    // Read once per player: changing it mid-playback would rebuild the video view.
    val subtitleStyle = remember(controller) { container.playerPrefs.value.subtitleStyle }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    val haze = rememberHazeState()
    var glow by remember { mutableStateOf<ImageBitmap?>(null) }
    var videoAspect by remember(controller) { mutableStateOf<Float?>(null) }
    // The glow only shows in fullscreen, so sampling (a GPU read-back each time) runs only there,
    // while the app is on screen. The blend takes seconds, so 4 samples a second is plenty.
    val lifecycleState by activity.lifecycle.currentStateFlow.collectAsState()
    val onScreen = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val glowShown = ambient && (mode == PlayerMode.FULL) && !inPip && onScreen
    val blender = remember(controller) { GlowBlender() }
    LaunchedEffect(textureView, controller, glowShown) {
        val view = textureView ?: return@LaunchedEffect
        if (!glowShown) return@LaunchedEffect
        var last = System.currentTimeMillis()
        while (true) {
            val now = System.currentTimeMillis()
            sampleFrame(view)?.let { frame ->
                blender.add(frame, elapsedMs = now - last)?.let { glow = it.asImageBitmap() }
            }
            last = now
            delay(if (controller.state.value.isPlaying) 250 else 2_000)
        }
    }

    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)

    // Speed carries over engine switches and Up Next within this viewing session.
    var speed by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(controller, speed) { controller.setSpeed(speed) }

    // Remembered audio/subtitle picks for this show, applied once the tracks appear.
    LaunchedEffect(controller) {
        val saved = container.settings.showTracks(request.item.id)
            .withDefaults(container.settings.defaultLanguages.first(), anime = request.item.kind == MediaKind.ANIME)
        val pending = TrackType.entries.filter { saved.of(it) != null }.toMutableSet()
        val deadline = System.currentTimeMillis() + 20_000
        while (pending.isNotEmpty() && System.currentTimeMillis() < deadline) {
            for (type in pending.toList()) {
                val tracks = controller.tracks(type)
                if (tracks.isEmpty()) continue
                when (val pick = TrackMatcher.pick(tracks, saved.of(type)!!)) {
                    is TrackMatcher.Pick.Track -> { if (tracks.none { it.id == pick.id && it.selected }) controller.selectTrack(type, pick.id); pending -= type }
                    TrackMatcher.Pick.Off -> { if (type == TrackType.SUBTITLE) controller.selectTrack(type, null); pending -= type }
                    // Addon subtitles can arrive a moment after the built-in ones, so keep looking.
                    TrackMatcher.Pick.None -> Unit
                }
            }
            delay(500)
        }
    }
    fun rememberTrack(type: TrackType, track: TrackInfo?) {
        val id = request.item.id
        container.appScope.launch { container.settings.rememberTrack(id, type, TrackMatcher.choiceFor(track)) }
    }

    // Sleep timer: pause after a set time, or when this episode ends (which also holds autoplay).
    var sleep by remember { mutableStateOf<SleepTimer?>(null) }
    var sleepLeftMs by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(sleep) {
        val timer = sleep as? SleepTimer.At ?: run { sleepLeftMs = null; return@LaunchedEffect }
        while (true) {
            val left = timer.endsAtMs - System.currentTimeMillis()
            sleepLeftMs = left.coerceAtLeast(0)
            if (left <= 0) {
                controller.pause()
                sleep = null
                toast = "Sleep timer: paused"
                break
            }
            delay(1_000)
        }
    }

    // Anime openings/endings from AniSkip for this episode.
    var segments by remember(request.videoId) { mutableStateOf(emptyList<SkipSegment>()) }
    LaunchedEffect(request.videoId, skipMode) {
        val ep = request.episode
        segments = if (skipMode == SkipMode.OFF || request.item.kind != MediaKind.ANIME || ep == null) emptyList()
        else container.skips.segments(request.item.id, request.item.title, ep.season, ep.number)
    }
    // Segments whose skip button was closed with the X; they stay hidden for this episode.
    val dismissedSegments = remember(request.videoId) { mutableStateListOf<SkipSegment>() }
    val activeSegment = segments.firstOrNull { state.positionMs >= it.startMs && state.positionMs < it.endMs - 1_000 }
    // Automatic skipping jumps each segment once, so seeking back into it lets you watch it.
    val autoSkipped = remember(request.videoId) { mutableSetOf<SkipSegment>() }
    LaunchedEffect(activeSegment, skipMode) {
        val seg = activeSegment ?: return@LaunchedEffect
        if (skipMode == SkipMode.AUTO && autoSkipped.add(seg)) {
            controller.seekTo(seg.endMs)
            toast = seg.kind.label.replace("Skip ", "Skipped ")
        }
    }

    // Up Next: shown from the ending (or the last 30 s), for shows only.
    val nextEpisode = remember(request.videoId) { request.details?.let { d -> request.episode?.let { PlaybackPlanner.nextEpisode(d, it) } } }
    val creditsAt = segments.firstOrNull { it.kind == SkipSegment.Kind.ENDING && it.startMs > state.durationMs / 2 }?.startMs
        ?: (state.durationMs - UP_NEXT_LEAD_MS)
    var upNextDismissed by remember(request.videoId) { mutableStateOf(false) }
    val upNextVisible = nextEpisode != null && !upNextDismissed && state.error == null &&
        state.durationMs > MIN_UP_NEXT_DURATION_MS && (state.ended || state.positionMs >= creditsAt)
    var nextRequest by remember(request.videoId) { mutableStateOf<PlaybackRequest?>(null) }
    var nextLoading by remember(request.videoId) { mutableStateOf(false) }
    var nextFailed by remember(request.videoId) { mutableStateOf(false) }
    // Find the next episode's stream as soon as the card appears, so playing it is instant.
    LaunchedEffect(upNextVisible) {
        if (!upNextVisible || nextRequest != null || nextLoading) return@LaunchedEffect
        nextLoading = true
        nextRequest = PlaybackPlanner.next(container, request)
        nextFailed = nextRequest == null
        nextLoading = false
    }
    fun playNext() {
        val next = nextRequest ?: return
        PlaybackHandoff.current = next
        request = next
        controlsVisible = false
    }
    // Remote control, "Playing on …" for other devices, and Watch Together.
    LiveBridge(
        controller = controller,
        request = request,
        skipLabel = activeSegment?.kind?.label,
        onSkip = { activeSegment?.let { controller.seekTo(it.endMs) } },
        onSwitch = { next -> PlaybackHandoff.current = next; request = next },
        onStop = onExit,
        onToast = { toast = it },
    )
    var countdown by remember(request.videoId) { mutableIntStateOf(UP_NEXT_COUNTDOWN_S) }
    LaunchedEffect(state.ended, sleep) {
        if (state.ended && sleep == SleepTimer.EndOfEpisode) {
            controller.pause()
            sleep = null
            upNextDismissed = true
            toast = "Sleep timer: stopped after this episode"
        }
    }
    LaunchedEffect(upNextVisible, autoplay, nextRequest, state.isPlaying, state.ended, sleep) {
        if (!upNextVisible || !autoplay || nextRequest == null || sleep == SleepTimer.EndOfEpisode) return@LaunchedEffect
        // Count down while playing; once the episode has ended, finish the countdown regardless.
        while (countdown > 0) {
            delay(1_000)
            if (controller.state.value.isPlaying || controller.state.value.ended) countdown--
        }
        playNext()
    }

    // Window: auto picture-in-picture (Android 12+) for the whole session.
    DisposableEffect(Unit) {
        val window = activity.window
        val previousOrientation = windowBase.first
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        val lightStatusBefore = windowBase.second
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
            insets.isAppearanceLightStatusBars = lightStatusBefore
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Brightness swipes only apply while watching.
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            activity.requestedOrientation = previousOrientation
        }
    }

    // Per mode: fullscreen is landscape and immersive; the watch view is portrait with the status
    // bar shown (light icons over the black strip above the player).
    DisposableEffect(mode) {
        val window = activity.window
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (mode == PlayerMode.FULL) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { }
        } else if (mode == PlayerMode.MINI) {
            // Browsing the app with the mini-player: the app's normal orientation and bars.
            activity.requestedOrientation = windowBase.first
            insets.show(WindowInsetsCompat.Type.systemBars())
            insets.isAppearanceLightStatusBars = windowBase.second
            onDispose { }
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            insets.show(WindowInsetsCompat.Type.systemBars())
            insets.isAppearanceLightStatusBars = false
            val unlock = {
                // Back to following the sensor (and the user's rotation lock).
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                rotationUnlocked = true
            }
            val listener = object : OrientationEventListener(context) {
                override fun onOrientationChanged(degrees: Int) {
                    if (degrees == ORIENTATION_UNKNOWN) return
                    if (degrees <= 25 || degrees >= 335) { unlock(); disable() }
                }
            }
            if (listener.canDetectOrientation()) listener.enable() else unlock()
            onDispose { listener.disable() }
        }
    }
    val configuration = LocalConfiguration.current
    LaunchedEffect(configuration.orientation, mode, rotationUnlocked, inPip) {
        if (mode != PlayerMode.WATCH || inPip) return@LaunchedEffect
        if (configuration.orientation == Configuration.ORIENTATION_PORTRAIT) sawPortrait = true
        else if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && rotationUnlocked && sawPortrait) {
            // Turned sideways in the watch view: fullscreen.
            mode = PlayerMode.FULL
        }
    }

    // Keep the screen on only while it's playing: paused (or in the mini-player while you browse)
    // the phone can sleep as usual.
    val keepAwake = state.isPlaying || (state.isBuffering && state.error == null && !state.ended)
    DisposableEffect(keepAwake) {
        val window = activity.window
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }

    DisposableEffect(controller) {
        val req = request
        onDispose {
            saveProgress(controller, req)
            controller.release()
            container.appScope.launch {
                delay(1_000) // let the progress save land first
                app.materialbox.widget.ContinueWatchingWidget.refresh(context.applicationContext)
            }
        }
    }

    // Notification, lock-screen and headphone controls through a media session.
    val sessionPlayer = remember(controller) {
        SessionPlayer(
            controller,
            androidx.media3.common.MediaMetadata.Builder()
                .setTitle(request.title)
                .setArtist(request.episodeLabel.ifBlank { null })
                .setArtworkUri((request.item.background ?: request.item.poster)?.let { android.net.Uri.parse(it) })
                .build(),
        )
    }
    DisposableEffect(sessionPlayer) {
        val launch = android.app.PendingIntent.getActivity(
            context, 0,
            android.content.Intent(context, activity::class.java).addFlags(android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP),
            android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val session = runCatching {
            androidx.media3.session.MediaSession.Builder(context, sessionPlayer)
                .setId("materialbox-${System.nanoTime()}")
                .setSessionActivity(launch)
                .build()
        }.getOrNull()
        session?.let { PlaybackService.publish(context, it) }
        onDispose {
            session?.let { PlaybackService.withdraw(context, it) }
            sessionPlayer.release()
        }
    }
    LaunchedEffect(sessionPlayer) {
        var last: PlaybackState? = null
        var lastAt = 0L
        controller.state.collect { s ->
            val prev = last
            val now = System.currentTimeMillis()
            // Position is read live; only tell the session about changes it can't predict.
            val jumped = prev != null && kotlin.math.abs(s.positionMs - (prev.positionMs + if (prev.isPlaying) ((now - lastAt) * speed).toLong() else 0L)) > 2_000
            if (prev == null || jumped || prev.isPlaying != s.isPlaying || prev.isBuffering != s.isBuffering ||
                prev.ended != s.ended || prev.durationMs != s.durationMs || prev.error != s.error
            ) sessionPlayer.refresh()
            last = s
            lastAt = now
        }
    }

    // Closing the picture-in-picture window pauses; the screen turning off does not.
    DisposableEffect(controller) {
        var wasInPip = false
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> if (activity.isInPictureInPictureMode) wasInPip = true
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> wasInPip = false
                androidx.lifecycle.Lifecycle.Event.ON_STOP -> if (wasInPip || activity.isInPictureInPictureMode) controller.pause()
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { if (it.isInPictureInPictureMode) wasInPip = true }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            activity.removeOnPictureInPictureModeChangedListener(pipListener)
        }
    }

    // Periodic progress save so a crash or kill doesn't lose the resume point.
    LaunchedEffect(controller) {
        val req = request
        var lastSaved = -1L
        while (true) {
            delay(10_000)
            // Paused or stalled: nothing new to save (saves also trigger a sync).
            val pos = controller.state.value.positionMs
            if (pos == lastSaved) continue
            lastSaved = pos
            saveProgress(controller, req)
        }
    }

    // Auto-hide controls 4 s after the last interaction while playing (not while a sheet is open).
    LaunchedEffect(controlsVisible, lastInteraction, state.isPlaying, sheet) {
        if (controlsVisible && state.isPlaying && sheet == null) {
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

    // Watch view data, from the addons only (no TMDB/MDBList here).
    val watchDetails by produceState(request.details, request.item.id) {
        value = runCatching { container.content.details(request.item) }.getOrNull() ?: request.details
    }
    val suggestions by produceState(emptyList<MediaItem>(), watchDetails?.item?.id) {
        value = watchDetails?.let { d -> runCatching { container.content.suggestions(d) }.getOrDefault(emptyList()) }.orEmpty()
    }
    val watchedAll by container.library.watched.collectAsStateWithLifecycle(initialValue = emptySet())
    val historyAll by container.library.history.collectAsStateWithLifecycle(initialValue = emptyList())
    val episodeProgress = remember(watchedAll, historyAll, request.item.id) {
        val prefix = request.item.id + "|"
        EpisodeProgress(
            watched = watchedAll.filter { it.startsWith(prefix) }.map { it.substringAfter('|') }.toSet(),
            progress = historyAll.filter { it.item.id == request.item.id && it.durationMs > 0 }
                .associate { it.videoId to it.positionMs.toFloat() / it.durationMs },
        )
    }
    val hasEpisodes = watchDetails?.let { it.movie == null && it.orderedSeasons().isNotEmpty() } == true

    // Plays another episode in place (resuming where it was left), keeping the engine and a similar stream.
    var loadingEpisode by remember { mutableStateOf<String?>(null) }
    fun playEpisode(ep: EpisodeItem) {
        val details = watchDetails ?: return
        if (ep.videoId == request.videoId || loadingEpisode != null) return
        loadingEpisode = ep.videoId
        scope.launch {
            val next = PlaybackPlanner.forEpisode(container, request, details, ep)
            loadingEpisode = null
            if (next == null) {
                toast = "No stream found for episode ${ep.number}"
                return@launch
            }
            PlaybackHandoff.current = next
            request = next
            controlsVisible = false
            reveal.animateTo(0f)
        }
    }

    fun toWatch() {
        mode = PlayerMode.WATCH
        rotationUnlocked = false
        sawPortrait = false
        controlsVisible = true
        lastInteraction++
        scope.launch { collapse.snapTo(0f); reveal.snapTo(0f) }
    }
    fun toFull() {
        mode = PlayerMode.FULL
        scope.launch { expand.snapTo(0f) }
    }
    fun closeOverlay() { scope.launch { reveal.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow)) } }
    // Watch view -> mini-player, animated (back, the minimise button, opening a suggestion).
    fun toMini() {
        controlsVisible = false
        scope.launch {
            mini.animateTo(1f, spring(stiffness = Spring.StiffnessMediumLow))
            mode = PlayerMode.MINI
        }
    }
    // Mini-player -> watch view.
    fun fromMini() {
        mode = PlayerMode.WATCH
        rotationUnlocked = false
        sawPortrait = false
        scope.launch {
            dismissX.snapTo(0f); dismissY.snapTo(0f)
            mini.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
        }
    }

    // Long-press on an episode: mark it, up to it, or the season watched.
    var episodeActions by remember { mutableStateOf<EpisodeItem?>(null) }
    episodeActions?.let { ep ->
        val d = watchDetails ?: request.details
        if (d == null) episodeActions = null else {
            val season = d.seasons.firstOrNull { it.number == ep.season }?.episodes.orEmpty().sortedBy { it.number }
            EpisodeActionsSheet(
                title = PlaybackPlanner.episodeLabel(d, ep) + " · " + ep.title,
                marks = episodeMarks(ep, season, episodeProgress.watched),
                onMark = { mark -> container.appScope.launch { container.setEpisodesWatched(d.item, mark.episodes, mark.watched) } },
                onDismiss = { episodeActions = null },
            )
        }
    }

    // Back: closes the episode overlay, then leaves fullscreen; from the watch view it shrinks to the
    // mini-player, which leaves back to the app underneath.
    BackHandler(enabled = !inPip && mode != PlayerMode.MINI) {
        when {
            mode == PlayerMode.FULL && reveal.value > 0f -> closeOverlay()
            mode == PlayerMode.FULL -> toWatch()
            else -> toMini()
        }
    }

    // Video shape, for sizing the fullscreen side zones to the real pillarbox bars.
    LaunchedEffect(controller, onScreen) {
        if (!onScreen) return@LaunchedEffect
        while (true) {
            controller.videoAspect()?.let { videoAspect = it }
            delay(if (videoAspect == null) 300 else 5_000)
        }
    }

    // Tell the app underneath whether it's covered (it pauses its own animations then).
    DisposableEffect(isMini) {
        PlayerSession.covering = !isMini
        onDispose { PlayerSession.covering = false }
    }

    fun onTap() { controlsVisible = !controlsVisible; lastInteraction++ }
    fun onDoubleTap(forward: Boolean) {
        controller.seekBy(if (forward) 10_000 else -10_000)
        toast = if (forward) "+10 s" else "−10 s"
    }
    val drag = remember { DragHolder() }
    val audio = remember { activity.getSystemService(AudioManager::class.java) }
    val density = LocalDensity.current
    val flingPx = with(density) { FLING_VELOCITY.toPx() }

    // How far towards the mini-player (0 in fullscreen and the settled watch view).
    val m = if (layoutFull) 0f else mini.value
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(if (layoutFull) Color.Black else MaterialTheme.colorScheme.surface.copy(alpha = 1f - m))
            // Fullscreen and the watch view cover the app: keep touches from reaching it. The
            // mini-player leaves everything around it usable.
            .then(if (isMini) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                }
            })
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val basePlayerH = maxWidth * 9f / 16f
        val expandRangePx = with(density) { (screenH - statusTop - basePlayerH).toPx() }.coerceAtLeast(1f)
        val currentExpandRange by rememberUpdatedState(expandRangePx)
        val episodesAvailable by rememberUpdatedState(hasEpisodes)

        // Geometry: fullscreen fills the screen; the watch view pins a 16:9 player under the status
        // bar; the mini-player is a card above the nav bar. Between watch and mini it's interpolated
        // with the drag, so the player follows the finger.
        val watchH = basePlayerH + (screenH - statusTop - basePlayerH) * expand.value
        val miniH = 64.dp
        val miniY = screenH - miniBottomAnimated - miniH
        fun lerpDp(a: Dp, b: Dp): Dp = a + (b - a) * m
        val boxX = if (layoutFull) 0.dp else lerpDp(0.dp, miniSideAnimated)
        val boxY = if (layoutFull) 0.dp else lerpDp(statusTop, miniY)
        val boxW = if (layoutFull) screenW else lerpDp(screenW, screenW - miniSideAnimated * 2)
        val boxH = if (layoutFull) screenH else lerpDp(watchH, miniH)
        val videoW = if (layoutFull) boxW else lerpDp(boxW, miniH * 16f / 9f)
        val miniRangePx = with(density) { (miniY - statusTop).toPx() }.coerceAtLeast(1f)
        val currentMiniRange by rememberUpdatedState(miniRangePx)
        val miniCard = MaterialTheme.colorScheme.surfaceContainerHigh
        // Frosted glass behind the mini-player card, like the nav bar.
        val glass = appHaze != null && Build.VERSION.SDK_INT >= 36
        val miniOutline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

        Box(Modifier.fillMaxSize()) {
            // Black strip behind the status bar in the watch view (gone in fullscreen and mini).
            Box(Modifier.fillMaxWidth().height(if (layoutFull) 0.dp else statusTop * (1f - m)).background(Color.Black))
            Box(
                Modifier
                    .offset(boxX, boxY)
                    .size(boxW, boxH)
                    .graphicsLayer {
                        // A mini-player being swiped away.
                        translationX = dismissX.value
                        translationY = dismissY.value
                        alpha = 1f - (kotlin.math.abs(dismissX.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 0.8f)
                    }
                    .shadow(8.dp * m, RoundedCornerShape(20.dp * m))
                    .clip(RoundedCornerShape(20.dp * m))
                    .then(
                        if (glass && m > 0f) Modifier.hazeBlur(
                            HazeInput.Sources(appHaze!!),
                            HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainer),
                        ) else Modifier
                    )
                    .background(androidx.compose.ui.graphics.lerp(Color.Black, if (glass) Color.Transparent else miniCard, m))
                    .then(if (m > 0f) Modifier.border(1.dp, miniOutline.copy(alpha = miniOutline.alpha * m), RoundedCornerShape(20.dp * m)) else Modifier)
                    .graphicsLayer {
                        // Swiping down in fullscreen: the picture shrinks and follows the finger.
                        val c = collapse.value
                        if (c > 0f) {
                            val scale = 1f - 0.4f * c
                            scaleX = scale
                            scaleY = scale
                            transformOrigin = TransformOrigin(0.5f, 0f)
                            translationY = size.height * 0.3f * c
                            shape = RoundedCornerShape((32 * c).dp)
                            clip = true
                        }
                    }
                    .background(androidx.compose.ui.graphics.lerp(Color.Black, Color.Transparent, m))
                    .clipToBounds()
            ) {
                // The picture (and glow) are the blur source for the glass controls. In the
                // mini-player it narrows to the card's left edge; it's never moved or rebuilt.
                Box(
                    Modifier.width(videoW).fillMaxHeight().background(Color.Black).hazeSource(haze)
                        .onGloballyPositioned { coords ->
                            // Picture-in-picture grows out of wherever the video is (fullscreen, the
                            // watch view or the mini-player). Updated once the player has settled.
                            if (m != 0f && m != 1f) return@onGloballyPositioned
                            val b = coords.boundsInWindow()
                            val rect = android.graphics.Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
                            if (rect != pipHint.value && rect.width() > 0 && rect.height() > 0) {
                                pipHint.value = rect
                                runCatching {
                                    activity.setPictureInPictureParams(
                                        PictureInPictureParams.Builder()
                                            .setAspectRatio(Rational(16, 9))
                                            .setAutoEnterEnabled(true)
                                            .setSeamlessResizeEnabled(true)
                                            .setSourceRectHint(rect)
                                            .build()
                                    )
                                }
                            }
                        }
                ) {
                    if (ambient && layoutFull) AmbientGlow(glow)
                    // While the player is moving between the watch view and the mini-player (or growing),
                    // the video keeps the watch view's size and is scaled to fit instead of resized: a
                    // resize every frame makes mpv rebuild its output each time, which stutters badly
                    // while it's playing. The real size is applied once the player settles.
                    val transitioning = !layoutFull && ((m > 0f && m < 1f) || (expand.value > 0f && expand.value < 1f))
                    val frozenW = with(density) { screenW.roundToPx() }
                    val frozenH = with(density) { basePlayerH.roundToPx() }
                    Box(
                        Modifier.fillMaxSize().layout { measurable, constraints ->
                            val w = constraints.maxWidth
                            val h = constraints.maxHeight
                            if (!transitioning || frozenW <= 0 || frozenH <= 0) {
                                val placeable = measurable.measure(Constraints.fixed(w, h))
                                layout(w, h) { placeable.place(0, 0) }
                            } else {
                                val placeable = measurable.measure(Constraints.fixed(frozenW, frozenH))
                                val scale = minOf(w.toFloat() / frozenW, h.toFloat() / frozenH)
                                layout(w, h) {
                                    placeable.placeWithLayer(
                                        ((w - frozenW * scale) / 2f).toInt(),
                                        ((h - frozenH * scale) / 2f).toInt(),
                                    ) {
                                        transformOrigin = TransformOrigin(0f, 0f)
                                        scaleX = scale
                                        scaleY = scale
                                    }
                                }
                            }
                        }
                    ) {
                        VideoSurface(controller, subtitleStyle, ambient, videoAspect) { textureView = it }
                    }
                }

                // Gesture layers, under the controls so buttons still get their taps.
                if (!inPip) {
                    if (layoutFull) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val wPx = constraints.maxWidth.toFloat()
                            val hPx = constraints.maxHeight.toFloat()
                            val zone = with(density) { sideZoneWidthPx(wPx, hPx, videoAspect).toDp() }
                            val inset = 12.dp
                            val topEdgePx = with(density) { 48.dp.toPx() }
                            // Restart the handlers when the size changes (rotation), so they never use stale bounds.
                            val gestureKey = listOf(controller, wPx, hPx)
                            val bottomEdgePx = with(density) { 32.dp.toPx() }
                            // Centre: seek (horizontal), collapse (down), episodes (up).
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .padding(horizontal = zone)
                                    .playerTaps(controller, ::onTap) { onDoubleTap(it) }
                                    .axisLockedDrag(
                                        key = gestureKey,
                                        accept = { start, axis, total ->
                                            when (axis) {
                                                DragAxis.HORIZONTAL -> true.also { drag.seekBase = controller.state.value.positionMs }
                                                DragAxis.VERTICAL -> if (total.y > 0) {
                                                    // Leave the notification shade alone.
                                                    (start.y >= topEdgePx).also { drag.down = true }
                                                } else {
                                                    (episodesAvailable && start.y <= hPx - bottomEdgePx).also { drag.down = false }
                                                }
                                            }
                                        },
                                        onDrag = { axis, _, total ->
                                            when (axis) {
                                                DragAxis.HORIZONTAL -> feedback = drag.seekFeedback(controller, total.x / wPx)
                                                DragAxis.VERTICAL -> if (drag.down) {
                                                    val c = (total.y / (hPx * 0.6f)).coerceIn(0f, 1f)
                                                    scope.launch { collapse.snapTo(c) }
                                                } else {
                                                    val r = (-total.y / (hPx * 0.45f)).coerceIn(0f, 1f)
                                                    scope.launch { reveal.snapTo(r) }
                                                }
                                            }
                                        },
                                        onEnd = { axis, _, velocity ->
                                            when (axis) {
                                                DragAxis.HORIZONTAL -> { controller.seekTo(drag.seekTarget); feedback = null }
                                                DragAxis.VERTICAL -> if (drag.down) {
                                                    val commit = velocity.y > flingPx || (collapse.value > COMMIT_FRACTION && velocity.y > -flingPx)
                                                    scope.launch {
                                                        if (commit) {
                                                            collapse.animateTo(1f, tween(140))
                                                            toWatch()
                                                        } else collapse.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                                    }
                                                } else {
                                                    val commit = velocity.y < -flingPx || (reveal.value > COMMIT_FRACTION && velocity.y < flingPx)
                                                    if (commit) controlsVisible = false
                                                    scope.launch { reveal.animateTo(if (commit) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow)) }
                                                }
                                            }
                                        },
                                        onCancel = { axis ->
                                            feedback = null
                                            if (axis == DragAxis.VERTICAL) scope.launch { collapse.animateTo(0f); if (reveal.value < 1f) reveal.animateTo(0f) }
                                        },
                                    )
                            )
                            // Sides: brightness (left) and volume (right), kept off the back gesture.
                            for (left in listOf(true, false)) {
                                Box(
                                    Modifier
                                        .align(if (left) Alignment.CenterStart else Alignment.CenterEnd)
                                        .padding(start = if (left) inset else 0.dp, end = if (left) 0.dp else inset)
                                        .width((zone - inset).coerceAtLeast(24.dp))
                                        .fillMaxHeight()
                                        .excludeFromBackGesture(with(density) { 200.dp.toPx() })
                                        .playerTaps(controller, ::onTap, fixedForward = !left) { onDoubleTap(it) }
                                        .levelDrag(activity, audio, brightness = left, holder = drag, topEdgePx = topEdgePx) { feedback = it }
                                )
                            }
                        }
                    } else if (isMini) {
                        // Mini-player: tap or swipe up to expand; swipe sideways or down to close.
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            // The box resizes while the player moves with the finger: read its width live
                            // rather than restarting the gesture on it.
                            val wState = rememberUpdatedState(constraints.maxWidth.toFloat())
                            val downPx = with(density) { 40.dp.toPx() }
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .pointerInput(Unit) { detectTapGestures(onTap = { fromMini() }) }
                                    .axisLockedDrag(
                                        key = controller,
                                        accept = { _, axis, total -> true.also { drag.down = axis == DragAxis.VERTICAL && total.y < 0 } },
                                        onDrag = { axis, _, total ->
                                            scope.launch {
                                                when {
                                                    drag.down -> mini.snapTo((1f + total.y / currentMiniRange).coerceIn(0f, 1f))
                                                    axis == DragAxis.HORIZONTAL -> dismissX.snapTo(total.x)
                                                    else -> dismissY.snapTo(total.y.coerceAtLeast(0f))
                                                }
                                            }
                                        },
                                        onEnd = { axis, total, velocity ->
                                            if (drag.down) {
                                                val commit = velocity.y < -flingPx || (mini.value < 1f - COMMIT_FRACTION && velocity.y < flingPx)
                                                if (commit) fromMini() else scope.launch { mini.animateTo(1f, spring(stiffness = Spring.StiffnessMedium)) }
                                            } else {
                                                val gone = if (axis == DragAxis.HORIZONTAL) abs(total.x) > wState.value * 0.35f || abs(velocity.x) > flingPx
                                                else total.y > downPx || velocity.y > flingPx
                                                scope.launch {
                                                    if (gone) {
                                                        if (axis == DragAxis.HORIZONTAL) dismissX.animateTo(if (total.x > 0) wState.value * 1.2f else -wState.value * 1.2f, tween(160))
                                                        else dismissY.animateTo(downPx * 4, tween(160))
                                                        onExit()
                                                    } else {
                                                        dismissX.animateTo(0f); dismissY.animateTo(0f)
                                                    }
                                                }
                                            }
                                        },
                                        onCancel = { scope.launch { dismissX.animateTo(0f); dismissY.animateTo(0f); if (mode == PlayerMode.MINI) mini.animateTo(1f) } },
                                    )
                            )
                        }
                    } else {
                        // Watch view: seek sideways, swipe up for fullscreen.
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            // The box resizes while the player moves with the finger: read its width live
                            // rather than restarting the gesture on it.
                            val wState = rememberUpdatedState(constraints.maxWidth.toFloat())
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .playerTaps(controller, ::onTap) { onDoubleTap(it) }
                                    .axisLockedDrag(
                                        key = controller,
                                        accept = { _, axis, total ->
                                            if (axis == DragAxis.HORIZONTAL) true.also { drag.seekBase = controller.state.value.positionMs }
                                            else true.also { drag.down = total.y > 0 }
                                        },
                                        onDrag = { axis, _, total ->
                                            if (axis == DragAxis.HORIZONTAL) feedback = drag.seekFeedback(controller, total.x / wState.value)
                                            else if (drag.down) {
                                                // Down: shrink towards the mini-player with the finger.
                                                controlsVisible = false
                                                scope.launch { mini.snapTo((total.y / currentMiniRange).coerceIn(0f, 1f)) }
                                            } else {
                                                val e = (-total.y / currentExpandRange).coerceIn(0f, 1f)
                                                scope.launch { expand.snapTo(e) }
                                            }
                                        },
                                        onEnd = { axis, _, velocity ->
                                            if (axis == DragAxis.HORIZONTAL) { controller.seekTo(drag.seekTarget); feedback = null }
                                            else if (drag.down) {
                                                val commit = velocity.y > flingPx || (mini.value > COMMIT_FRACTION && velocity.y > -flingPx)
                                                if (commit) toMini() else scope.launch { mini.animateTo(0f, spring(stiffness = Spring.StiffnessMedium)) }
                                            } else {
                                                val commit = velocity.y < -flingPx || (expand.value > COMMIT_FRACTION && velocity.y < flingPx)
                                                scope.launch {
                                                    if (commit) {
                                                        expand.animateTo(1f, tween(140))
                                                        toFull()
                                                    } else expand.animateTo(0f, spring(stiffness = Spring.StiffnessMedium))
                                                }
                                            }
                                        },
                                        onCancel = { feedback = null; scope.launch { expand.animateTo(0f); if (mode == PlayerMode.WATCH) mini.animateTo(0f) } },
                                    )
                            )
                        }
                    }
                }

                if (state.isBuffering && state.error == null && m == 0f) {
                    LoadingIndicator(Modifier.align(Alignment.Center).size(if (layoutFull) 64.dp else 48.dp))
                }

                state.error?.takeIf { m == 0f }?.let { error ->
                    ErrorPanel(
                        message = error,
                        otherEngine = if (activeEngine == PlayerEngine.MPV) PlayerEngine.EXOPLAYER else PlayerEngine.MPV,
                        onSwitch = ::switchEngine,
                        onRetry = ::retry,
                        onExit = onExit,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                feedback?.let { FeedbackBubble(it, Modifier.align(Alignment.Center)) }
                if (m == 0f) RoomBubbles(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, top = 56.dp).widthIn(max = 260.dp))

                toast?.takeIf { m == 0f }?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = if (layoutFull) 48.dp else 12.dp)
                            .background(Color.Black.copy(alpha = 0.6f), MaterialTheme.shapes.large)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                val cornerPadding = Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (layoutFull) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                    .padding(end = if (layoutFull) 24.dp else 12.dp, bottom = if (layoutFull) 112.dp else 16.dp)

                // Skip opening/ending, bottom right above the seek bar.
                androidx.compose.animation.AnimatedVisibility(
                    visible = activeSegment != null && activeSegment !in dismissedSegments && skipMode == SkipMode.BUTTON && !inPip && !upNextVisible && m == 0f &&
                        // The small watch-view player has no room for both: the controls win while they show.
                        (layoutFull || !controlsVisible),
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = cornerPadding,
                ) {
                    val seg = activeSegment
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Not wanted this time: hide the button for this segment.
                        GlassIconButton(haze, onClick = { seg?.let { dismissedSegments += it } }, size = if (layoutFull) 40.dp else 32.dp) {
                            Icon(Icons.Rounded.Close, "Hide skip button", tint = Color.White, modifier = Modifier.size(if (layoutFull) 20.dp else 16.dp))
                        }
                        Row(
                            Modifier
                                .height(if (layoutFull) 48.dp else 32.dp)
                                .glass(haze, CircleShape)
                                .clickable { seg?.let { controller.seekTo(it.endMs) } }
                                .padding(horizontal = if (layoutFull) 18.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.FastForward, contentDescription = null, tint = Color.White, modifier = Modifier.size(if (layoutFull) 24.dp else 18.dp))
                            Text(seg?.kind?.label ?: "Skip", color = Color.White, style = if (layoutFull) MaterialTheme.typography.labelLarge else MaterialTheme.typography.labelMedium)
                        }
                    }
                }

                androidx.compose.animation.AnimatedVisibility(
                    // The watch view shows Up Next in its list instead (there's no room on the small player).
                    visible = upNextVisible && !inPip && layoutFull,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = if (layoutFull) cornerPadding else Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp),
                ) {
                    UpNextCard(
                        episode = nextEpisode,
                        label = nextEpisode?.let { e -> request.details?.let { PlaybackPlanner.episodeLabel(it, e) } },
                        loading = nextLoading,
                        failed = nextFailed,
                        countdown = if (autoplay && nextRequest != null && sleep != SleepTimer.EndOfEpisode) countdown else null,
                        onPlay = ::playNext,
                        onDismiss = { upNextDismissed = true },
                    )
                }

                androidx.compose.animation.AnimatedVisibility(
                    visible = controlsVisible && !inPip && state.error == null && feedback == null && collapse.value == 0f && reveal.value == 0f && m == 0f,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Controls(
                        title = request.title,
                        subtitle = request.episodeLabel,
                        engine = activeEngine,
                        state = state,
                        speed = speed,
                        sleepActive = sleep != null,
                        haze = haze,
                        compact = !layoutFull,
                        // In fullscreen, back steps down to the watch view; from there it leaves.
                        onBack = { if (mode == PlayerMode.FULL) toWatch() else toMini() },
                        onToggleFullscreen = { if (mode == PlayerMode.FULL) toWatch() else toFull() },
                        onTogglePlay = { controller.togglePlay(); lastInteraction++ },
                        onSeek = { controller.seekTo(it); lastInteraction++ },
                        onSeekBy = { controller.seekBy(it); lastInteraction++ },
                        onOpen = { sheet = it; lastInteraction++ },
                    )
                }

                // Mini-player: title, play/pause and close beside the picture, fading in as it shrinks.
                if (m > 0f && !layoutFull) {
                    Row(
                        Modifier
                            .fillMaxSize()
                            .padding(start = videoW + 12.dp, end = 4.dp)
                            .graphicsLayer { alpha = ((m - 0.5f) * 2f).coerceIn(0f, 1f) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(request.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurface)
                            if (request.episodeLabel.isNotBlank() && request.episodeLabel != "Movie") {
                                Text(request.episodeLabel, style = MaterialTheme.typography.bodySmall, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        IconButton(onClick = { controller.togglePlay() }) {
                            Icon(if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (state.isPlaying) "Pause" else "Play", tint = MaterialTheme.colorScheme.onSurface)
                        }
                        // Beside the compact nav bar there's only room for play/pause (swipe it away to close).
                        if (boxW >= 280.dp) IconButton(onClick = onExit) { Icon(Icons.Rounded.Close, "Close player", tint = MaterialTheme.colorScheme.onSurface) }
                    }
                    val fraction = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
                    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(2.dp).graphicsLayer { alpha = m }.background(MaterialTheme.colorScheme.primary))
                }
            }

            if (!layoutFull && m < 1f) {
                WatchContent(
                    item = watchDetails?.item ?: request.item,
                    data = WatchData(watchDetails, suggestions),
                    upNext = if (upNextVisible) WatchUpNext(
                        episode = nextEpisode,
                        label = nextEpisode?.let { e -> request.details?.let { PlaybackPlanner.episodeLabel(it, e) } },
                        loading = nextLoading,
                        failed = nextFailed,
                        countdown = if (autoplay && nextRequest != null && sleep != SleepTimer.EndOfEpisode) countdown else null,
                        onPlay = ::playNext,
                        onDismiss = { upNextDismissed = true },
                    ) else null,
                    currentVideoId = request.videoId,
                    loadingVideoId = loadingEpisode,
                    progress = episodeProgress,
                    onPlayEpisode = ::playEpisode,
                    onEpisodeActions = { episodeActions = it },
                    // Leaving for another title keeps this one playing in the mini-player.
                    onOpen = { item -> toMini(); onOpen(item) },
                    modifier = Modifier
                        .offset(y = statusTop + watchH)
                        .fillMaxWidth()
                        .height((screenH - statusTop - watchH).coerceAtLeast(0.dp))
                        .graphicsLayer {
                            alpha = (1f - expand.value) * (1f - mini.value)
                            translationY = mini.value * 96.dp.toPx()
                        },
                )
            }
        }

        // Fullscreen episode overlay (swipe up on the video). Playback continues behind it.
        if (layoutFull && !inPip && reveal.value > 0f) {
            val r = reveal.value
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = r }
                    .background(Color.Black.copy(alpha = 0.45f))
                    .pointerInput(Unit) { detectTapGestures { closeOverlay() } }
            )
            watchDetails?.let { d ->
                var panelH by remember { mutableFloatStateOf(1f) }
                EpisodeOverlayPanel(
                    details = d,
                    currentVideoId = request.videoId,
                    loadingVideoId = loadingEpisode,
                    progress = episodeProgress,
                    onPlayEpisode = ::playEpisode,
                    onEpisodeActions = { episodeActions = it },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .onSizeChanged { panelH = it.height.toFloat().coerceAtLeast(1f) }
                        .graphicsLayer { translationY = (1f - r) * size.height; alpha = r }
                        .background(Brush.verticalGradient(0f to Color.Transparent, 0.2f to Color.Black.copy(alpha = 0.75f), 1f to Color.Black.copy(alpha = 0.92f)))
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = { scope.launch { reveal.animateTo(if (reveal.value > 0.7f) 1f else 0f, spring(stiffness = Spring.StiffnessMediumLow)) } },
                                onDragCancel = { scope.launch { reveal.animateTo(1f) } },
                            ) { change, dy ->
                                change.consume()
                                scope.launch { reveal.snapTo((reveal.value - dy / panelH).coerceIn(0f, 1f)) }
                            }
                        }
                        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                        .padding(top = 40.dp, bottom = 16.dp),
                )
            }
        }
    }

    when (sheet) {
        Sheet.SUBTITLES -> TrackSheet("Subtitles", controller, TrackType.SUBTITLE, allowOff = true, onPicked = ::rememberTrack) { sheet = null }
        Sheet.AUDIO -> TrackSheet("Audio language", controller, TrackType.AUDIO, allowOff = false, onPicked = ::rememberTrack) { sheet = null }
        Sheet.SPEED -> SpeedSheet(speed, onPick = { speed = it; sheet = null }) { sheet = null }
        Sheet.TOGETHER -> WatchTogetherSheet { sheet = null }
        Sheet.PLAY_ON -> {
            val others = rememberOtherDevices()
            val sendTo: (app.materialbox.data.live.LiveDevice) -> Unit = { d ->
                val src = request.source
                val facts = src?.let { app.materialbox.data.StreamFacts.of(it) }
                val hint = src?.takeIf { it.addonName != "Downloaded" }?.let { app.materialbox.data.StreamHabit(it.addonName, facts?.quality, facts?.source) }
                sheet = null
                if (playOn(d, request.item, request.videoId, controller.state.value.positionMs, hint, container.live)) {
                    saveProgress(controller, request)
                    controller.pause()
                    RemoteSession.open(d.id, expand = true)
                    onExit()
                } else toast = "Couldn't reach ${d.name}"
            }
            SwitchDeviceDialog(current = null, devices = others, onPhone = { sheet = null }, onPick = sendTo, onDismiss = { sheet = null })
        }
        Sheet.SLEEP -> SleepSheet(sleep, sleepLeftMs, isShow = request.episode != null, onPick = { sleep = it; sheet = null; toast = it?.let { t -> if (t == SleepTimer.EndOfEpisode) "Pausing after this episode" else "Sleep timer set" } ?: "Sleep timer off" }) { sheet = null }
        Sheet.ENGINE -> EngineSheet(activeEngine, onPick = { switchEngine(it); sheet = null }) { sheet = null }
        null -> Unit
    }
}

/** Fullscreen or the portrait watch view. */
enum class PlayerMode { FULL, WATCH, MINI }

/** Per-gesture scratch values shared by the gesture zones. */
internal class DragHolder {
    var seekBase = 0L
    var seekTarget = 0L
    var down = false
    var levelStarted = false
    var startBrightness = 0.5f
    var startVolume = 0

    /** Scrub preview: a full-width swipe moves 90 seconds. */
    fun seekFeedback(controller: VideoController, fraction: Float): GestureFeedback {
        val s = controller.state.value
        val delta = (fraction * 90_000).toLong()
        val end = if (s.durationMs > 0) s.durationMs else Long.MAX_VALUE
        seekTarget = (seekBase + delta).coerceIn(0, end)
        val sign = if (delta >= 0) "+" else "−"
        return GestureFeedback(null, "$sign${abs(delta) / 1000} s  ·  ${formatTime(seekTarget)}", null)
    }
}

/**
 * Vertical swipes in a fullscreen side zone: brightness (left) or volume (right). Horizontal drags
 * here do nothing, and drags starting at the top or bottom edge are left to the system.
 */
@Composable
private fun Modifier.levelDrag(
    activity: ComponentActivity,
    audio: AudioManager,
    brightness: Boolean,
    holder: DragHolder,
    topEdgePx: Float,
    onFeedback: (GestureFeedback?) -> Unit,
): Modifier {
    val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    return axisLockedDrag(
        key = brightness,
        accept = { start, axis, _ -> axis == DragAxis.VERTICAL && start.y >= topEdgePx },
        onDrag = { _, _, total ->
            if (!holder.levelStarted) {
                holder.levelStarted = true
                holder.startBrightness = activity.window.attributes.screenBrightness.takeIf { it >= 0 } ?: 0.5f
                holder.startVolume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
            val travel = activity.window.decorView.height * 0.7f
            if (brightness) {
                val value = (holder.startBrightness - total.y / travel).coerceIn(0.01f, 1f)
                activity.window.attributes = activity.window.attributes.apply { screenBrightness = value }
                onFeedback(GestureFeedback(Icons.Rounded.BrightnessMedium, "${(value * 100).roundToInt()}%", value))
            } else {
                val value = (holder.startVolume - total.y / travel * maxVolume).roundToInt().coerceIn(0, maxVolume)
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, value, 0)
                val level = value.toFloat() / maxVolume
                onFeedback(GestureFeedback(Icons.AutoMirrored.Rounded.VolumeUp, "${(level * 100).roundToInt()}%", level))
            }
        },
        onEnd = { _, _, _ -> holder.levelStarted = false; onFeedback(null) },
        onCancel = { holder.levelStarted = false; onFeedback(null) },
    )
}

@Composable
private fun FeedbackBubble(feedback: GestureFeedback, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Color.Black.copy(alpha = 0.65f), MaterialTheme.shapes.extraLarge)
            .padding(horizontal = 24.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        feedback.icon?.let { Icon(it, null, tint = Color.White, modifier = Modifier.size(32.dp)) }
        Text(feedback.text, color = Color.White, style = MaterialTheme.typography.titleLarge)
        feedback.level?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.width(160.dp)) }
    }
}

/**
 * The picture. With ambient mode on, both engines draw into a TextureView (readable, so the glow can
 * sample it, reported through [onTexture]); otherwise into a SurfaceView, which is a little cheaper.
 */
@Composable
private fun VideoSurface(
    controller: VideoController,
    subtitleStyle: SubtitleStyle,
    ambient: Boolean,
    aspect: Float?,
    onTexture: (TextureView?) -> Unit,
) {
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                val view = if (ambient) {
                    LayoutInflater.from(ctx).inflate(R.layout.exo_texture_player, null) as PlayerView
                } else PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                view.apply {
                    player = controller.player
                    subtitleView?.let { applySubtitleStyle(it, subtitleStyle) }
                    onTexture(videoSurfaceView as? TextureView)
                }
            },
            update = { it.player = controller.player },
            onRelease = { onTexture(null) },
            modifier = Modifier.fillMaxSize(),
        )
        is MpvController -> AndroidView(
            factory = { ctx ->
                if (ambient) {
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private var surface: Surface? = null
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                surface = Surface(st).also { controller.attachSurface(it) }
                                controller.surfaceSizeChanged(width, height)
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) =
                                controller.surfaceSizeChanged(width, height)
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                controller.detachSurface()
                                surface?.release()
                                surface = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                        onTexture(this)
                    }
                } else SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.attachSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                            controller.surfaceSizeChanged(width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.detachSurface()
                    })
                }
            },
            onRelease = { onTexture(null) },
            // In ambient mode mpv's view takes the video's shape, so the bars stay clear for the glow.
            modifier = if (ambient && aspect != null) {
                Modifier.fillMaxSize().wrapContentSize(Alignment.Center).aspectRatio(aspect)
            } else Modifier.fillMaxSize(),
        )
    }
}

/** Soft, heavily blurred copy of the current frame behind the video. Smoothing happens in [GlowBlender]. */
@Composable
private fun AmbientGlow(frame: ImageBitmap?) {
    if (frame == null) return
    Image(
        bitmap = frame,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        modifier = Modifier
            .fillMaxSize()
            .blur(72.dp, BlurredEdgeTreatment.Unbounded)
            .graphicsLayer { alpha = 0.6f },
    )
}

/**
 * Smooths the glow over time: the running image moves 2% of the way per 100 ms (however often it's
 * sampled), so a scene change drifts in over about 5 seconds, like YouTube's ambient mode. Colours
 * drift instead of jumping, and a lone black snapshot (taken while a frame was being swapped) is
 * ignored. A real cut to black is accepted once it persists.
 */
internal class GlowBlender(private val weight: Float = 0.02f) {
    private var acc: FloatArray? = null
    private var w = 0
    private var h = 0
    private var darkStreak = 0

    fun add(frame: Bitmap, elapsedMs: Long = 100): Bitmap? {
        val fw = frame.width
        val fh = frame.height
        val px = IntArray(fw * fh)
        frame.getPixels(px, 0, fw, 0, 0, fw, fh)
        val current = acc
        // Start from the first real picture, not the black frame shown before playback begins.
        if (current == null || fw != w || fh != h || (lumaOf(current) < BLACK && luma(px) >= BLACK)) {
            darkStreak = 0
            w = fw; h = fh
            acc = FloatArray(px.size * 3).also { a -> px.forEachIndexed { i, c -> a.set(i, c) } }
            return render()
        }
        if (luma(px) < 0.02f * lumaOf(current)) {
            // Suddenly almost black: wait about half a second to see if it's a real fade.
            darkStreak += elapsedMs.toInt()
            if (darkStreak < DARK_MS_TO_ACCEPT) return null
        } else darkStreak = 0
        val step = if (elapsedMs == 100L) weight
            else 1f - Math.pow((1f - weight).toDouble(), elapsedMs.coerceIn(1, 2_000) / 100.0).toFloat()
        for (i in px.indices) {
            val c = px[i]
            val j = i * 3
            current[j] += (((c shr 16) and 0xFF) - current[j]) * step
            current[j + 1] += (((c shr 8) and 0xFF) - current[j + 1]) * step
            current[j + 2] += ((c and 0xFF) - current[j + 2]) * step
        }
        return render()
    }

    private fun FloatArray.set(i: Int, c: Int) {
        this[i * 3] = ((c shr 16) and 0xFF).toFloat()
        this[i * 3 + 1] = ((c shr 8) and 0xFF).toFloat()
        this[i * 3 + 2] = (c and 0xFF).toFloat()
    }

    private fun render(): Bitmap {
        val a = acc!!
        val out = IntArray(w * h) { i ->
            val j = i * 3
            (0xFF shl 24) or (a[j].toInt().coerceIn(0, 255) shl 16) or (a[j + 1].toInt().coerceIn(0, 255) shl 8) or a[j + 2].toInt().coerceIn(0, 255)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun luma(px: IntArray): Float =
        px.sumOf { ((it shr 16) and 0xFF) + ((it shr 8) and 0xFF) + (it and 0xFF) }.toFloat() / px.size

    private fun lumaOf(a: FloatArray): Float = a.sum() / (a.size / 3)

    private companion object {
        const val DARK_MS_TO_ACCEPT = 500
        /** Average channel sum below which a frame counts as black (out of 765). */
        const val BLACK = 6f
    }
}

/** A tiny snapshot of the picture (the view is sized to the video, so it's all picture). */
internal fun sampleFrame(view: TextureView): Bitmap? {
    if (!view.isAvailable || view.width <= 0 || view.height <= 0) return null
    val w = 48
    val h = (w * view.height / view.width.toFloat()).roundToInt().coerceAtLeast(1)
    return view.getBitmap(w, h)
}

/** Frosted glass over the video (blurs what's underneath; tinted so it reads even when it can't blur). */
@Composable
private fun Modifier.glass(haze: HazeState, shape: Shape): Modifier = this
    .clip(shape)
    .hazeBlur(HazeInput.Sources(haze), HazeMaterials.ultraThin(Color.Black))
    .border(1.dp, Color.White.copy(alpha = 0.14f), shape)

@Composable
private fun GlassIconButton(
    haze: HazeState,
    onClick: () -> Unit,
    size: Dp = 48.dp,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier.size(size).glass(haze, CircleShape).clickable(role = androidx.compose.ui.semantics.Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalContentColor provides Color.White) { content() } }
}

@Composable
private fun Controls(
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
private fun TrackSheet(
    title: String,
    controller: VideoController,
    type: TrackType,
    allowOff: Boolean,
    onPicked: (TrackType, TrackInfo?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Re-read after each pick so the selection mark moves.
    var version by remember { mutableIntStateOf(0) }
    val tracks = remember(version) { controller.tracks(type) }
    PlayerSheet(title, onDismiss) {
        if (tracks.isEmpty()) {
            Text(
                if (type == TrackType.SUBTITLE) "This stream has no subtitles." else "No audio tracks reported yet.",
                modifier = Modifier.padding(24.dp),
            )
            return@PlayerSheet
        }
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            if (allowOff) {
                item(key = "off") {
                    TrackRow("Off", null, selected = tracks.none { it.selected }) {
                        controller.selectTrack(type, null); onPicked(type, null); version++
                    }
                }
            }
            items(tracks, key = { it.id }) { track ->
                TrackRow(track.label, track.language, track.selected) {
                    controller.selectTrack(type, track.id); onPicked(type, track); version++
                }
            }
        }
    }
}

@Composable
private fun TrackRow(label: String, language: String?, selected: Boolean, onClick: () -> Unit) {
    ListItem(
        onClick = onClick,
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        supportingContent = language?.takeIf { it != label }?.let { { Text(it) } },
    ) { Text(label) }
}

private val SPEEDS = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

private fun speedLabel(speed: Float): String =
    (if (speed % 1f == 0f) "${speed.toInt()}" else "$speed".trimEnd('0')) + "×"

@Composable
private fun SpeedSheet(current: Float, onPick: (Float) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet("Playback speed", onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            items(SPEEDS) { s ->
                TrackRow(if (s == 1f) "Normal" else speedLabel(s), null, selected = s == current) { onPick(s) }
            }
        }
    }
}

@Composable
private fun SleepSheet(current: SleepTimer?, leftMs: Long?, isShow: Boolean, onPick: (SleepTimer?) -> Unit, onDismiss: () -> Unit) {
    val title = if (leftMs != null) "Sleep timer · ${(leftMs / 60_000) + 1} min left" else "Sleep timer"
    PlayerSheet(title, onDismiss) {
        LazyColumn(contentPadding = PaddingValues(bottom = 24.dp)) {
            item { TrackRow("Off", null, selected = current == null) { onPick(null) } }
            items(listOf(15, 30, 45, 60, 90)) { min ->
                TrackRow("$min minutes", null, selected = false) {
                    onPick(SleepTimer.At(System.currentTimeMillis() + min * 60_000L))
                }
            }
            item {
                TrackRow(if (isShow) "End of episode" else "End of film", null, selected = current == SleepTimer.EndOfEpisode) {
                    onPick(SleepTimer.EndOfEpisode)
                }
            }
        }
    }
}

@Composable
private fun EngineSheet(current: PlayerEngine, onPick: (PlayerEngine) -> Unit, onDismiss: () -> Unit) {
    PlayerSheet("Player", onDismiss) {
        Column(Modifier.padding(bottom = 24.dp)) {
            PlayerEngine.entries.forEach { engine ->
                ListItem(
                    onClick = { onPick(engine) },
                    leadingContent = { RadioButton(selected = engine == current, onClick = null) },
                    supportingContent = {
                        Text(
                            when (engine) {
                                PlayerEngine.MPV -> "Best for anime: styled subtitles, more codecs"
                                PlayerEngine.EXOPLAYER -> "Lighter, best Android integration"
                            }
                        )
                    },
                ) { Text(engine.label) }
            }
            Text(
                "Switching keeps your position. Defaults per content type are in Settings.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerSheet(title: String, onDismiss: () -> Unit, content: @Composable () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
        content()
    }
}

@Composable
private fun ErrorPanel(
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

private fun formatTime(ms: Long): String {
    val total = ms / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

private const val UP_NEXT_LEAD_MS = 30_000L
private const val MIN_UP_NEXT_DURATION_MS = 3 * 60_000L
private const val UP_NEXT_COUNTDOWN_S = 10

@Composable
private fun UpNextCard(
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

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun applySubtitleStyle(view: SubtitleView, style: SubtitleStyle) {
    val black = android.graphics.Color.BLACK
    val (edgeType, background) = when (style.edge) {
        SubEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE to android.graphics.Color.TRANSPARENT
        SubEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW to android.graphics.Color.TRANSPARENT
        SubEdge.BOX -> CaptionStyleCompat.EDGE_TYPE_NONE to 0xB3000000.toInt()
        SubEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE to android.graphics.Color.TRANSPARENT
    }
    view.setStyle(CaptionStyleCompat(style.color.argb.toInt(), background, android.graphics.Color.TRANSPARENT, edgeType, black, null))
    view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.sizePercent / 100f)
    view.setBottomPaddingFraction(style.bottomPercent / 100f)
    // Our style wins over colours/sizes embedded in plain subtitle files.
    view.setApplyEmbeddedFontSizes(false)
}
