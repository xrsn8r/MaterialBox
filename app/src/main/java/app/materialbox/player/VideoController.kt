package app.materialbox.player

import android.view.Surface
import kotlinx.coroutines.flow.StateFlow

data class PlaybackState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val ended: Boolean = false,
    val error: String? = null,
)

/** An engine that draws on a surface it's handed, and only starts loading then (mpv). */
interface DrawsOnSurface {
    fun attachSurface(surface: Surface)
    fun surfaceSizeChanged(width: Int, height: Int)
    fun detachSurface()
}

/** Common surface for the two engines so they share one set of controls. */
interface VideoController {
    val state: StateFlow<PlaybackState>
    val engineName: String
    fun togglePlay()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long) = seekTo((state.value.positionMs + deltaMs).coerceAtLeast(0))
    /** Tracks of one type currently available, with the selected one marked. */
    fun tracks(type: TrackType): List<TrackInfo>
    /** Selects a track by [TrackInfo.id]; null turns subtitles off. */
    fun selectTrack(type: TrackType, id: String?)
    fun pause()
    fun play() { if (!state.value.isPlaying) togglePlay() }
    /** Playback speed, 1.0 = normal. */
    fun setSpeed(speed: Float) {}
    /** Shows subtitles later (positive) or earlier (negative) than the file says. */
    fun setSubtitleDelay(ms: Long) {}
    /** Subtitle size while playing, percent of the default. */
    fun setSubtitleSize(percent: Int) {}
    fun release()
    /** Display aspect ratio of the video, once known. */
    fun videoAspect(): Float? = null
    /** Frames per second of the video, once known. */
    fun frameRate(): Float? = null
}
