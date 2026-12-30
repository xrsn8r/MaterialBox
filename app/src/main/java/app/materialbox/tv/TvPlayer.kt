package app.materialbox.tv

import androidx.compose.material.icons.rounded.Refresh
import app.materialbox.ui.components.UiState
import app.materialbox.player.from
import app.materialbox.player.isSameAs
import app.materialbox.player.rememberStreamSwitch
import app.materialbox.player.askAddons
import app.materialbox.player.FindStreams
import androidx.compose.material.icons.rounded.Layers
import app.materialbox.player.DrawsOnSurface
import androidx.compose.runtime.key
import android.content.Context
import app.materialbox.AppContainer
import app.materialbox.player.PlaybackPlanner
import app.materialbox.player.engine
import app.materialbox.player.startEngine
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
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import androidx.compose.runtime.mutableLongStateOf
import app.materialbox.data.SkipSegment
import app.materialbox.data.SubtitleStyle
import app.materialbox.data.model.MediaKind
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.LanguageOptions
import app.materialbox.player.ExoController
import app.materialbox.player.LiveBridge
import app.materialbox.player.RoomBubbles
import app.materialbox.player.MpvController
import app.materialbox.player.PlaybackRequest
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
 * show the controls. Back undoes a seek that hasn't happened yet, hides the controls, then leaves.
 */
