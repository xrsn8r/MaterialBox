package app.materialbox.player

import app.materialbox.AppContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.materialbox.ui.LocalAppContainer
import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

// What happens around an episode while it plays (skips, Up Next, remembered tracks, saving), shared
// by the phone and TV players. The rules themselves are in PlaybackRules, which Windows uses too.

/** Openings, endings, recaps and previews of the current episode. */
@Stable
class SkipState {
    var segments by mutableStateOf(emptyList<SkipSegment>())
        internal set
    private val dismissed = mutableStateListOf<SkipSegment>()
    /** Each segment is skipped automatically once, so seeking back into it lets you watch it. */
    internal val autoSkipped = mutableSetOf<SkipSegment>()

    fun active(positionMs: Long): SkipSegment? = SkipRules.active(segments, positionMs, dismissed)

    /** Hides the skip button for [segment] for the rest of the episode. */
    fun dismiss(segment: SkipSegment) { dismissed += segment }
}

@Composable
fun rememberSkipState(
    controller: VideoController,
    request: PlaybackRequest,
    state: PlaybackState,
    mode: SkipMode,
    onAutoSkipped: (String) -> Unit,
): SkipState {
    val skips = LocalAppContainer.current.skips
    val skip = remember(request.videoId) { SkipState() }
    LaunchedEffect(skip, mode) {
        skip.segments = skips.forPlayback(mode, request.item, request.episode, isMovie = request.details?.movie != null)
    }
    val active = skip.active(state.positionMs)
    LaunchedEffect(active, mode) {
        if (active != null && mode == SkipMode.AUTO && skip.autoSkipped.add(active)) {
            controller.seekTo(active.endMs)
            onAutoSkipped(SkipRules.skippedMessage(active))
        }
    }
    return skip
}

/** The next episode, and the stream found for it. */
@Stable
class UpNextState(val episode: EpisodeItem?, val label: String?, private val load: suspend () -> PlaybackRequest?) {
    var request by mutableStateOf<PlaybackRequest?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var dismissed by mutableStateOf(false)

    /** Time to offer the next episode: from the credits on, unless it was dismissed. */
    fun visible(state: PlaybackState, segments: List<SkipSegment>): Boolean =
        episode != null && !dismissed && state.error == null &&
            UpNextRules.due(segments, state.positionMs, state.durationMs, state.ended)

    /** Finds a stream for it, once. Null when there is none. */
    suspend fun find(): PlaybackRequest? {
        if (loading) snapshotFlow { loading }.first { !it }
        request?.let { return it }
        if (episode == null) return null
        loading = true
        try {
            request = load()
            failed = request == null
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally {
            // Also when cancelled (seeking back out of the credits), so it can be looked up again.
            loading = false
        }
        return request
    }
}

@Composable
fun rememberUpNext(
    request: PlaybackRequest,
    state: PlaybackState,
    segments: List<SkipSegment>,
    find: suspend (AppContainer, PlaybackRequest) -> PlaybackRequest? = PlaybackPlanner::next,
): UpNextState {
    val container = LocalAppContainer.current
    // The latest request, so a changed player engine carries over to the next episode.
    val latest by rememberUpdatedState(request)
    val upNext = remember(request.videoId) {
        val details = request.details
        val next = if (details != null) request.episode?.let { Episodes.next(details, it) } else null
        UpNextState(next, next?.let { Episodes.label(details!!, it) }) { find(container, latest) }
    }
    // Found as soon as it's offered, so playing it is instant.
    val visible = upNext.visible(state, segments)
    LaunchedEffect(upNext, visible) { if (visible) upNext.find() }
    return upNext
}

/** Applies the audio and subtitles remembered for this show (or the default languages) once the tracks appear. */
@Composable
fun ApplySavedTracks(controller: VideoController, request: PlaybackRequest) {
    val settings = LocalAppContainer.current.settings
    LaunchedEffect(controller) {
        val saved = settings.showTracks(request.item.id)
            .withDefaults(settings.defaultLanguages.first(), anime = request.item.kind == MediaKind.ANIME)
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
}

/** Saves progress every 10 seconds and when [controller] is replaced or closed, then releases it. */
@Composable
fun KeepProgress(controller: VideoController, request: PlaybackRequest, onClosed: suspend () -> Unit = {}) {
    val container = LocalAppContainer.current
    // Tied to the controller: when Up Next swaps episodes, the old one is saved under its own episode.
    val own = remember(controller) { request }
    suspend fun save(s: PlaybackState) = container.progress.save(
        own.item, own.videoId, own.episodeLabel, own.episode, isMovie = own.details?.movie != null,
        s.positionMs, s.durationMs, s.ended,
    )
    DisposableEffect(controller) {
        onDispose {
            val last = controller.state.value
            controller.release()
            container.appScope.launch { save(last); onClosed() }
        }
    }
    LaunchedEffect(controller) {
        var lastSaved = -1L
        while (true) {
            delay(10_000)
            // Paused or stalled: nothing new to save (saves also trigger a sync).
            val s = controller.state.value
            if (s.positionMs == lastSaved) continue
            lastSaved = s.positionMs
            container.appScope.launch { save(s) }
        }
    }
}

/** The controller's state, never showing the previous video's state for a new controller. */
@Composable
fun VideoController.currentState(): PlaybackState {
    val state by key(this) { state.collectAsStateWithLifecycle() }
    return state
}
