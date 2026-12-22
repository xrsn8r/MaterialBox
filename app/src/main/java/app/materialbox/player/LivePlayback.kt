package app.materialbox.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.materialbox.AppContainer
import app.materialbox.data.StreamHabit
import app.materialbox.data.StreamRanking
import app.materialbox.data.live.NowPlaying
import app.materialbox.data.live.RoomMessage
import app.materialbox.data.model.MediaItem
import app.materialbox.ui.LocalAppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import android.net.Uri
import app.materialbox.data.model.StreamOption

/** Starts a player from anywhere: set by the phone's AppRoot and the TV's root. */
object PlaybackLauncher {
    @Volatile var launch: ((PlaybackRequest) -> Unit)? = null
    /** Players running right now; when none, the app itself follows the Watch Together room. */
    @Volatile var activePlayers = 0
}

/**
 * Opens a title that another device asked for (Play on TV, or Watch Together): looks it up with this
 * device's own addons and picks a stream like the one the sender was using.
 */
object LiveOpener {
    /** Message for the user when it can't be played; null when it started. */
    suspend fun open(
        container: AppContainer,
        item: MediaItem,
        videoId: String,
        positionMs: Long,
        hint: StreamHabit?,
        fromRoom: Boolean,
    ): String? {
        val launch = PlaybackLauncher.launch ?: return "MaterialBox isn't open"
        val details = runCatching { container.content.details(item) }.getOrNull() ?: return "Couldn't load ${item.title}"
        val episode = details.movie?.takeIf { it.videoId == videoId }
            ?: details.seasons.flatMap { it.episodes }.firstOrNull { it.videoId == videoId }
            ?: details.movie
            ?: return "Couldn't find that episode"
        val addons = container.addons.addons.first()
        val local = container.downloads.completedFile(container.downloads.records.first(), item.id, episode.videoId)
        val option = if (local != null) {
            val (record, file) = local
            StreamOption("Downloaded", "Play offline", record.fileName, Uri.fromFile(file).toString(), null, emptyMap(), record.subtitles, null)
        } else {
            if (addons.isEmpty()) return "Add an addon on this device first"
            val options = runCatching { container.streams.streams(addons, details, episode).options }.getOrNull()
                ?: return "Couldn't find streams for ${item.title}"
            StreamRanking.pick(options, container.settings.streamPrefs.first(), hint ?: container.settings.streamHabit.first())
                ?: return "No playable stream for ${item.title}"
        }
        val request = PlaybackPlanner.request(container, details, episode, option)
            .copy(startPositionMs = positionMs.coerceAtLeast(0), fromRemote = fromRoom)
        withContext(Dispatchers.Main) { launch(request) }
        return null
    }
}

/** One chat line or reaction shown over the video. */
private data class Bubble(val id: Long, val name: String, val text: String)

/**
 * Connects a running player to the account's other devices:
 * - shows what's playing on the remote and "Playing on …" cards,
 * - obeys remote commands (play/pause, seek, skip, next, stop),
 * - keeps a Watch Together room in step.
 */
@Composable
fun LiveBridge(
    controller: VideoController,
    request: PlaybackRequest,
    skipLabel: String?,
    onSkip: () -> Unit,
    /** Plays another request in this player (next episode, or the room's episode). */
    onSwitch: (PlaybackRequest) -> Unit,
    onStop: () -> Unit,
    onToast: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val live = container.live
    val currentSkip by rememberUpdatedState(skipLabel)
    val currentOnSkip by rememberUpdatedState(onSkip)
    val currentRequest by rememberUpdatedState(request)
    val hasNext = remember(request.videoId) {
        val d = request.details; val e = request.episode
        d != null && e != null && PlaybackPlanner.nextEpisode(d, e) != null
    }
    val hasPrevious = remember(request.videoId) {
        val d = request.details; val e = request.episode
        d != null && e != null && PlaybackPlanner.previousEpisode(d, e) != null
    }

    DisposableEffect(Unit) {
        live.retain("playing")
        PlaybackLauncher.activePlayers++
        onDispose {
            PlaybackLauncher.activePlayers--
            live.publish(null)
            live.release("playing")
        }
    }

    // What's playing, for the other devices.
    LaunchedEffect(controller, request.videoId) {
        controller.state.collect { s ->
            // Still opening: show it as loading on the remote rather than "Nothing playing".
            if (s.durationMs <= 0 && (s.error != null || s.ended)) return@collect
            live.publish(
                NowPlaying(
                    item = request.item, videoId = request.videoId, episodeLabel = request.episodeLabel,
                    positionMs = s.positionMs, durationMs = s.durationMs, playing = s.isPlaying && !s.isBuffering && !s.ended,
                    loading = (s.isBuffering || s.durationMs <= 0) && !s.ended,
                    atMs = System.currentTimeMillis(), skipLabel = currentSkip, hasNext = hasNext, hasPrevious = hasPrevious,
                ),
            )
        }
    }

    // Remote control.
    LaunchedEffect(controller) {
        live.commands.collect { (_, c) ->
            when (c.cmd) {
                "toggle" -> controller.togglePlay()
                "play" -> controller.play()
                "pause" -> controller.pause()
                "seekTo" -> c.positionMs?.let { controller.seekTo(it) }
                "seekBy" -> c.deltaMs?.let { controller.seekBy(it) }
                "skip" -> if (currentSkip != null) currentOnSkip()
                "next" -> launch {
                    val next = PlaybackPlanner.next(container, currentRequest)
                    if (next != null) onSwitch(next) else onToast("Couldn't find the next episode")
                }
                "prev" -> launch {
                    val prev = PlaybackPlanner.previous(container, currentRequest)
                    if (prev != null) onSwitch(prev) else onToast("Couldn't find the previous episode")
                }
                "stop" -> onStop()
            }
        }
    }

    WatchTogetherSync(controller, request, onSwitch, onToast)
}

