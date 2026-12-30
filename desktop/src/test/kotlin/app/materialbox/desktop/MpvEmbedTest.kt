package app.materialbox.desktop

import app.materialbox.player.ShowTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** mpv drawing inside an app window (--wid). Needs MB_MPV_VIDEO and a display, like MpvSessionTest. */
class MpvEmbedTest {
    @Test fun mpvPlaysInsideTheWindowAndAsksTheAppForFullScreen() = runBlocking {
        val video = System.getenv("MB_MPV_VIDEO") ?: return@runBlocking
        val mpv = MpvLocator.find("") ?: return@runBlocking
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val actions = mutableListOf<String>()
        lateinit var frame: JFrame
        SwingUtilities.invokeAndWait {
            frame = JFrame("MaterialBox test").apply {
                isUndecorated = true
                setBounds(0, 0, 1280, 720)
                contentPane.add(VideoSurface.newCanvas())
                isVisible = true
            }
        }
        val wid = withTimeout(5_000) { VideoSurface.awaitHandle() }
        val s = MpvSession(mpv, scope, { synchronized(actions) { actions += it } })
        VideoSurface.onKey = { k -> s.keypress(k) }
        try {
            s.start(video, "Test · E1", 30_000, emptyList(), ShowTracks(), "vo=x11\nao=null", fullscreen = false,
                info = PlayerInfo("Embedded test", "S1 · E1", hasNext = true, hasPrev = false, accent = "D0BCFF"), wid = wid) {}
            withTimeout(20_000) { while (s.state.value.durationMs <= 0) delay(100) }
            delay(1_000)
            ProcessBuilder("xdotool", "mousemove", "640", "600").start().waitFor()
            delay(800)
            System.getenv("MB_MPV_SHOT")?.let { shot ->
                ProcessBuilder("ffmpeg", "-loglevel", "error", "-y", "-f", "x11grab", "-video_size", "1280x720", "-i", System.getenv("DISPLAY"), "-frames:v", "1", shot).start().waitFor()
            }
            // Full screen belongs to the app when embedded.
            ProcessBuilder("xdotool", "key", "f").start().waitFor()
            withTimeout(5_000) { while (synchronized(actions) { actions.isEmpty() }) delay(50) }
            assertEquals("fullscreen", synchronized(actions) { actions.first() })
            assertTrue(s.state.value.running)
            println("mpv embed test: passed")
        } finally {
            s.stop(); scope.cancel()
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }
}
