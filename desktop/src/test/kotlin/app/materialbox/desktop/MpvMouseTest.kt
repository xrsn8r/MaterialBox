package app.materialbox.desktop

import app.materialbox.player.ShowTracks
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.awt.Canvas
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import javax.swing.JFrame
import javax.swing.SwingUtilities
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MpvMouseTest {
    private val c = Canvas()
    private fun ev(id: Int, x: Int, y: Int, button: Int = MouseEvent.NOBUTTON, clicks: Int = 1) =
        MouseEvent(c, id, System.currentTimeMillis(), 0, x, y, clicks, false, button)

    @Test fun mouseEventsBecomeMpvCommandsInRealPixels() {
        assertEquals(listOf(listOf("mouse", "150", "75")), VideoSurface.mouseCommands(ev(MouseEvent.MOUSE_MOVED, 100, 50), 1.5))
        assertEquals(listOf(listOf("mouse", "10", "20"), listOf("keydown", "MBTN_LEFT")),
            VideoSurface.mouseCommands(ev(MouseEvent.MOUSE_PRESSED, 10, 20, MouseEvent.BUTTON1), 1.0))
        assertEquals(listOf(listOf("mouse", "10", "20"), listOf("keydown", "MBTN_LEFT"), listOf("script-message", "materialbox-dblclick")),
            VideoSurface.mouseCommands(ev(MouseEvent.MOUSE_PRESSED, 10, 20, MouseEvent.BUTTON1, clicks = 2), 1.0))
        assertEquals(listOf(listOf("mouse", "10", "20"), listOf("keyup", "MBTN_RIGHT")),
            VideoSurface.mouseCommands(ev(MouseEvent.MOUSE_RELEASED, 10, 20, MouseEvent.BUTTON3), 1.0))
        val wheel = MouseWheelEvent(c, MouseEvent.MOUSE_WHEEL, 0, 0, 5, 5, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, -2)
        assertEquals(listOf(listOf("mouse", "5", "5"), listOf("keypress", "WHEEL_UP"), listOf("keypress", "WHEEL_UP")),
            VideoSurface.mouseCommands(wheel, 1.0))
        assertEquals(listOf(listOf("keypress", "MOUSE_LEAVE")), VideoSurface.mouseCommands(ev(MouseEvent.MOUSE_EXITED, 0, 0), 1.0))
    }

    /** Clicks on the video area reach mpv's controls. Needs MB_MPV_VIDEO and a display, like MpvEmbedTest. */
    @Test fun clickingTheEmbeddedControlsWorks() = runBlocking {
        val video = System.getenv("MB_MPV_VIDEO") ?: return@runBlocking
        val mpv = MpvLocator.find("") ?: return@runBlocking
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val actions = mutableListOf<String>()
        lateinit var frame: JFrame
        lateinit var canvas: Canvas
        SwingUtilities.invokeAndWait {
            canvas = VideoSurface.newCanvas()
            frame = JFrame("MaterialBox mouse test").apply {
                isUndecorated = true
                setBounds(0, 0, 1280, 720)
                contentPane.add(canvas)
                isVisible = true
            }
        }
        val wid = withTimeout(5_000) { VideoSurface.awaitHandle() }
        val picks = java.util.concurrent.CopyOnWriteArrayList<Pair<app.materialbox.player.TrackType, String?>>()
        val s = MpvSession(mpv, scope, { synchronized(actions) { actions += it } }, { type, track -> picks += type to track?.id })
        VideoSurface.onKey = { k -> s.keypress(k) }
        VideoSurface.onInput = { cmd -> s.input(*cmd.toTypedArray()) }
        fun send(id: Int, x: Int, y: Int, button: Int = MouseEvent.NOBUTTON, clicks: Int = 1) = SwingUtilities.invokeAndWait {
            canvas.dispatchEvent(MouseEvent(canvas, id, System.currentTimeMillis(), 0, x, y, clicks, false, button))
        }
        suspend fun click(x: Int, y: Int) {
            send(MouseEvent.MOUSE_MOVED, x, y); delay(400)
            send(MouseEvent.MOUSE_PRESSED, x, y, MouseEvent.BUTTON1)
            send(MouseEvent.MOUSE_RELEASED, x, y, MouseEvent.BUTTON1)
        }
        try {
            s.start(video, "Test · E1", 30_000, emptyList(), ShowTracks(), "vo=x11\nao=null", fullscreen = false,
                info = PlayerInfo("Mouse test", "S1 · E1", hasNext = true, hasPrev = false, accent = "D0BCFF"), wid = wid) {}
            withTimeout(20_000) { while (s.state.value.durationMs <= 0) delay(100) }
            delay(1_000)
            assertTrue(!s.state.value.paused)
            // The big play/pause button sits in the middle.
            click(640, 360)
            withTimeout(5_000) { while (!s.state.value.paused) delay(50) }
            click(640, 360)
            withTimeout(5_000) { while (s.state.value.paused) delay(50) }
            println("mpv mouse test: play/pause by click passed")
            // The Subtitles menu: its third line is the second track. Needs a video with two.
            withTimeout(5_000) { while (s.state.value.subtitle == null) delay(50) }
            val first = s.state.value.subtitle!!.id
            click(1077, 35); delay(400); click(1150, 139)
            withTimeout(5_000) { while (s.state.value.subtitle?.id.let { it == null || it == first }) delay(50) }
            click(1077, 35); delay(400); click(1150, 78)
            withTimeout(5_000) { while (!s.state.value.subtitlesOff) delay(50) }
            // The app hears of both, for the next episode.
            withTimeout(5_000) { while (picks.size < 2) delay(50) }
            assertEquals(app.materialbox.player.TrackType.SUBTITLE to null, picks.last())
            assertTrue(picks.first().second != null && picks.first().second != first)
            println("mpv mouse test: subtitles by click passed")
            // A double-click on open video asks the app for full screen.
            send(MouseEvent.MOUSE_MOVED, 300, 250); delay(400)
            for (n in 1..2) {
                send(MouseEvent.MOUSE_PRESSED, 300, 250, MouseEvent.BUTTON1, clicks = n)
                send(MouseEvent.MOUSE_RELEASED, 300, 250, MouseEvent.BUTTON1, clicks = n)
                delay(60)
            }
            val got = kotlinx.coroutines.withTimeoutOrNull(5_000) { while (synchronized(actions) { "fullscreen" !in actions }) delay(50); true }
            println("mpv mouse test: actions=$actions paused=${s.state.value.paused}")
            assertTrue(got == true)
            println("mpv mouse test: passed")
        } finally {
            VideoSurface.onInput = null
            s.stop(); scope.cancel()
            SwingUtilities.invokeAndWait { frame.dispose() }
        }
    }
}
