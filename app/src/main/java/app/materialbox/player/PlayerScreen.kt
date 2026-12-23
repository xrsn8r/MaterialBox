@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import app.materialbox.data.Downloads
import app.materialbox.ui.glassTint
import app.materialbox.ui.LocalPowerSave
import androidx.compose.foundation.layout.widthIn
import app.materialbox.ui.playOn
import app.materialbox.ui.rememberOtherDevices
import app.materialbox.ui.WatchTogetherSheet
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.collectAsState
import app.materialbox.data.episodeMarks
import app.materialbox.ui.components.EpisodeActionsSheet
import android.os.Build
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.draw.shadow
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.TransformOrigin
import app.materialbox.data.model.MediaItem
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.foundation.layout.height
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.unit.Dp
import dev.chrisbanes.haze.HazeInput
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.blur.hazeBlur
import dev.chrisbanes.haze.blur.materials.HazeMaterials
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import android.view.TextureView
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clip
import app.materialbox.data.SkipMode
import app.materialbox.data.model.EpisodeItem
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.unit.dp
import app.materialbox.data.PlayerEngine
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlin.math.abs
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.Lifecycle
import app.materialbox.data.StreamFacts
import app.materialbox.data.StreamHabit
import app.materialbox.data.live.LiveDevice
import app.materialbox.widget.ContinueWatchingWidget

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

    val ui = remember { PlayerUi() }
    // Bumped by "Try again" to rebuild the player on the same stream.
    var attempt by remember { mutableIntStateOf(0) }
    val controller: VideoController = remember(request, attempt) {
        when (request.engine) {
            PlayerEngine.EXOPLAYER -> ExoController(context, container.http, request)
            // If libmpv can't initialise on this device, fall back instead of crashing.
            PlayerEngine.MPV -> runCatching { MpvController(context, request, container.playerPrefs.value) }.getOrElse {
                ui.toast = "mpv unavailable, using ExoPlayer"
                ExoController(context, container.http, request)
            }
        }
    }
    val state = controller.currentState()

    // The engine actually running (mpv may have fallen back to ExoPlayer).
    val activeEngine = if (controller is MpvController) PlayerEngine.MPV else PlayerEngine.EXOPLAYER

    val motion = rememberPlayerMotion(startMode, ui, inPip = activity.isInPictureInPictureMode)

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
        ui.toast = "Switched to ${engine.label}"
    }

    val powerSave = LocalPowerSave.current
    // Read once: it decides what kind of view the video is drawn in.
    val ambient = remember { container.playerPrefs.value.ambient }
    // Read once per player: changing it mid-playback would rebuild the video view.
    val subtitleStyle = remember(controller) { container.playerPrefs.value.subtitleStyle }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    val haze = rememberHazeState()
    var videoAspect by remember(controller) { mutableStateOf<Float?>(null) }
    val lifecycleState by activity.lifecycle.currentStateFlow.collectAsState()
    val onScreen = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
    // Only sampled where the glow shows (not in the mini-player), while the app is on screen.
    val glow = rememberAmbientGlow(controller, textureView, active = ambient && !powerSave && !motion.isMini && !motion.inPip && onScreen)
    MatchFrameRate(controller, textureView)

    val autoplay by container.settings.autoplayNext.collectAsStateWithLifecycle(initialValue = true)
    val skipMode by container.settings.skipMode.collectAsStateWithLifecycle(initialValue = SkipMode.BUTTON)

    // Speed carries over engine switches and Up Next within this viewing session.
    var speed by remember { mutableFloatStateOf(1f) }
    LaunchedEffect(controller, speed) { controller.setSpeed(speed) }

    ApplySavedTracks(controller, request)
    fun rememberTrack(type: TrackType, track: TrackInfo?) {
        val id = request.item.id
        container.appScope.launch { container.settings.rememberTrack(id, type, TrackMatcher.choiceFor(track)) }
    }

    // Skip opening/ending, and Up Next from the credits on.
    val skip = rememberSkipState(controller, request, state, skipMode) { ui.toast = it }
    val activeSegment = skip.active(state.positionMs)
    val upNext = rememberUpNext(request, state, skip.segments)
    val upNextVisible = upNext.visible(state, skip.segments)
    fun playNext() {
        val next = upNext.request ?: return
        PlaybackHandoff.current = next
        request = next
        ui.controlsVisible = false
    }
    // Remote control, "Playing on …" for other devices, and Watch Together.
    LiveBridge(
        controller = controller,
        request = request,
        skipLabel = activeSegment?.kind?.label,
        onSkip = { activeSegment?.let { controller.seekTo(it.endMs) } },
        onSwitch = { next -> PlaybackHandoff.current = next; request = next },
        onStop = onExit,
        onToast = { ui.toast = it },
    )
    var countdown by remember(request.videoId) { mutableIntStateOf(UpNextRules.COUNTDOWN_S) }
    val sleep = rememberSleepState(controller, state.ended, onToast = { ui.toast = it }, onEpisodeStopped = { upNext.dismissed = true })
    LaunchedEffect(upNextVisible, autoplay, upNext.request, state.isPlaying, state.ended, sleep.timer) {
        if (!upNextVisible || !autoplay || upNext.request == null || sleep.stopsAfterEpisode) return@LaunchedEffect
        // Count down while playing; once the episode has ended, finish the countdown regardless.
        while (countdown > 0) {
            delay(1_000)
            if (controller.state.value.isPlaying || controller.state.value.ended) countdown--
        }
        playNext()
    }

    PlayerWindow(activity, motion, keepAwake = state.isPlaying || (state.isBuffering && state.error == null && !state.ended))
    KeepProgress(controller, request) {
        ContinueWatchingWidget.refresh(context.applicationContext)
    }

    PlayerMediaSession(activity, controller, request, speed)
    PauseWhenPipCloses(activity, controller)

    // Auto-hide controls 4 s after the last interaction while playing (not while a sheet is open).
    LaunchedEffect(ui.controlsVisible, ui.interactions, state.isPlaying, ui.sheet) {
        if (ui.controlsVisible && state.isPlaying && ui.sheet == null) {
            delay(4_000)
            ui.controlsVisible = false
        }
    }
    LaunchedEffect(ui.toast) {
        if (ui.toast != null) {
            delay(2_000)
            ui.toast = null
        }
    }

    val info = rememberWatchInfo(request)

    // Plays another episode in place (resuming where it was left), keeping the engine and a similar stream.
    var loadingEpisode by remember { mutableStateOf<String?>(null) }
    fun playEpisode(ep: EpisodeItem) {
        val details = info.details ?: return
        if (ep.videoId == request.videoId || loadingEpisode != null) return
        loadingEpisode = ep.videoId
        motion.scope.launch {
            val next = PlaybackPlanner.forEpisode(container, request, details, ep)
            loadingEpisode = null
            if (next == null) {
                ui.toast = "No stream found for episode ${ep.number}"
                return@launch
            }
            PlaybackHandoff.current = next
            request = next
            ui.controlsVisible = false
            motion.reveal.animateTo(0f)
        }
    }

    // Long-press on an episode: mark it, up to it, or the season watched.
    var episodeActions by remember { mutableStateOf<EpisodeItem?>(null) }
    episodeActions?.let { ep ->
        val d = info.details ?: request.details
        if (d == null) episodeActions = null else {
            val season = d.seasons.firstOrNull { it.number == ep.season }?.episodes.orEmpty().sortedBy { it.number }
            EpisodeActionsSheet(
                title = Episodes.label(d, ep) + " · " + ep.title,
                marks = episodeMarks(ep, season, info.progress.watched),
                onMark = { mark -> container.appScope.launch { container.progress.setWatched(d.item, mark.episodes, mark.watched) } },
                onDismiss = { episodeActions = null },
            )
        }
    }

    BackHandler(enabled = !motion.inPip && motion.mode != PlayerMode.MINI) { motion.back() }

    // Video shape, for sizing the fullscreen side zones to the real pillarbox bars.
    LaunchedEffect(controller, onScreen) {
        if (!onScreen) return@LaunchedEffect
        while (true) {
            controller.videoAspect()?.let { videoAspect = it }
            delay(if (videoAspect == null) 300 else 5_000)
        }
    }

    // Tell the app underneath whether it's covered (it pauses its own animations then).
    DisposableEffect(motion.isMini) {
        PlayerSession.covering = !motion.isMini
        onDispose { PlayerSession.covering = false }
    }

    val density = LocalDensity.current
    // How far towards the mini-player (0 in fullscreen and the settled watch view).
    val m = motion.miniProgress
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(if (motion.full) Color.Black else MaterialTheme.colorScheme.surface.copy(alpha = 1f - m))
            // Fullscreen and the watch view cover the app: keep touches from reaching it. The
            // mini-player leaves everything around it usable.
            .then(if (motion.isMini) Modifier else Modifier.pointerInput(Unit) {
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
        SideEffect { motion.expandRangePx = expandRangePx }

        // Geometry: fullscreen fills the screen; the watch view pins a 16:9 player under the status
        // bar; the mini-player is a card above the nav bar. Between watch and mini it's interpolated
        // with the drag, so the player follows the finger.
        val watchH = basePlayerH + (screenH - statusTop - basePlayerH) * motion.expand.value
        val miniH = 64.dp
        val miniY = screenH - miniBottomAnimated - miniH
        fun lerpDp(a: Dp, b: Dp): Dp = a + (b - a) * m
        val boxX = if (motion.full) 0.dp else lerpDp(0.dp, miniSideAnimated)
        val boxY = if (motion.full) 0.dp else lerpDp(statusTop, miniY)
        val boxW = if (motion.full) screenW else lerpDp(screenW, screenW - miniSideAnimated * 2)
        val boxH = if (motion.full) screenH else lerpDp(watchH, miniH)
        val videoW = if (motion.full) boxW else lerpDp(boxW, miniH * 16f / 9f)
        val miniRangePx = with(density) { (miniY - statusTop).toPx() }.coerceAtLeast(1f)
        SideEffect { motion.miniRangePx = miniRangePx }
        val miniCard = MaterialTheme.colorScheme.surfaceContainerHigh
        // Frosted glass behind the mini-player card, like the nav bar.
        val glass = appHaze != null && Build.VERSION.SDK_INT >= 36
        val miniOutline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)

        Box(Modifier.fillMaxSize()) {
            // Black strip behind the status bar in the watch view (gone in fullscreen and mini).
            Box(Modifier.fillMaxWidth().height(if (motion.full) 0.dp else statusTop * (1f - m)).background(Color.Black))
            if (ambient && !powerSave && !motion.full) WatchGlow(glow, statusTop + basePlayerH, visible = (1f - m) * (1f - motion.expand.value))
            Box(
                Modifier
                    .offset(boxX, boxY)
                    .size(boxW, boxH)
                    .graphicsLayer {
                        // A mini-player being swiped away.
                        translationX = motion.dismissX.value
                        translationY = motion.dismissY.value
                        alpha = 1f - (abs(motion.dismissX.value) / size.width.coerceAtLeast(1f)).coerceIn(0f, 0.8f)
                    }
                    .shadow(8.dp * m, RoundedCornerShape(20.dp * m))
                    .clip(RoundedCornerShape(20.dp * m))
                    .then(
                        if (glass && m > 0f) Modifier.hazeBlur(
                            HazeInput.Sources(appHaze!!),
                            HazeMaterials.thin(glassTint()),
                        ) else Modifier
                    )
                    .background(lerp(Color.Black, if (glass) Color.Transparent else miniCard, m))
                    .then(if (m > 0f) Modifier.border(1.dp, miniOutline.copy(alpha = miniOutline.alpha * m), RoundedCornerShape(20.dp * m)) else Modifier)
                    .graphicsLayer {
                        // Swiping down in fullscreen: the picture shrinks and follows the finger.
                        val c = motion.collapse.value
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
                        .pictureInPictureSource(activity, settled = m == 0f || m == 1f)
                ) {
                    if (ambient && !powerSave && m < 1f) AmbientGlow(glow, visible = 1f - m)
                    // While the player is moving between the watch view and the mini-player (or growing),
                    // the video keeps the watch view's size and is scaled to fit instead of resized: a
                    // resize every frame makes mpv rebuild its output each time, which stutters badly
                    // while it's playing. The real size is applied once the player settles.
                    val transitioning = !motion.full && ((m > 0f && m < 1f) || (motion.expand.value > 0f && motion.expand.value < 1f))
                    Box(Modifier.fillMaxSize().scaledInsteadOfResized(transitioning, screenW, basePlayerH)) {
                        VideoSurface(controller, subtitleStyle, ambient, videoAspect) { textureView = it }
                    }
                }

                if (!motion.inPip) when {
                    motion.full -> FullscreenGestures(activity, controller, motion, ui, videoAspect, info.hasEpisodes)
                    motion.isMini -> MiniPlayerGestures(controller, motion, onExit)
                    else -> WatchViewGestures(controller, motion, ui)
                }

                if (state.isBuffering && state.error == null && m == 0f) {
                    LoadingIndicator(Modifier.align(Alignment.Center).size(if (motion.full) 64.dp else 48.dp))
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

                ui.feedback?.let { FeedbackBubble(it, Modifier.align(Alignment.Center)) }
                if (m == 0f) RoomBubbles(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, top = 56.dp).widthIn(max = 260.dp))

                ui.toast?.takeIf { m == 0f }?.let {
                    PlayerToast(it, Modifier.align(Alignment.TopCenter).padding(top = if (motion.full) 48.dp else 12.dp))
                }

                val cornerPadding = Modifier
                    .align(Alignment.BottomEnd)
                    .then(if (motion.full) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier)
                    .padding(end = if (motion.full) 24.dp else 12.dp, bottom = if (motion.full) 112.dp else 16.dp)

                // Bottom right above the seek bar.
                SkipButton(
                    segment = activeSegment,
                    visible = activeSegment != null && skipMode == SkipMode.BUTTON && !motion.inPip && !upNextVisible && m == 0f &&
                        // The small watch-view player has no room for both: the controls win while they show.
                        (motion.full || !ui.controlsVisible),
                    large = motion.full,
                    haze = haze,
                    onSkip = { activeSegment?.let { controller.seekTo(it.endMs) } },
                    onDismiss = { activeSegment?.let(skip::dismiss) },
                    modifier = cornerPadding,
                )

                AnimatedVisibility(
                    // The watch view shows Up Next in its list instead (there's no room on the small player).
                    visible = upNextVisible && !motion.inPip && motion.full,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = if (motion.full) cornerPadding else Modifier.align(Alignment.BottomEnd).padding(end = 8.dp, bottom = 8.dp),
                ) {
                    UpNextCard(
                        episode = upNext.episode,
                        label = upNext.label,
                        loading = upNext.loading,
                        failed = upNext.failed,
                        countdown = if (autoplay && upNext.request != null && !sleep.stopsAfterEpisode) countdown else null,
                        onPlay = ::playNext,
                        onDismiss = { upNext.dismissed = true },
                    )
                }

                AnimatedVisibility(
                    visible = ui.controlsVisible && !motion.inPip && state.error == null && ui.feedback == null && motion.collapse.value == 0f && motion.reveal.value == 0f && m == 0f,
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
                        sleepActive = sleep.timer != null,
                        haze = haze,
                        compact = !motion.full,
                        // In fullscreen, back steps down to the watch view; from there it leaves.
                        onBack = { motion.back() },
                        onToggleFullscreen = { motion.toggleFullscreen() },
                        onTogglePlay = { controller.togglePlay(); ui.interactions++ },
                        onSeek = { controller.seekTo(it); ui.interactions++ },
                        onSeekBy = { controller.seekBy(it); ui.interactions++ },
                        onOpen = { ui.sheet = it; ui.interactions++ },
                    )
                }

                if (m > 0f && !motion.full) MiniPlayerBar(
                    request, state, progress = m, videoWidth = videoW,
                    // Beside the compact nav bar there's only room for play/pause (swipe it away to close).
                    showClose = boxW >= 280.dp,
                    onTogglePlay = controller::togglePlay,
                    onClose = onExit,
                )
            }

            if (!motion.full && m < 1f) {
                WatchContent(
                    item = info.details?.item ?: request.item,
                    data = WatchData(info.details, info.suggestions),
                    actions = rememberWatchActions(request, info, ui),
                    upNext = if (upNextVisible) WatchUpNext(
                        episode = upNext.episode,
                        label = upNext.label,
                        loading = upNext.loading,
                        failed = upNext.failed,
                        countdown = if (autoplay && upNext.request != null && !sleep.stopsAfterEpisode) countdown else null,
                        onPlay = ::playNext,
                        onDismiss = { upNext.dismissed = true },
                    ) else null,
                    currentVideoId = request.videoId,
                    loadingVideoId = loadingEpisode,
                    progress = info.progress,
                    onPlayEpisode = ::playEpisode,
                    onEpisodeActions = { episodeActions = it },
                    // Leaving for another title keeps this one playing in the mini-player.
                    onOpen = { item -> motion.toMini(); onOpen(item) },
                    modifier = Modifier
                        .offset(y = statusTop + watchH)
                        .fillMaxWidth()
                        .height((screenH - statusTop - watchH).coerceAtLeast(0.dp))
                        .graphicsLayer {
                            alpha = (1f - motion.expand.value) * (1f - motion.mini.value)
                            translationY = motion.mini.value * 96.dp.toPx()
                        },
                )
            }
        }

        if (motion.full && !motion.inPip && motion.reveal.value > 0f) EpisodeOverlay(
            motion, info,
            currentVideoId = request.videoId,
            loadingVideoId = loadingEpisode,
            onPlayEpisode = ::playEpisode,
            onEpisodeActions = { episodeActions = it },
        )
    }

    when (ui.sheet) {
        Sheet.SUBTITLES -> TrackSheet("Subtitles", controller, TrackType.SUBTITLE, allowOff = true, onPicked = ::rememberTrack) { ui.sheet = null }
        Sheet.AUDIO -> TrackSheet("Audio language", controller, TrackType.AUDIO, allowOff = false, onPicked = ::rememberTrack) { ui.sheet = null }
        Sheet.SPEED -> SpeedSheet(speed, onPick = { speed = it; ui.sheet = null }) { ui.sheet = null }
        Sheet.TOGETHER -> WatchTogetherSheet { ui.sheet = null }
        Sheet.PLAY_ON -> {
            val others = rememberOtherDevices()
            val sendTo: (LiveDevice) -> Unit = { d ->
                val src = request.source
                val facts = src?.let { StreamFacts.of(it) }
                val hint = src?.takeIf { it.addonName != Downloads.SOURCE }?.let { StreamHabit(it.addonName, facts?.quality, facts?.source) }
                ui.sheet = null
                if (playOn(d, request.item, request.videoId, controller.state.value.positionMs, hint, container.live)) {
                    controller.pause()
                    RemoteSession.open(d.id, expand = true)
                    onExit()
                } else ui.toast = "Couldn't reach ${d.name}"
            }
            SwitchDeviceDialog(current = null, devices = others, onPhone = { ui.sheet = null }, onPick = sendTo, onDismiss = { ui.sheet = null })
        }
        Sheet.SLEEP -> SleepSheet(sleep.timer, sleep.leftMs, isShow = request.episode != null, onPick = { ui.toast = sleep.set(it); ui.sheet = null }) { ui.sheet = null }
        Sheet.ENGINE -> EngineSheet(activeEngine, onPick = { switchEngine(it); ui.sheet = null }) { ui.sheet = null }
        null -> Unit
    }
}
