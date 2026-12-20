package app.materialbox.player

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * Presents either engine to Android's media session, so the notification, lock screen and
 * headphone buttons can play, pause and seek. The engines stay in charge; this only mirrors them.
 */
@OptIn(UnstableApi::class)
class SessionPlayer(
    private val controller: VideoController,
    private val metadata: MediaMetadata,
) : SimpleBasePlayer(Looper.getMainLooper()) {

    private val commands = Player.Commands.Builder()
        .addAll(
            COMMAND_PLAY_PAUSE,
            COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM,
            COMMAND_SEEK_BACK,
            COMMAND_SEEK_FORWARD,
            COMMAND_GET_CURRENT_MEDIA_ITEM,
            COMMAND_GET_METADATA,
            COMMAND_GET_TIMELINE,
        )
        .build()

    override fun getState(): State {
        val s = controller.state.value
        val item = MediaItemData.Builder("current")
            .setMediaMetadata(metadata)
            .setDurationUs(if (s.durationMs > 0) s.durationMs * 1_000 else C.TIME_UNSET)
            .setIsSeekable(s.durationMs > 0)
            .build()
        val playbackState = when {
            s.error != null -> STATE_IDLE
            s.ended -> STATE_ENDED
            s.isBuffering -> STATE_BUFFERING
            else -> STATE_READY
        }
        return State.Builder()
            .setAvailableCommands(commands)
            .setPlaylist(listOf(item))
            .setCurrentMediaItemIndex(0)
            .setPlaybackState(playbackState)
            .setPlayWhenReady(s.isPlaying || (s.isBuffering && s.error == null), PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setContentPositionMs(PositionSupplier { controller.state.value.positionMs })
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (playWhenReady) controller.play() else controller.pause()
        return Futures.immediateVoidFuture()
    }

    override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
        controller.seekTo(positionMs.coerceAtLeast(0))
        return Futures.immediateVoidFuture()
    }

    /** Tells the session the engine's state changed (play/pause, buffering, a seek). */
    fun refresh() = invalidateState()
}
