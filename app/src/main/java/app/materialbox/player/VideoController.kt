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

/** Common surface for the two engines so they share one set of controls. */
interface VideoController {
    val state: StateFlow<PlaybackState>
    val engineName: String
    fun togglePlay()
    fun seekTo(positionMs: Long)
    fun seekBy(deltaMs: Long) = seekTo((state.value.positionMs + deltaMs).coerceAtLeast(0))
    /** Switches to the next subtitle track (wrapping through "off"); returns its label. */
    fun cycleSubtitles(): String
    /** Switches to the next audio track; returns its label. */
    fun cycleAudio(): String
    fun pause()
    fun release()
}
