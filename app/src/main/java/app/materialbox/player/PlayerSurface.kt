@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import androidx.compose.runtime.DisposableEffect
import android.view.PixelCopy
import android.os.Looper
import android.os.Handler
import androidx.compose.runtime.State
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.materialbox.ui.SoftArt
import android.graphics.Bitmap
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import app.materialbox.data.SubEdge
import app.materialbox.data.SubtitleStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

/**
 * The picture, straight to the screen: a SurfaceView's frames skip the app's own drawing, which is what costs the least battery.
 * [onSurface] gets the view, and null once it's gone.
 */
@Composable
internal fun VideoSurface(controller: VideoController, subtitleStyle: SubtitleStyle, onSurface: (SurfaceView?) -> Unit) {
    DisposableEffect(Unit) { onDispose { onSurface(null) } }
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    player = controller.player
                    subtitleView?.let { applySubtitleStyle(it, subtitleStyle) }
                    onSurface(videoSurfaceView as? SurfaceView)
                }
            },
            update = { it.player = controller.player },
            modifier = Modifier.fillMaxSize(),
        )
        is MpvController -> AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.attachSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                            controller.surfaceSizeChanged(width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.detachSurface()
                    })
                    onSurface(this)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}

/** A small, blurred copy of the screen with the picture on it, for the glass that lies on it for a moment (skip, up next, menus), renewed now and then. */
@Composable
internal fun rememberFrost(view: SurfaceView?, active: Boolean): State<ImageBitmap?> {
    val frost = remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(view, active) {
        if (view == null || !active) { frost.value = null; return@LaunchedEffect }
        while (true) {
            copyOf(view)?.let { shot ->
                val at = IntArray(2).also(view::getLocationInWindow)
                val picture = android.graphics.Rect(at[0], at[1], at[0] + view.width, at[1] + view.height)
                val (w, h) = view.rootView.run { width to height }
                frost.value = withContext(Dispatchers.Default) { softened(onScreen(shot, picture, w, h)) }.asImageBitmap()
            }
            delay(1_500)
        }
    }
    return frost
}

/** The video as it is right now, and where it is in the window. */
internal class LivePicture(val image: ImageBitmap, val place: android.graphics.Rect)

/**
 * Copies of the video for the glass that lies on it, as a lens can't see what goes straight to the screen. They're small, and only
 * made while [active], which is as long as the controls are up. Null where the video can't be copied.
 */
@Composable
internal fun rememberLivePicture(view: SurfaceView?, active: Boolean, playing: Boolean): State<LivePicture?> {
    val live = remember { mutableStateOf<LivePicture?>(null) }
    LaunchedEffect(view, active, playing) {
        if (view == null || !active) return@LaunchedEffect
        while (true) {
            val shot = copyOf(view, LIVE_WIDTH)
            if (shot != null) {
                val at = IntArray(2).also(view::getLocationInWindow)
                live.value = LivePicture(shot.asImageBitmap(), android.graphics.Rect(at[0], at[1], at[0] + view.width, at[1] + view.height))
            }
            // A still picture only changes when you skip through it.
            delay(if (shot == null) 1_000 else if (playing) 40 else 250)
        }
    }
    // Kept while the controls fade out, and not a moment longer.
    LaunchedEffect(view, active) { if (view == null) live.value = null else if (!active) { delay(600); live.value = null } }
    return live
}

private const val LIVE_WIDTH = 480

private suspend fun copyOf(view: SurfaceView, width: Int = 64): Bitmap? {
    if (!view.holder.surface.isValid || view.width <= 0 || view.height <= 0) return null
    val small = Bitmap.createBitmap(width, (width.toFloat() * view.height / view.width).roundToInt().coerceIn(1, width), Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { done ->
        try {
            PixelCopy.request(view, small, { done.resume(small.takeIf { _ -> it == PixelCopy.SUCCESS }) }, view.handler ?: Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) { done.resume(null) } // The surface went meanwhile.
    }
}

/** The [copy] where the [picture] is on a [width] x [height] screen, with black around it, so its edges blur too. */
internal fun onScreen(copy: Bitmap, picture: android.graphics.Rect, width: Int, height: Int): Bitmap {
    val w = 64; val h = (64f * height / width).roundToInt().coerceIn(1, 64)
    val screen = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val x = w.toFloat() / width; val y = h.toFloat() / height
    android.graphics.Canvas(screen).run {
        drawColor(android.graphics.Color.BLACK)
        drawBitmap(copy, null, android.graphics.RectF(picture.left * x, picture.top * y, picture.right * x, picture.bottom * y), android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
    }
    return screen
}

/** Blurs the tiny copy itself, which is far cheaper than blurring the screen. */
private fun softened(copy: Bitmap, radius: Int = 3): Bitmap {
    val px = IntArray(copy.width * copy.height)
    copy.getPixels(px, 0, copy.width, 0, 0, copy.width, copy.height)
    return Bitmap.createBitmap(SoftArt.blur(px, copy.width, copy.height, radius), copy.width, copy.height, Bitmap.Config.ARGB_8888)
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun applySubtitleStyle(view: SubtitleView, style: SubtitleStyle) {
    val black = android.graphics.Color.BLACK
    val (edgeType, background) = when (style.edge) {
        SubEdge.OUTLINE -> CaptionStyleCompat.EDGE_TYPE_OUTLINE to android.graphics.Color.TRANSPARENT
        SubEdge.SHADOW -> CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW to android.graphics.Color.TRANSPARENT
        SubEdge.BOX -> CaptionStyleCompat.EDGE_TYPE_NONE to 0xB3000000.toInt()
        SubEdge.NONE -> CaptionStyleCompat.EDGE_TYPE_NONE to android.graphics.Color.TRANSPARENT
    }
    view.setStyle(CaptionStyleCompat(style.color.argb.toInt(), background, android.graphics.Color.TRANSPARENT, edgeType, black, null))
    view.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * style.sizePercent / 100f)
    view.setBottomPaddingFraction(style.bottomPercent / 100f)
    // Our style wins over colours/sizes embedded in plain subtitle files.
    view.setApplyEmbeddedFontSizes(false)
}

