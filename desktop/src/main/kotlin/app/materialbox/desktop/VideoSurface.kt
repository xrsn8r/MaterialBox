package app.materialbox.desktop

import com.sun.jna.Native
import kotlinx.coroutines.CompletableDeferred
import java.awt.Canvas
import java.awt.Color
import java.awt.Cursor
import java.awt.Point
import java.awt.Toolkit
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.MouseWheelEvent
import java.awt.image.BufferedImage
import javax.swing.Timer
import kotlin.math.abs

/**
 * The video area inside the app window. mpv draws the video and MaterialBox's controls straight into
 * it (--wid), so the player is part of the app rather than a separate mpv window.
 */
object VideoSurface {
    @Volatile private var ready = CompletableDeferred<Long>()
    /** Keys pressed while the video area has focus go to the player (mpv's key names). */
    @Volatile var onKey: ((String) -> Unit)? = null
    /**
     * Mouse input over the video area, as mpv commands. mpv's embedded window doesn't receive the mouse
     * (Windows disables it), so the app passes it on: moves, button presses and releases, and the wheel.
     */
    @Volatile var onInput: ((List<String>) -> Unit)? = null

    /** AWT button → mpv button name. */
    fun mpvButton(button: Int): String? = when (button) {
        MouseEvent.BUTTON1 -> "MBTN_LEFT"
        MouseEvent.BUTTON2 -> "MBTN_MID"
        MouseEvent.BUTTON3 -> "MBTN_RIGHT"
        4 -> "MBTN_BACK"
        5 -> "MBTN_FORWARD"
        else -> null
    }

    /** The mpv commands for one mouse event; [scale] turns AWT's logical pixels into mpv's real ones. */
    fun mouseCommands(e: MouseEvent, scale: Double): List<List<String>> {
        val x = (e.x * scale).toInt().toString()
        val y = (e.y * scale).toInt().toString()
        val move = listOf("mouse", x, y)
        return when (e.id) {
            MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED, MouseEvent.MOUSE_ENTERED -> listOf(move)
            MouseEvent.MOUSE_EXITED -> listOf(listOf("keypress", "MOUSE_LEAVE"))
            MouseEvent.MOUSE_PRESSED -> mpvButton(e.button)?.let {
                val down = listOf(move, listOf("keydown", it))
                // mpv's own double-click detection doesn't work reliably with forwarded clicks.
                if (it == "MBTN_LEFT" && e.clickCount == 2) down + listOf(listOf("script-message", "materialbox-dblclick")) else down
            } ?: emptyList()
            MouseEvent.MOUSE_RELEASED -> mpvButton(e.button)?.let { listOf(move, listOf("keyup", it)) } ?: emptyList()
            MouseEvent.MOUSE_WHEEL -> {
                val r = (e as MouseWheelEvent).wheelRotation
                if (r == 0) emptyList()
                else listOf(move) + List(abs(r).coerceAtMost(5)) { listOf("keypress", if (r < 0) "WHEEL_UP" else "WHEEL_DOWN") }
            }
            else -> emptyList()
        }
    }

    /** AWT key → mpv key name, for the keys the controls use. */
    fun mpvKey(e: KeyEvent): String? = when (e.keyCode) {
        KeyEvent.VK_SPACE -> "SPACE"
        KeyEvent.VK_LEFT -> "LEFT"
        KeyEvent.VK_RIGHT -> "RIGHT"
        KeyEvent.VK_UP -> "UP"
        KeyEvent.VK_DOWN -> "DOWN"
        KeyEvent.VK_ESCAPE -> "ESC"
        KeyEvent.VK_ENTER -> "ENTER"
        in KeyEvent.VK_A..KeyEvent.VK_Z -> (('a' + (e.keyCode - KeyEvent.VK_A))).toString()
        else -> null
    }

    /** The native handle of the video area once it's on screen. */
    suspend fun awaitHandle(): Long = ready.await()

    fun newCanvas(): Canvas = object : Canvas() {
        init {
            background = Color.BLACK
            isFocusable = true
            addKeyListener(object : KeyAdapter() {
                override fun keyPressed(e: KeyEvent) { mpvKey(e)?.let { k -> onKey?.invoke(k); e.consume() } }
            })
            val mouse = object : MouseAdapter() {
                override fun mouseMoved(e: MouseEvent) = forward(e)
                override fun mouseDragged(e: MouseEvent) = forward(e)
                override fun mouseEntered(e: MouseEvent) = forward(e)
                override fun mouseExited(e: MouseEvent) = forward(e)
                override fun mousePressed(e: MouseEvent) { requestFocusInWindow(); forward(e) }
                override fun mouseReleased(e: MouseEvent) = forward(e)
                override fun mouseWheelMoved(e: MouseWheelEvent) = forward(e)
            }
            addMouseListener(mouse)
            addMouseMotionListener(mouse)
            addMouseWheelListener(mouse)
        }

        // mpv can't hide the pointer over a window it doesn't own, so hide it here after 2.5 s still.
        private val blank: Cursor? = runCatching {
            Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "blank")
        }.getOrNull()
        private val hideCursor = Timer(2_500) { blank?.let { cursor = it } }.apply { isRepeats = false }

        private fun forward(e: MouseEvent) {
            if (e.id != MouseEvent.MOUSE_EXITED) {
                cursor = Cursor.getDefaultCursor()
                hideCursor.restart()
            } else hideCursor.stop()
            val scale = graphicsConfiguration?.defaultTransform?.scaleX ?: 1.0
            val send = onInput ?: return
            mouseCommands(e, scale).forEach(send)
            e.consume()
        }
        override fun addNotify() {
            super.addNotify()
            requestFocusInWindow()
            runCatching { Native.getComponentID(this) }.getOrNull()?.takeIf { it != 0L }?.let { ready.complete(it) }
        }
        override fun removeNotify() {
            hideCursor.stop()
            ready = CompletableDeferred()
            super.removeNotify()
        }
    }
}
