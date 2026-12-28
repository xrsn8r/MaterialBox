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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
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

private suspend fun copyOf(view: SurfaceView): Bitmap? {
    if (!view.holder.surface.isValid || view.width <= 0 || view.height <= 0) return null
    val small = Bitmap.createBitmap(64, (64f * view.height / view.width).roundToInt().coerceIn(1, 64), Bitmap.Config.ARGB_8888)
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

/** While [active], keeps the content laid out at [width] x [height] and scales it to fit the space. */
@Composable
internal fun Modifier.scaledInsteadOfResized(active: Boolean, width: Dp, height: Dp): Modifier {
    val density = LocalDensity.current
    val frozenW = with(density) { width.roundToPx() }
    val frozenH = with(density) { height.roundToPx() }
    return layout { measurable, constraints ->
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        if (!active || frozenW <= 0 || frozenH <= 0) {
            val placeable = measurable.measure(Constraints.fixed(w, h))
            layout(w, h) { placeable.place(0, 0) }
        } else {
            val placeable = measurable.measure(Constraints.fixed(frozenW, frozenH))
            val scale = minOf(w.toFloat() / frozenW, h.toFloat() / frozenH)
            layout(w, h) {
                placeable.placeWithLayer(((w - frozenW * scale) / 2f).toInt(), ((h - frozenH * scale) / 2f).toInt()) {
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                }
            }
        }
    }
}
