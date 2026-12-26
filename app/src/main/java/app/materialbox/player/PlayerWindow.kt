@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.os.PowerManager
import android.util.Rational
import android.view.OrientationEventListener
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.flow.first

/**
 * The activity's window while a video is open: orientation and system bars for each mode, automatic
 * picture-in-picture, and the screen kept on while [keepAwake]. Everything is put back on close.
 */
@Composable
internal fun PlayerWindow(activity: ComponentActivity, motion: PlayerMotion, keepAwake: Boolean) {
    val context = LocalContext.current
    // The app's own orientation and status bar icons, restored for the mini-player and on close.
    val windowBase = remember {
        activity.requestedOrientation to WindowCompat.getInsetsController(activity.window, activity.window.decorView).isAppearanceLightStatusBars
    }

    // Window: auto picture-in-picture (Android 12+) for the whole session.
    DisposableEffect(Unit) {
        val window = activity.window
        val previousOrientation = windowBase.first
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        val lightStatusBefore = windowBase.second
        activity.setPictureInPictureParams(pipParams())
        val pipListener = Consumer<PictureInPictureModeChangedInfo> { motion.inPip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        onDispose {
            activity.removeOnPictureInPictureModeChangedListener(pipListener)
            activity.setPictureInPictureParams(PictureInPictureParams.Builder().setAutoEnterEnabled(false).build())
            insets.show(WindowInsetsCompat.Type.systemBars())
            insets.isAppearanceLightStatusBars = lightStatusBefore
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            // Brightness swipes only apply while watching.
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
            activity.requestedOrientation = previousOrientation
        }
    }

    // Per mode: fullscreen is landscape and immersive; the watch view is portrait with the status
    // bar shown (light icons over the black strip above the player).
    DisposableEffect(motion.mode) {
        val window = activity.window
        val insets = WindowCompat.getInsetsController(window, window.decorView)
        if (motion.mode == PlayerMode.FULL) {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insets.hide(WindowInsetsCompat.Type.systemBars())
            onDispose { }
        } else if (motion.mode == PlayerMode.MINI) {
            // Browsing the app with the mini-player: the app's normal orientation and bars.
            activity.requestedOrientation = windowBase.first
            insets.show(WindowInsetsCompat.Type.systemBars())
            insets.isAppearanceLightStatusBars = windowBase.second
            onDispose { }
        } else {
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
            insets.show(WindowInsetsCompat.Type.systemBars())
            insets.isAppearanceLightStatusBars = false
            val unlock = {
                // Back to following the sensor (and the user's rotation lock).
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                motion.rotationUnlocked = true
            }
            val listener = object : OrientationEventListener(context) {
                override fun onOrientationChanged(degrees: Int) {
                    if (degrees == ORIENTATION_UNKNOWN) return
                    if (degrees <= 25 || degrees >= 335) { unlock(); disable() }
                }
            }
            if (listener.canDetectOrientation()) listener.enable() else unlock()
            onDispose { listener.disable() }
        }
    }
    val configuration = LocalConfiguration.current
    LaunchedEffect(configuration.orientation, motion.mode, motion.rotationUnlocked, motion.inPip) {
        if (motion.mode != PlayerMode.WATCH || motion.inPip) return@LaunchedEffect
        if (configuration.orientation == Configuration.ORIENTATION_PORTRAIT) motion.sawPortrait = true
        else if (configuration.orientation == Configuration.ORIENTATION_LANDSCAPE && motion.rotationUnlocked && motion.sawPortrait) {
            // Turned sideways in the watch view: fullscreen.
            motion.mode = PlayerMode.FULL
        }
    }

    // Keep the screen on only while it's playing: paused (or in the mini-player while you browse)
    // the phone can sleep as usual.
    DisposableEffect(keepAwake) {
        val window = activity.window
        if (keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/**
 * Tells when the picture-in-picture window was closed. Being stopped doesn't say so: a busy phone also stops the app while
 * the window opens, and starts it again seconds later. Closed is out of the window and stopped, in either order.
 */
internal class PipWindow {
    private var left = false

    /** The app went into the window or out of it. True if that closed it. */
    fun changed(inWindow: Boolean, stopped: Boolean): Boolean { left = !inWindow && !stopped; return !inWindow && stopped }

    /** It was opened up to the whole screen. */
    fun resumed() { left = false }

    /** The app stopped. True if that closed the window. */
    fun stopped(): Boolean = left.also { left = false }
}

/** Closing the picture-in-picture window pauses. Turning the screen off doesn't. */
@Composable
internal fun PauseWhenPipCloses(activity: ComponentActivity, controller: VideoController) {
    DisposableEffect(controller) {
        val pip = PipWindow(); val power = activity.getSystemService(PowerManager::class.java)
        fun closed() { if (power.isInteractive) controller.pause() }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> pip.resumed()
                Lifecycle.Event.ON_STOP -> if (pip.stopped()) closed()
                Lifecycle.Event.ON_DESTROY -> if (activity.isInPictureInPictureMode && !activity.isChangingConfigurations) closed()
                else -> Unit
            }
        }
        activity.lifecycle.addObserver(observer)
        val pipListener = Consumer<PictureInPictureModeChangedInfo> {
            if (pip.changed(it.isInPictureInPictureMode, stopped = !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED))) closed()
        }
        activity.addOnPictureInPictureModeChangedListener(pipListener)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            activity.removeOnPictureInPictureModeChangedListener(pipListener)
        }
    }
}

private fun pipParams(source: Rect? = null): PictureInPictureParams = PictureInPictureParams.Builder()
    .setAspectRatio(Rational(16, 9))
    .setAutoEnterEnabled(true)
    .setSeamlessResizeEnabled(true)
    .apply { source?.let(::setSourceRectHint) }
    .build()

/**
 * Picture-in-picture grows out of wherever the video is (fullscreen, the watch view or the
 * mini-player). Updated only once the player has [settled].
 */
@Composable
internal fun Modifier.pictureInPictureSource(activity: ComponentActivity, settled: Boolean): Modifier {
    val last = remember { arrayOfNulls<Rect>(1) }
    return onGloballyPositioned { coords ->
        if (!settled) return@onGloballyPositioned
        val b = coords.boundsInWindow()
        val rect = Rect(b.left.toInt(), b.top.toInt(), b.right.toInt(), b.bottom.toInt())
        if (rect != last[0] && rect.width() > 0 && rect.height() > 0) {
            last[0] = rect
            runCatching { activity.setPictureInPictureParams(pipParams(rect)) }
        }
    }
}
