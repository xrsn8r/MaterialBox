package app.materialbox.desktop

import app.materialbox.player.ShowTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Drives real mpv with MaterialBox's controls. Runs only when MB_MPV_VIDEO points at a video and a
 * display is available (CI and normal test runs skip it), e.g. under xvfb-run with xdotool.
 */
class MpvSessionTest {
    @Test fun controlsLoadAndEpisodeButtonsReachTheApp() = runBlocking {
        val video = System.getenv("MB_MPV_VIDEO") ?: return@runBlocking
        println("mpv test: video=$video display=${System.getenv("DISPLAY")}")
        val mpv = MpvLocator.find("") ?: return@runBlocking.also { println("mpv test: mpv not found") }
        println("mpv test: using $mpv")
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val actions = mutableListOf<String>()
        val s = MpvSession(mpv, scope, { synchronized(actions) { actions += it } })
        try {
            s.start(video, "Test · E1", 0, emptyList(), ShowTracks(), "vo=x11\nao=null", fullscreen = true,
                info = PlayerInfo("Test", "E1", hasNext = true, hasPrev = true, accent = "D0BCFF")) {}
            withTimeout(20_000) { while (s.state.value.durationMs <= 0) delay(100) }
            delay(1_000)
            // The controls' "n" and "p" keys send next/previous to the app.
            ProcessBuilder("xdotool", "key", "n").start().waitFor()
            ProcessBuilder("xdotool", "key", "p").start().waitFor()
            withTimeout(5_000) { while (synchronized(actions) { actions.size } < 2) delay(50) }
            assertEquals(listOf("next", "prev"), synchronized(actions) { actions.toList() })

            s.togglePause()
            withTimeout(5_000) { while (!s.state.value.paused) delay(50) }

            // Switching episodes keeps the same mpv window.
            s.seekTo(60_000)
            withTimeout(5_000) { while (s.state.value.positionMs < 55_000) delay(50) }
            s.load(video, "Test · E2", 0, emptyList(), ShowTracks(), emptyMap(), PlayerInfo("Test", "E2", false, true, "D0BCFF"))
            withTimeout(10_000) { while (s.state.value.positionMs > 10_000 || s.state.value.durationMs <= 0) delay(100) }
            assertTrue(s.state.value.running)
            println("mpv test: passed all steps")
        } finally {
            s.stop(); scope.cancel()
        }
    }
}
