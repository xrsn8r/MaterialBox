package app.materialbox.player

import kotlinx.coroutines.flow.StateFlow

data class PlaybackState(
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = true,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val ended: Boolean = false,
    val error: String? = null,
)

enum class TrackType { AUDIO, SUBTITLE }

/** An audio or subtitle track as shown in the track sheets. */
data class TrackInfo(val id: String, val label: String, val language: String?, val selected: Boolean)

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
    fun release()
    /** Display aspect ratio of the video, once known. */
    fun videoAspect(): Float? = null
}
