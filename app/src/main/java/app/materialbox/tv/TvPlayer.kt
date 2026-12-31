package app.materialbox.tv

import app.materialbox.ui.components.UiState
import app.materialbox.player.RetryOnceOnline
import app.materialbox.player.from
import app.materialbox.player.isSameAs
import app.materialbox.player.rememberStreamSwitch
import app.materialbox.player.askAddons
import app.materialbox.player.FindStreams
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
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.data.PlayerEngine
import app.materialbox.data.SkipMode
import androidx.compose.runtime.mutableLongStateOf
import app.materialbox.player.LiveBridge
import app.materialbox.player.RoomBubbles
import app.materialbox.player.PlaybackRequest
import app.materialbox.player.VideoController
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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

    SwapWhenStuck(controller) {
        toast = "mpv couldn't play this here, switched to ExoPlayer"
        request = request.copy(engine = PlayerEngine.EXOPLAYER)
    }

    /** The same stream again, from where it stopped. */
    fun retry() {
        val pos = controller.state.value.positionMs
        if (pos > 0) request = request.copy(startPositionMs = pos)
        tries++
    }
    RetryOnceOnline(controller, state.error, ::retry)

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
            TvPlaybackError(it, otherEngine, streamsFocus, Modifier.align(Alignment.Center), onStreams = if (streams.possible) ({ streamsOpen = true }) else null, ::retry, ::switchEngine)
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
            TvCornerButton(
                action.first, next = showUpNext, actionFocus, Modifier.align(Alignment.BottomEnd).padding(end = TvSideMargin, bottom = if (controlsVisible) 150.dp else TvTopMargin + 20.dp),
                onDismiss = if (!showUpNext && activeSegment != null) ({
                    skip.dismiss(activeSegment)
                    runCatching { if (controlsVisible) playFocus.requestFocus() else rootFocus.requestFocus() }
                }) else null,
                onClick = action.second,
            )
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
            TvTracks(
                controller, request, subtitleStyle, subtitleDelay,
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