@Composable
fun TvPlayer(
    initial: PlaybackRequest,
    onExit: () -> Unit,
    /** Replaced in tests, which have no video to play and no addons to ask. */
    start: (Context, AppContainer, PlaybackRequest, onFallback: () -> Unit) -> VideoController = { c, app, r, fallback -> startEngine(c, app, r, lowPower = true, fallback) },
    findNext: suspend (AppContainer, PlaybackRequest) -> PlaybackRequest? = PlaybackPlanner::next,
    findStreams: FindStreams = askAddons,
) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var request by remember { mutableStateOf(initial) }
    var toast by remember { mutableStateOf<String?>(null) }

    var tries by remember { mutableIntStateOf(0) }
    val controller = remember(request, tries) {
        start(context, container, request) { toast = "mpv unavailable, using ExoPlayer" }
    }
    val state = controller.currentState()
    val activeEngine = controller.engine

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

    /** The same stream again, from where it stopped. */
    fun retry() {
        val pos = controller.state.value.positionMs
        if (pos > 0) request = request.copy(startPositionMs = pos)
        tries++
    }
    // A stream that failed because the connection dropped goes on by itself once it's back.
    LaunchedEffect(state.error, controller) {
        if (state.error != null && !container.network.online.value) {
            container.network.online.first { it }
            delay(1_000)
            retry()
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
    val upNext = rememberUpNext(request, state, skip.segments, findNext)
    // Played on OK, or by itself when the episode ends.
    fun playNext() { upNext.request?.let { request = it } }
    /** The same, at any moment: finds a stream first when there's none yet. */
    fun goToNext() {
        if (upNext.request != null) return playNext()
        if (upNext.episode == null || upNext.loading) return
        val from = request.videoId
        scope.launch {
            toast = "Finding the next episode…"
            val found = upNext.find()
            // The phone's remote may have started something else meanwhile.
            if (request.videoId != from) return@launch
            if (found != null) playNext() else toast = "No stream found for the next episode"
        }
    }
    LaunchedEffect(state.ended) {
        if (!state.ended) return@LaunchedEffect
        if (upNext.episode == null || !UpNextRules.longEnough(state.durationMs)) onExit()
        else if (autoplay) {
            // Still looking for the next stream: wait for it briefly.
            if (withTimeoutOrNull(10_000) { upNext.find() } != null) playNext() else onExit()
        }
    }
    val showUpNext = upNext.request != null && upNext.visible(state, skip.segments)
    val offersSkip = activeSegment != null && skipMode == SkipMode.BUTTON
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
    var menu by remember { mutableStateOf(false) }
    // The other streams, for when this one is broken.
    var streamsOpen by remember { mutableStateOf(false) }
    val streams = rememberStreamSwitch(request, request.details, findStreams)
    val streamsFocus = remember { FocusRequester() }
    val broken = state.error != null
    var seek by remember { mutableStateOf<TvSeek?>(null) }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    // Subtitle size is the saved setting; the timing belongs to this one file.
    val savedStyle = remember(controller) { container.playerPrefs.value.subtitleStyle }
    var subtitleStyle by remember(controller) { mutableStateOf(savedStyle) }
    var subtitleDelay by remember(request.url) { mutableLongStateOf(0L) }
    LaunchedEffect(controller, subtitleDelay) { controller.setSubtitleDelay(subtitleDelay) }

    fun show() { controlsVisible = true; interaction++ }
    fun hide() { controlsVisible = false; menu = false; streamsOpen = false; runCatching { rootFocus.requestFocus() } }

    LaunchedEffect(controlsVisible, interaction, state.isPlaying, menu, streamsOpen, seek) {
        if (controlsVisible && state.isPlaying && !menu && !streamsOpen && seek == null) {
            delay(5_000)
            hide()
        }
    }
    // Also for a new episode: the button that started it may be gone, and something has to hear the remote.
    LaunchedEffect(controlsVisible, request.videoId) {
        delay(50)
        runCatching {
            when {
                controlsVisible -> playFocus.requestFocus()
                offersSkip || showUpNext -> actionFocus.requestFocus()
                else -> rootFocus.requestFocus()
            }
        }
    }
    // Skip / Up Next buttons take focus when they appear with the controls hidden, so OK presses them.
    LaunchedEffect(offersSkip, showUpNext) {
        if (!controlsVisible) runCatching { if (offersSkip || showUpNext) actionFocus.requestFocus() else rootFocus.requestFocus() }
    }
    LaunchedEffect(toast) { if (toast != null) { delay(2_500); toast = null } }
    // Jumps a moment after the last press, or at once with OK.
    LaunchedEffect(seek) {
        val s = seek ?: return@LaunchedEffect
        if (!s.committed) { delay(700); seek = s.copy(committed = true); return@LaunchedEffect }
        controller.seekTo(s.to)
        delay(300) // until the player reports the new position
        seek = null
    }

    val otherEngine = if (activeEngine == PlayerEngine.MPV) PlayerEngine.EXOPLAYER else PlayerEngine.MPV
    fun switchEngine() {
        request = request.copy(engine = otherEngine, startPositionMs = controller.state.value.positionMs.takeIf { it > 0 } ?: request.startPositionMs)
        toast = "Switched to ${otherEngine.label}"
    }
    var listWasOpen by remember { mutableStateOf(false) }

    fun seekStep(forward: Boolean, repeat: Int) {
        seek = TvSeek.step(seek, state.positionMs, state.durationMs, forward, repeat)
    }
    fun commitSeek(): Boolean {
        val s = seek?.takeIf { !it.committed } ?: return false
        seek = s.copy(committed = true)
        return true
    }

    BackHandler {
        when {
            seek?.committed == false -> seek = null
            menu -> { menu = false; interaction++ }
            streamsOpen -> { streamsOpen = false; interaction++ }
            broken -> onExit()
            activeSegment != null && skipMode == SkipMode.BUTTON && !controlsVisible -> {
                skip.dismiss(activeSegment); runCatching { rootFocus.requestFocus() }
            }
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
                    Key.MediaNext -> { if (ev.type == KeyEventType.KeyDown) goToNext(); return@onPreviewKeyEvent true }
                }
                // The list of streams, and the buttons shown when one is broken, handle the remote themselves.
                if (streamsOpen || broken) return@onPreviewKeyEvent false
                val ok = ev.key == Key.DirectionCenter || ev.key == Key.Enter || ev.key == Key.NumPadEnter
                if (!controlsVisible && ok && ev.type == KeyEventType.KeyDown && commitSeek()) return@onPreviewKeyEvent true
                if (controlsVisible) {
                    if (ev.type == KeyEventType.KeyDown) interaction++
                    return@onPreviewKeyEvent false
                }
                // Controls hidden: OK starts the next episode, whatever has focus. Skip and its X handle it themselves.
                if (ok && showUpNext) {
                    if (ev.type == KeyEventType.KeyDown && native.repeatCount == 0) playNext()
                    return@onPreviewKeyEvent true
                }
                if (offersSkip) {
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
        // A view of its own for every video: mpv only loads one once it gets a surface.
        key(controller) { TvVideoSurface(controller, subtitleStyle) }

        if (state.isBuffering && !state.ended && state.error == null) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).size(56.dp), color = Color.White)
        }
        state.error?.takeIf { !streamsOpen }?.let {
            Column(Modifier.align(Alignment.Center).background(Color.Black.copy(alpha = 0.7f), MaterialTheme.shapes.large).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Playback failed", style = MaterialTheme.typography.titleLarge, color = Color.White)
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.8f), maxLines = 3)
                Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (streams.possible) TvButton("Switch stream", Icons.Rounded.Layers, primary = true, modifier = Modifier.focusRequester(streamsFocus)) { streamsOpen = true }
                    TvButton("Try again", Icons.Rounded.Refresh, onClick = ::retry)
                    TvButton("Use ${otherEngine.label}", Icons.Rounded.SwapHoriz, modifier = if (streams.possible) Modifier else Modifier.focusRequester(streamsFocus), onClick = ::switchEngine)
                }
            }
        }
        // The buttons on a broken stream take the remote, and closing the list goes back to the button that opened it.
        LaunchedEffect(broken, streamsOpen) {
            val closed = listWasOpen && !streamsOpen
            listWasOpen = streamsOpen
            if (streamsOpen || !broken && !closed) return@LaunchedEffect
            delay(60)
            runCatching { (if (broken || controlsVisible) streamsFocus else rootFocus).requestFocus() }
        }

        // Seeking while the controls are hidden. Kept while it fades out.
        var lastSeek by remember { mutableStateOf<TvSeek?>(null) }
        seek?.let { lastSeek = it }
        AnimatedVisibility(seek != null && !controlsVisible, Modifier.align(Alignment.BottomCenter), enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxWidth().background(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f)))) {
                SeekBar(state.positionMs, state.durationMs, lastSeek, skip.segments, Modifier.padding(start = TvSideMargin, end = TvSideMargin, top = 72.dp, bottom = TvTopMargin + 8.dp), focused = false)
            }
        }

        AnimatedVisibility(controlsVisible && !menu && !streamsOpen && !broken, enter = fadeIn(), exit = fadeOut()) {
            Controls(
                request = request,
                position = state.positionMs,
                seek = seek,
                segments = skip.segments,
                duration = state.durationMs,
                playing = state.isPlaying,
                engine = activeEngine,
                hasNext = upNext.episode != null,
                playFocus = playFocus,
                menuFocus = menuFocus,
                onToggle = { controller.togglePlay(); interaction++ },
                onSeek = ::seekStep,
                onCommit = ::commitSeek,
                onMenu = { menu = true },
                onNext = ::goToNext,
                onSwitchEngine = ::switchEngine,
                streamsFocus = streamsFocus,
                onStreams = if (streams.possible) ({ streamsOpen = true }) else null,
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
        if (action != null && !menu && !streamsOpen && !broken) {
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

        if (streamsOpen) request.details?.let { details ->
            LaunchedEffect(streams) { streams.load(request.source) }
            val found = streams.sheet
            StreamPanel(details, found?.episode ?: request.episode ?: return@let, found?.state ?: UiState.Loading, noAddons = false, playing = request.source, onPick = { option ->
                streamsOpen = false
                if (!option.isSameAs(request.source) || broken) {
                    container.appScope.launch { container.settings.rememberStreamChoice(option) }
                    request = request.from(option, controller.state.value.positionMs)
                    toast = "Switched stream"
                }
            })
        }

        if (menu) {
            // Changes show in the list as soon as the player has made them.
            var tracks by remember { mutableStateOf(TrackType.entries.associateWith { controller.tracks(it) }) }
            LaunchedEffect(controller) { while (true) { delay(400); tracks = TrackType.entries.associateWith { controller.tracks(it) } } }
            val languages by container.settings.defaultLanguages.collectAsStateWithLifecycle(initialValue = DefaultLanguages())
            val anime = request.item.kind == MediaKind.ANIME
            TvTrackMenu(
                audio = TrackMatcher.arrange(tracks[TrackType.AUDIO].orEmpty(), LanguageOptions.choice(languages.audio(anime))?.language),
                subtitles = TrackMatcher.arrange(tracks[TrackType.SUBTITLE].orEmpty(), LanguageOptions.choice(languages.subs(anime))?.language),
                sizePercent = subtitleStyle.sizePercent,
                delayMs = subtitleDelay,
                onPick = { type, track ->
                    controller.selectTrack(type, track?.id)
                    container.appScope.launch { container.settings.rememberTrack(request.item.id, type, TrackMatcher.choiceFor(track)) }
                },
                onSize = { size ->
                    subtitleStyle = subtitleStyle.copy(sizePercent = size)
                    controller.setSubtitleSize(size)
                    val style = subtitleStyle
                    container.appScope.launch { container.settings.setSubtitleStyle(style) }
                },
                onDelay = { subtitleDelay = it },
            )
        }
        // Closing the menu goes back to its button.
        var menuWasOpen by remember { mutableStateOf(false) }
        LaunchedEffect(menu) {
            if (menuWasOpen && !menu && controlsVisible) { delay(50); runCatching { menuFocus.requestFocus() } }
            menuWasOpen = menu
        }

        RoomBubbles(Modifier.align(Alignment.CenterEnd).padding(end = 32.dp).widthIn(max = 320.dp))
        toast?.let {
            Text(it, color = Color.White, style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = TvTopMargin + 8.dp)
                    .background(Color.Black.copy(alpha = 0.75f), CircleShape).padding(horizontal = 18.dp, vertical = 10.dp))
        }
    }
    LaunchedEffect(Unit) { runCatching { playFocus.requestFocus() } }
}

