package app.materialbox.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the player overlay is showing. The player lives above the navigation (not as a page) so
 * it can shrink into a mini-player while the rest of the app stays usable.
 * Set [PlaybackHandoff.current] first, then call [open].
 */
object PlayerSession {
    var active by mutableStateOf(false)
        private set
    /** Bumped for every new playback, so a new title gets a fresh player. */
    var generation by mutableIntStateOf(0)
        private set

    /** True while the player fills the screen (fullscreen or the watch view), hiding the app. */
    var covering by mutableStateOf(false)

    fun open() {
        generation++
        active = true
    }

    fun close() {
        active = false
    }
}
