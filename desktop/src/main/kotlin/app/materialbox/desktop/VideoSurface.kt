package app.materialbox.desktop

import com.sun.jna.Native
import kotlinx.coroutines.CompletableDeferred
import java.awt.Canvas
import java.awt.Color
import java.awt.event.KeyAdapter
import java.awt.event.KeyEvent

/**
 * The video area inside the app window. mpv draws the video and MaterialBox's controls straight into
 * it (--wid), so the player is part of the app rather than a separate mpv window.
 */
object VideoSurface {
    @Volatile private var ready = CompletableDeferred<Long>()
    /** Keys pressed while the video area has focus go to the player (mpv's key names). */
    @Volatile var onKey: ((String) -> Unit)? = null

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
        }
        override fun addNotify() {
            super.addNotify()
            requestFocusInWindow()
            runCatching { Native.getComponentID(this) }.getOrNull()?.takeIf { it != 0L }?.let { ready.complete(it) }
        }
        override fun removeNotify() {
            ready = CompletableDeferred()
            super.removeNotify()
        }
    }
}