private val hiddenKeys = setOf(Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.DirectionLeft, Key.DirectionRight, Key.DirectionUp, Key.DirectionDown)

/** SurfaceView for both engines: the cheapest path, and the one that lets the TV's hardware compose video. */
@OptIn(UnstableApi::class)
@Composable
private fun TvVideoSurface(controller: VideoController, style: SubtitleStyle) {
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    isFocusable = false
                    player = controller.player
                }
            },
            update = { view -> view.player = controller.player; view.subtitleView?.let { applySubtitleStyle(it, style) } },
            modifier = Modifier.fillMaxSize(),
        )
        is DrawsOnSurface -> AndroidView(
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
    seek: TvSeek? = null,
    segments: List<SkipSegment> = emptyList(),
    duration: Long,
    playing: Boolean,
    engine: PlayerEngine,
    hasNext: Boolean,
    playFocus: FocusRequester,
    menuFocus: FocusRequester = remember { FocusRequester() },
    onToggle: () -> Unit,
    /** Forward or back, and how long the button has been held. */
    onSeek: (Boolean, Int) -> Unit,
    /** Jumps now if a seek is waiting; false when there's none. */
    onCommit: () -> Boolean = { false },
    onMenu: () -> Unit,
    onNext: () -> Unit,
    onSwitchEngine: () -> Unit,
    streamsFocus: FocusRequester = remember { FocusRequester() },
    /** Opens the other streams; null when they can't be looked up. */
    onStreams: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(alpha = 0.7f), 0.25f to Color.Transparent, 0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.85f),
        )))
        Column(Modifier.align(Alignment.TopStart).padding(start = TvSideMargin, top = TvTopMargin + 8.dp)) {
            Text(request.title, style = MaterialTheme.typography.headlineSmall, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val ep = request.episode?.title?.takeIf { request.details?.movie == null }
            Text(listOfNotNull(request.episodeLabel.takeIf { it != "Movie" }, ep).joinToString(" · "), style = MaterialTheme.typography.titleSmall, color = Color.White.copy(alpha = 0.8f))
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = TvSideMargin, vertical = TvTopMargin)) {
            var barFocused by remember { mutableStateOf(false) }
            SeekBar(
                position, duration, seek, segments,
                Modifier
                    .onFocusChanged { barFocused = it.isFocused }
                    .onKeyEvent { ev ->
                        if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                        when (ev.key) {
                            Key.DirectionLeft -> { onSeek(false, ev.nativeKeyEvent.repeatCount); true }
                            Key.DirectionRight -> { onSeek(true, ev.nativeKeyEvent.repeatCount); true }
                            Key.DirectionCenter, Key.Enter -> { if (!onCommit()) onToggle(); true }
                            else -> false
                        }
                    }
                    .focusable(),
                focused = barFocused,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                RoundControl(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) "Pause" else "Play", Modifier.focusRequester(playFocus), onToggle)
                RoundControl(Icons.Rounded.Replay10, "Back 10 seconds") { onSeek(false, 0) }
                RoundControl(Icons.Rounded.Forward10, "Forward 10 seconds") { onSeek(true, 0) }
                Spacer(Modifier.width(12.dp))
                TvButton("Audio & subtitles", Icons.Rounded.ClosedCaption, modifier = Modifier.focusRequester(menuFocus), onClick = onMenu)
                if (hasNext) TvButton("Next episode", Icons.Rounded.SkipNext, onClick = onNext)
                if (onStreams != null) TvButton("Streams", Icons.Rounded.Layers, modifier = Modifier.focusRequester(streamsFocus), onClick = onStreams)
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
            .tvFocus(CircleShape, scale = 1.08f, onFocus = { focused = it }, onClick = onClick)
            .background(if (focused) Color.White else Color.White.copy(alpha = 0.16f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, tint = if (focused) Color.Black else Color.White, modifier = Modifier.size(28.dp))
    }
}
