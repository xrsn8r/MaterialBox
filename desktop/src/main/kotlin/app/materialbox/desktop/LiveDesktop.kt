package app.materialbox.desktop

import kotlinx.coroutines.flow.first
import app.materialbox.player.Episodes
import app.materialbox.data.live.LiveClient
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import app.materialbox.data.live.NowPlaying as LiveNowPlaying

/**
 * The computer as one of the account's devices: shows up on the phone's "Play on" list, tells the
 * phone what's playing, and obeys its remote (play/pause, seek, previous/next, stop, "play here").
 */
class LiveDesktop(private val c: AppContainer, private val live: LiveClient) {
    private val _notice = MutableStateFlow<String?>(null)
    /** Messages for the app window ("Couldn't load …"), cleared once shown. */
    val notice: StateFlow<String?> = _notice
    fun clearNotice() { _notice.value = null }

    fun start() {
        // The app window is always open while the app runs.
        live.retain("foreground")
        c.scope.launch { live.errors.collect { _notice.value = it } }

        // What's playing, for the phone's remote. Checked twice a second; only real changes are sent.
        c.scope.launch {
            var wasPlaying = false
            // Asleep until something plays.
            while (true) {
                if (!wasPlaying && !c.player.playing) c.player.now.first { it != null && c.player.playing }
                val st = c.player.mpvState?.value
                val cur = c.player.currentItem()
                if (st != null && st.running && cur != null && st.durationMs > 0) {
                    val (details, episode) = cur
                    live.publish(
                        LiveNowPlaying(
                            item = details.item, videoId = episode.videoId,
                            episodeLabel = Episodes.label(details, episode),
                            positionMs = st.positionMs, durationMs = st.durationMs, playing = !st.paused,
                            atMs = System.currentTimeMillis(),
                            hasNext = c.player.hasNext(), hasPrevious = c.player.hasPrev(),
                        ),
                    )
                    wasPlaying = true
                } else if (wasPlaying) {
                    live.publish(null)
                    wasPlaying = false
                }
                delay(500)
            }
        }

        c.scope.launch {
            live.commands.collect { (_, cmd) ->
                val p = c.player
                when (cmd.cmd) {
                    "toggle" -> p.togglePause()
                    "play" -> p.setPaused(false)
                    "pause" -> p.setPaused(true)
                    "seekTo" -> cmd.positionMs?.let { p.seekTo(it) }
                    "seekBy" -> cmd.deltaMs?.let { p.seekBy(it) }
                    "next" -> launch { p.playNeighbour(+1)?.let { _notice.value = it } }
                    "prev" -> launch { p.playNeighbour(-1)?.let { _notice.value = it } }
                    "stop" -> p.stop()
                    "open" -> {
                        val item = cmd.item ?: return@collect
                        val videoId = cmd.videoId ?: return@collect
                        launch { p.open(item, videoId, cmd.positionMs ?: 0, cmd.hint)?.let { _notice.value = it } }
                    }
                }
            }
        }
    }
}
