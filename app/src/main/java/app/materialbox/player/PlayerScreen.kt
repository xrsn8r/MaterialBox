@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.foundation.layout.widthIn
import app.materialbox.ui.playOn
import app.materialbox.ui.rememberOtherDevices
import app.materialbox.ui.WatchTogetherSheet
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
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.foundation.layout.height
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import android.view.TextureView
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.ui.draw.clip
import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.EpisodeItem
import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.util.Rational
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.materialbox.data.PlayerEngine
import app.materialbox.data.WatchEntry
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import android.app.PendingIntent
import android.content.Intent
import android.graphics.Rect
import android.net.Uri
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession
import app.materialbox.data.StreamFacts
import app.materialbox.data.StreamHabit
import app.materialbox.data.live.LiveDevice
import app.materialbox.widget.ContinueWatchingWidget

internal enum class Sheet { SUBTITLES, AUDIO, ENGINE, SPEED, SLEEP, TOGETHER, PLAY_ON }

/** What a drag is doing once it has picked a direction. */
private enum class DragMode { NONE, SEEK, BRIGHTNESS, VOLUME }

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
    val pipHint = remember { arrayOfNulls<Rect>(1).let { a -> object { var value: Rect? get() = a[0]; set(v) { a[0] = v } } } }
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
    val onScreen = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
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
                ContinueWatchingWidget.refresh(context.applicationContext)
            }
        }
    }

    // Notification, lock-screen and headphone controls through a media session.
    val sessionPlayer = remember(controller) {
        SessionPlayer(
            controller,
            MediaMetadata.Builder()
                .setTitle(request.title)
                .setArtist(request.episodeLabel.ifBlank { null })
                .setArtworkUri((request.item.background ?: request.item.poster)?.let { Uri.parse(it) })
                .build(),
        )
    }
    DisposableEffect(sessionPlayer) {
        val launch = PendingIntent.getActivity(
            context, 0,
            Intent(context, activity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val session = runCatching {
            MediaSession.Builder(context, sessionPlayer)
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
            val jumped = prev != null && abs(s.positionMs - (prev.positionMs + if (prev.isPlaying) ((now - lastAt) * speed).toLong() else 0L)) > 2_000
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
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> if (activity.isInPictureInPictureMode) wasInPip = true
                Lifecycle.Event.ON_RESUME -> wasInPip = false
                Lifecycle.Event.ON_STOP -> if (wasInPip || activity.isInPictureInPictureMode) controller.pause()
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
                        alpha = 1f - (abs(dismissX.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 0.8f)
                    }
                    .shadow(8.dp * m, RoundedCornerShape(20.dp * m))
                    .clip(RoundedCornerShape(20.dp * m))
                    .then(
                        if (glass && m > 0f) Modifier.hazeBlur(
                            HazeInput.Sources(appHaze!!),
                            HazeMaterials.thin(MaterialTheme.colorScheme.surfaceContainer),
                        ) else Modifier
                    )
                    .background(lerp(Color.Black, if (glass) Color.Transparent else miniCard, m))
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
                    .background(lerp(Color.Black, Color.Transparent, m))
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
                            val rect = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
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
                AnimatedVisibility(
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

                AnimatedVisibility(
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

                AnimatedVisibility(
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
            val sendTo: (LiveDevice) -> Unit = { d ->
                val src = request.source
                val facts = src?.let { StreamFacts.of(it) }
                val hint = src?.takeIf { it.addonName != "Downloaded" }?.let { StreamHabit(it.addonName, facts?.quality, facts?.source) }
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

private const val UP_NEXT_LEAD_MS = 30_000L

private const val MIN_UP_NEXT_DURATION_MS = 3 * 60_000L
