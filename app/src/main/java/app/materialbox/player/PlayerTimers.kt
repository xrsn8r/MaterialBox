@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import kotlinx.coroutines.flow.first
import app.materialbox.ui.LocalAppContainer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay

/** Sleep timer: pauses after a set time, or when the episode ends (which also holds autoplay). */
@Stable
internal class SleepState {
    var timer by mutableStateOf<SleepTimer?>(null)
    var leftMs by mutableStateOf<Long?>(null)
        internal set
    val stopsAfterEpisode get() = timer == SleepTimer.EndOfEpisode

    /** Sets (or clears, with null) the timer, and says so. */
    fun set(value: SleepTimer?): String {
        timer = value
        return when (value) {
            null -> "Sleep timer off"
            SleepTimer.EndOfEpisode -> "Pausing after this episode"
            else -> "Sleep timer set"
        }
    }
}

@Composable
internal fun rememberSleepState(controller: VideoController, ended: Boolean, onToast: (String) -> Unit, onEpisodeStopped: () -> Unit): SleepState {
    val sleep = remember { SleepState() }
    // Restarted with the player, so a timer set in one episode still pauses the next one.
    LaunchedEffect(sleep.timer, controller) {
        val timer = sleep.timer as? SleepTimer.At
        sleep.leftMs = null
        if (timer == null) return@LaunchedEffect
        while (true) {
            val left = timer.endsAtMs - System.currentTimeMillis()
            sleep.leftMs = left.coerceAtLeast(0)
            if (left <= 0) {
                controller.pause()
                sleep.timer = null
                onToast("Sleep timer: paused")
                break
            }
            delay(1_000)
        }
    }
    LaunchedEffect(ended, sleep.timer) {
        if (ended && sleep.stopsAfterEpisode) {
            controller.pause()
            sleep.timer = null
            onEpisodeStopped()
            onToast("Sleep timer: stopped after this episode")
        }
    }
    return sleep
}

/** A stream that failed because the connection dropped goes on by itself once it's back. */
@Composable
internal fun RetryOnceOnline(controller: VideoController, error: String?, retry: () -> Unit) {
    val online = LocalAppContainer.current.network.online
    val again by rememberUpdatedState(retry)
    LaunchedEffect(error, controller) {
        if (error != null && !online.value) {
            online.first { it }
            delay(1_000)
            again()
        }
    }
}
