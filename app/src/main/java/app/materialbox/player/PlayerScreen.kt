@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import app.materialbox.common.attempt
import app.materialbox.common.FeedbackBubble
import app.materialbox.common.scaledInsteadOfResized
import app.materialbox.ui.screens.StreamPickerSheet
import app.materialbox.ui.screens.DetailsViewModel
import app.materialbox.ui.components.UiState
import app.materialbox.data.model.StreamOption
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.WindowInsetsSides
import app.materialbox.ui.components.rememberTmdbArt
import app.materialbox.ui.components.TitleLogo
import app.materialbox.ui.LocalPureBlack
import app.materialbox.ui.rememberArtworkSeed
import app.materialbox.ui.colourSource
import app.materialbox.ui.Tones
import android.view.SurfaceView
import androidx.compose.ui.unit.DpSize
import app.materialbox.data.Downloads
import app.materialbox.ui.glassTint
import androidx.compose.foundation.layout.widthIn
import app.materialbox.ui.playOn
import app.materialbox.ui.rememberOtherDevices
import app.materialbox.ui.LocalStill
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.ui.draw.clipToBounds
import app.materialbox.data.model.MediaItem
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
    val controller = remember(request, attempt) {
        startEngine(context, container, request) { ui.toast = "mpv unavailable, using ExoPlayer" }
    }
    val state = controller.currentState()

    // The engine actually running (mpv may have fallen back to ExoPlayer).
    val activeEngine = controller.engine

    val motion = rememberPlayerMotion(ui, inPip = activity.isInPictureInPictureMode)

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

    // Read once per player: changing it mid-playback would rebuild the video view.
    val subtitleStyle = remember(controller) { container.playerPrefs.value.subtitleStyle }
    var surface by remember { mutableStateOf<SurfaceView?>(null) }
    var videoAspect by remember(controller) { mutableStateOf<Float?>(null) }
    val lifecycleState by activity.lifecycle.currentStateFlow.collectAsState()
    val onScreen = lifecycleState.isAtLeast(Lifecycle.State.STARTED)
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
    /** The button: looks for a stream first when none was found yet. */
    fun skipToNext() {
        val from = request.videoId
        motion.scope.launch {
            val next = upNext.find()
            // Another episode may have been picked meanwhile.
            if (request.videoId != from) return@launch
            if (next != null) playNext() else ui.toast = "No stream found for the next episode"
        }
    }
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

    // The other streams, for when this one is broken.
    val streams = rememberStreamSwitch(request, info.details ?: request.details)
    fun switchStream(option: StreamOption) {
        ui.sheet = null
        if (option.isSameAs(request.source) && controller.state.value.error == null) return
        container.appScope.launch { container.settings.rememberStreamChoice(option) }
        request = request.from(option, controller.state.value.positionMs)
        PlaybackHandoff.current = request
        ui.toast = "Switched stream"
    }

    // Plays another episode in place (resuming where it was left), keeping the engine and a similar stream.
    var loadingEpisode by remember { mutableStateOf<String?>(null) }
    fun playEpisode(ep: EpisodeItem) {
        val details = info.details ?: return
        if (ep.videoId == request.videoId || loadingEpisode != null) return
        loadingEpisode = ep.videoId
        motion.scope.launch {
            val next = try { attempt { PlaybackPlanner.forEpisode(container, request, details, ep) }.getOrNull() } finally { loadingEpisode = null }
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

    val inRoom = container.live.room.collectAsStateWithLifecycle().value != null
    val others = rememberOtherDevices()
    val frost = rememberFrost(surface, active = onScreen && motion.miniProgress == 0f && !motion.inPip && (ui.sheet != null || episodeActions != null || upNextVisible || activeSegment != null && skipMode == SkipMode.BUTTON))
    // The show's own colour, on the line and beside the picture.
    val seed = rememberArtworkSeed(request.item.colourSource)
    val pureBlack = LocalPureBlack.current
    val tones = remember(seed, pureBlack) { Tones.of(seed, pureBlack, phone = true) }

    val density = LocalDensity.current
    // How far the picture has moved over for the episodes.
    val aside = if (motion.full && !motion.inPip) motion.reveal.value else 0f
    // How far towards the mini-player (0 in settled fullscreen).
    val m = motion.miniProgress
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(lerp(Color.Black, tones.page, aside).copy(alpha = 1f - m))
            // Fullscreen covers the app: keep touches from reaching it. The mini-player leaves
            // everything around it usable.
            .then(if (motion.isMini) Modifier else Modifier.pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do { val event = awaitPointerEvent() } while (event.changes.any { it.pressed })
                }
            })
    ) {
        val screenW = maxWidth
        val screenH = maxHeight
        // Geometry: fullscreen fills the screen and the mini-player is a card above the nav bar. In between it's
        // interpolated with the drag, so the player follows the finger.
        val miniH = 64.dp
        val miniY = screenH - miniBottomAnimated - miniH
        fun lerpDp(a: Dp, b: Dp): Dp = a + (b - a) * m
        // With the episodes open the picture has the left of the screen (or the top, on an upright one).
        val wide = screenW > screenH
        val margin = videoSide()
        val asideW = if (wide) minOf(screenW * 0.6f, (screenH - 48.dp) * 16f / 9f) else screenW - 32.dp
        val asideH = asideW * 9f / 16f
        val asideX = if (wide) margin else 16.dp
        val asideY = if (wide) (screenH - asideH) / 2 else 48.dp
        fun open(a: Dp, b: Dp): Dp = a + (b - a) * aside
        val boxX = lerpDp(open(0.dp, asideX), miniSideAnimated)
        val boxY = lerpDp(open(0.dp, asideY), miniY)
        val boxW = lerpDp(open(screenW, asideW), screenW - miniSideAnimated * 2)
        val boxH = lerpDp(open(screenH, asideH), miniH)
        val corner = 20.dp * m + 24.dp * aside
        val videoW = lerpDp(boxW, miniH * 16f / 9f)
        val miniRangePx = with(density) { miniY.toPx() }.coerceAtLeast(1f)
        SideEffect { motion.miniRangePx = miniRangePx }
        val miniCard = MaterialTheme.colorScheme.surfaceContainerHigh
        // Frosted glass behind the mini-player card, like the nav bar.
        val glass = appHaze != null && Build.VERSION.SDK_INT >= 36
        val miniOutline = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)

        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier
                    .offset(boxX, boxY)
                    .size(boxW, boxH)
                    .graphicsLayer {
                        // A mini-player being swiped away.
                        translationX = motion.dismissX.value
                        translationY = motion.dismissY.value
                    }
                    .shadow(8.dp * m, RoundedCornerShape(corner))
                    .clip(RoundedCornerShape(corner))
                    .then(
                        if (glass && m > 0f) Modifier.hazeBlur(
                            HazeInput.Sources(appHaze!!),
                            HazeMaterials.thin(glassTint()),
                        ) else Modifier
                    )
                    .background(lerp(Color.Black, if (glass) Color.Transparent else miniCard, m))
                    .then(if (m > 0f) Modifier.border(1.dp, miniOutline.copy(alpha = miniOutline.alpha * m), RoundedCornerShape(corner)) else Modifier)
                    .background(lerp(Color.Black, Color.Transparent, m))
                    .clipToBounds()
            ) {
                // The picture (and glow) are the blur source for the glass controls. In the
                // mini-player it narrows to the card's left edge; it's never moved or rebuilt.
                Box(
                    Modifier.width(videoW).fillMaxHeight().background(Color.Black)
                        .pictureInPictureSource(activity, settled = (m == 0f || m == 1f) && (aside == 0f || aside == 1f))
                ) {
                    // While the player moves, the video keeps one size and is scaled to fit instead of resized: a
                    // resize every frame makes mpv rebuild its output each time, which stutters badly
                    // while it's playing. The real size is applied once the player settles.
                    val stillH = if (screenW > screenH) screenH else screenW * 9f / 16f
                    Box(Modifier.fillMaxSize().scaledInsteadOfResized(m > 0f && m < 1f || aside > 0f && aside < 1f, screenW, stillH)) {
                        // A view of its own for every video: mpv only loads one once it gets a surface.
                        key(controller) {
                            VideoSurface(controller, subtitleStyle) { surface = it }
                        }
                    }
                }

                if (!motion.inPip) when {
                    aside == 1f -> Unit
                    motion.full -> FullscreenGestures(activity, controller, motion, ui, videoAspect, DpSize(screenW, screenH), info.hasEpisodes)
                    else -> MiniPlayerGestures(controller, motion, onExit)
                }

                if (state.isBuffering && state.error == null && m == 0f) {
                    LoadingIndicator(Modifier.align(Alignment.Center).size(64.dp))
                }

                state.error?.takeIf { m == 0f }?.let { error ->
                    ErrorPanel(
                        message = error,
                        otherEngine = if (activeEngine == PlayerEngine.MPV) PlayerEngine.EXOPLAYER else PlayerEngine.MPV,
                        onSwitch = ::switchEngine,
                        onRetry = ::retry,
                        onStreams = { if (streams.possible) ui.sheet = Sheet.STREAMS else onExit() },
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                if (aside > 0f && state.error == null) SmallControls(state, tones.glow, aside, controller::togglePlay, controller::seekTo, motion::closeOverlay)

                ui.feedback?.let { FeedbackBubble(it, Modifier.background(Color.Black.copy(alpha = 0.65f), MaterialTheme.shapes.large), Modifier.align(Alignment.Center)) }
                if (m == 0f && aside == 0f) RoomBubbles(Modifier.align(Alignment.CenterEnd).padding(end = 16.dp, top = 56.dp).widthIn(max = 260.dp))

                ui.toast?.takeIf { m == 0f }?.let {
                    PlayerToast(it, Modifier.align(Alignment.TopCenter).padding(top = 48.dp))
                }

                // Out of the way of the controls while they're up.
                val showControls = ui.controlsVisible && !motion.inPip && state.error == null && ui.feedback == null && motion.reveal.value == 0f && m == 0f
                val lift by animateDpAsState(if (showControls) 124.dp else 28.dp, label = "lift")
                val cornerPadding = Modifier
                    .align(Alignment.BottomEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Vertical))
                    .padding(end = margin, bottom = lift)

                // Bottom right above the seek bar.
                SkipButton(
                    segment = activeSegment,
                    visible = activeSegment != null && skipMode == SkipMode.BUTTON && !motion.inPip && !upNextVisible && m == 0f && aside == 0f,
                    frost = frost,
                    onSkip = { activeSegment?.let { controller.seekTo(it.endMs) } },
                    onDismiss = { activeSegment?.let(skip::dismiss) },
                    modifier = cornerPadding,
                )

                AnimatedVisibility(
                    visible = upNextVisible && !motion.inPip && m == 0f && aside == 0f,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = cornerPadding,
                ) {
                    UpNextCard(
                        frost = frost,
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
                    visible = showControls,
                    enter = fadeIn(),
                    exit = fadeOut(),
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Controls(
                        title = request.title,
                        episode = request.episode?.title,
                        label = request.episodeLabel,
                        logo = { PlayingLogo(request.item) },
                        state = state,
                        glow = tones.glow,
                        moreOn = speed != 1f || sleep.timer != null || inRoom,
                        onMinimise = motion::minimise,
                        // Its page opens in the app, with this one playing on in the mini-player.
                        onTitle = { motion.minimise(); onOpen(info.details?.item ?: request.item) },
                        onEpisodes = if (info.hasEpisodes) motion::openEpisodes else null,
                        onNext = if (upNext.episode != null) ::skipToNext else null,
                        findingNext = upNext.loading,
                        onTogglePlay = { controller.togglePlay(); ui.interactions++ },
                        onSeek = { controller.seekTo(it); ui.interactions++ },
                        onSeekBy = { controller.seekBy(it); ui.interactions++ },
                        onOpen = { ui.sheet = it; ui.interactions++ },
                    )
                }

                if (m > 0f) MiniPlayerBar(
                    request, state, progress = m, videoWidth = videoW,
                    // Beside the compact nav bar there's only room for play/pause (swipe it away to close).
                    showClose = boxW >= 280.dp,
                    onTogglePlay = controller::togglePlay,
                    onClose = onExit,
                )
            }
        }

        if (aside > 0f) info.details?.let { d ->
            EpisodeList(
                d, request.videoId, loadingEpisode, info.progress, tones.lit, ::playEpisode, motion::closeOverlay,
                (if (wide) Modifier.padding(start = asideX + asideW + 20.dp, top = asideY.coerceAtMost(28.dp)) else Modifier.padding(top = asideY + asideH + 16.dp))
                    .fillMaxSize().padding(horizontal = if (wide) 0.dp else 16.dp).padding(end = if (wide) margin else 0.dp)
                    .graphicsLayer { alpha = aside; if (wide) translationX = (1f - aside) * 120.dp.toPx() else translationY = (1f - aside) * 120.dp.toPx() },
                onEpisodeActions = { episodeActions = it },
            )
        }
    }

    CompositionLocalProvider(LocalStill provides frost) {
        episodeActions?.let { ep ->
            val d = info.details ?: request.details
            if (d == null) episodeActions = null else {
                val season = d.seasons.firstOrNull { it.number == ep.season }?.episodes.orEmpty().sortedBy { it.number }
                EpisodeActionsSheet(
                    title = Episodes.label(d, ep) + " · " + ep.title,
                    about = ep.overview,
                    marks = episodeMarks(ep, season, info.progress.watched),
                    onMark = { mark -> container.appScope.launch { container.progress.setWatched(d.item, mark.episodes, mark.watched) } },
                    onDismiss = { episodeActions = null },
                )
            }
        }

        when (ui.sheet) {
            Sheet.SUBTITLES -> TrackSheet("Subtitles", controller, TrackType.SUBTITLE, allowOff = true, onPicked = ::rememberTrack) { ui.sheet = null }
            Sheet.AUDIO -> TrackSheet("Audio language", controller, TrackType.AUDIO, allowOff = false, onPicked = ::rememberTrack) { ui.sheet = null }
            Sheet.SPEED -> SpeedSheet(speed, onPick = { speed = it; ui.sheet = null }) { ui.sheet = null }
            Sheet.TOGETHER -> WatchTogetherSheet { ui.sheet = null }
            Sheet.PLAY_ON -> {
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
            Sheet.STREAMS -> {
                LaunchedEffect(streams) { streams.load(request.source) }
                StreamPickerSheet(
                    streams.sheet ?: DetailsViewModel.StreamSheet(EpisodeItem(request.videoId, 0, 0, ""), UiState.Loading),
                    title = "Switch stream", onDismiss = { ui.sheet = null }, onOpenSettings = onExit, onDownload = null, onChoose = ::switchStream,
                    onRetry = { motion.scope.launch { streams.load(request.source, again = true) } }, onShowAll = streams::showAll, files = true, playing = request.source,
                )
            }
            Sheet.SLEEP -> SleepSheet(sleep.timer, sleep.leftMs, isShow = request.episode != null, onPick = { ui.toast = sleep.set(it); ui.sheet = null }) { ui.sheet = null }
            Sheet.ENGINE -> EngineSheet(activeEngine, onPick = { switchEngine(it); ui.sheet = null }) { ui.sheet = null }
            Sheet.MORE -> MoreSheet(activeEngine, speed, sleep.leftMs, sleep.timer != null, inRoom, others.isNotEmpty(), streams.possible, onOpen = { ui.sheet = it }) { ui.sheet = null }
            null -> Unit
        }
    }
}

/** The title's logo, small, or its name. */
@Composable
private fun PlayingLogo(item: MediaItem) {
    val art = rememberTmdbArt(item)
    TitleLogo(
        item, item.logo ?: art?.logo, maxHeight = 44.dp, textStyle = MaterialTheme.typography.headlineSmall.copy(color = Color.White), textAlign = TextAlign.Start,
        alignment = Alignment.BottomStart, modifier = Modifier.widthIn(max = 190.dp),
    )
}