/**
 * Watch Together. Everyone plays through their own addons; only play/pause/seek and the title travel.
 * Whoever acted last leads, and the others correct towards their heartbeat when they drift apart.
 */
@Composable
private fun WatchTogetherSync(
    controller: VideoController,
    request: PlaybackRequest,
    onSwitch: (PlaybackRequest) -> Unit,
    onToast: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val live = container.live
    val room by live.room.collectAsState()
    val code = room?.code ?: return
    // Was this player started inside this room by the user (so it should take everyone along)?
    val startedHere = remember(controller) { live.room.value?.code == code && !request.fromRemote }

    LaunchedEffect(controller, code) {
        var suppressUntil = 0L
        var leader: String? = null
        fun now() = System.currentTimeMillis()
        fun message(op: String): RoomMessage {
            val s = controller.state.value
            return RoomMessage(op, s.positionMs, s.isPlaying || s.isBuffering && !s.ended, now(), request.item, request.videoId, request.episodeLabel)
        }
        fun applyRemote(m: RoomMessage, force: Boolean) {
            val s = controller.state.value
            suppressUntil = now() + 1_500
            val target = m.positionMs + if (m.playing) 250 else 0
            if (force || abs(s.positionMs - target) > 2_500) controller.seekTo(target)
            if (m.playing && !s.isPlaying) controller.play()
            if (!m.playing && (s.isPlaying || s.isBuffering)) controller.pause()
        }

        // Bring the others along to this title, or ask what they're watching.
        live.sendRoom(message(if (startedHere) "open" else "hello"))

        // Spot this viewer's own play/pause/seek and share it.
        launch {
            var lastPlaying: Boolean? = null
            var lastPos = controller.state.value.positionMs
            var lastAt = now()
            controller.state.collect { s ->
                val t = now()
                val intended = when {
                    s.isPlaying -> true
                    !s.isBuffering && !s.ended -> false
                    else -> lastPlaying
                }
                val expected = lastPos + if (lastPlaying == true) t - lastAt else 0
                val jumped = abs(s.positionMs - expected) > 2_500
                if (t >= suppressUntil && s.durationMs > 0) {
                    when {
                        lastPlaying != null && intended != lastPlaying -> {
                            leader = null; live.sendRoom(message(if (intended == true) "play" else "pause"))
                        }
                        jumped && !s.isBuffering -> { leader = null; live.sendRoom(message("seek")) }
                    }
                }
                lastPlaying = intended
                lastPos = s.positionMs
                lastAt = t
            }
        }

        // Heartbeat, so late joiners and drift get corrected.
        launch {
            while (isActive) {
                delay(5_000)
                if (controller.state.value.durationMs > 0) live.sendRoom(message("sync"))
            }
        }

        live.roomMessages.collect { (from, name, m) ->
            when (m.op) {
                "hello" -> live.sendRoom(message("open"))
                "open" -> {
                    if (m.videoId == request.videoId) applyRemote(m, force = abs(controller.state.value.positionMs - m.positionMs) > 2_500)
                    else if (m.item != null && m.videoId != null) {
                        onToast("$name started ${m.item.title}")
                        val err = LiveOpener.open(container, m.item, m.videoId, m.positionMs, null, fromRoom = true)
                        if (err != null) onToast(err)
                    }
                    leader = from
                }
                "play", "pause", "seek" -> {
                    if (m.videoId != request.videoId) return@collect
                    leader = from
                    applyRemote(m, force = m.op == "seek")
                    onToast(when (m.op) { "play" -> "$name pressed play"; "pause" -> "$name paused"; else -> "$name skipped ahead" })
                }
                "sync" -> {
                    if (m.videoId != request.videoId) return@collect
                    if (leader == null) leader = from
                    if (from == leader) applyRemote(m, force = false)
                }
            }
        }
    }
}

/** Chat lines and reactions from the Watch Together room, floating over the video for a few seconds. */
@Composable
fun RoomBubbles(modifier: Modifier = Modifier) {
    val live = LocalAppContainer.current.live
    val room by live.room.collectAsState()
    if (room == null) return
    val bubbles = remember { mutableStateListOf<Bubble>() }
    LaunchedEffect(Unit) {
        var id = 0L
        live.roomMessages.collect { (_, name, m) ->
            val text = when (m.op) { "chat", "react" -> m.text ?: return@collect; else -> return@collect }
            val b = Bubble(id++, name, text)
            bubbles += b
            if (bubbles.size > 4) bubbles.removeAt(0)
            launch { delay(6_000); bubbles.remove(b) }
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        bubbles.forEach { b ->
            AnimatedVisibility(visible = true, enter = fadeIn() + slideInVertically { it / 2 }, exit = fadeOut()) {
                Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        Text(b.name, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color.White.copy(alpha = 0.8f))
                        Text(b.text, style = if (b.text.length <= 2) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}
