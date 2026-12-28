@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import android.os.SystemClock
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.State
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.unit.IntSize
import kotlin.math.abs
import kotlin.math.ceil
import kotlinx.coroutines.withTimeoutOrNull
import androidx.compose.runtime.collectAsState
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.view.View
import android.os.Build
import androidx.compose.ui.graphics.FilterQuality
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import app.materialbox.ui.SoftArt
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.view.LayoutInflater
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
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
import app.materialbox.R
import app.materialbox.data.SubEdge
import app.materialbox.data.SubtitleStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/**
 * The picture. With ambient mode on, both engines draw into a TextureView (readable, so the glow can
 * sample it, reported through [onTexture]); otherwise into a SurfaceView, which is a little cheaper.
 */
@Composable
internal fun VideoSurface(
    controller: VideoController,
    subtitleStyle: SubtitleStyle,
    ambient: Boolean,
    aspect: Float?,
    onTexture: (TextureView?) -> Unit,
    /** The view that went; the next video's may already be there. */
    onTextureGone: (View) -> Unit,
) {
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                val view = if (ambient) {
                    LayoutInflater.from(ctx).inflate(R.layout.exo_texture_player, null) as PlayerView
                } else PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
                view.apply {
                    player = controller.player
                    subtitleView?.let { applySubtitleStyle(it, subtitleStyle) }
                    onTexture(videoSurfaceView as? TextureView)
                }
            },
            update = { it.player = controller.player },
            onRelease = { onTextureGone(it.videoSurfaceView ?: it) },
            modifier = Modifier.fillMaxSize(),
        )
        is MpvController -> AndroidView(
            factory = { ctx ->
                if (ambient) {
                    TextureView(ctx).apply {
                        surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            private var surface: Surface? = null
                            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                                surface = Surface(st).also { controller.attachSurface(it) }
                                controller.surfaceSizeChanged(width, height)
                            }
                            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) =
                                controller.surfaceSizeChanged(width, height)
                            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                                controller.detachSurface()
                                surface?.release()
                                surface = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
                        }
                        onTexture(this)
                    }
                } else SurfaceView(ctx).apply {
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.attachSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                            controller.surfaceSizeChanged(width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.detachSurface()
                    })
                }
            },
            onRelease = { onTextureGone(it) },
            // In ambient mode mpv's view takes the video's shape, so the bars stay clear for the glow.
            modifier = if (ambient && aspect != null) {
                Modifier.fillMaxSize().wrapContentSize(Alignment.Center).aspectRatio(aspect)
            } else Modifier.fillMaxSize(),
        )
    }
}

/** Soft, heavily blurred copy of the current frame behind the video. Already blurred by [rememberAmbientGlow]. */
@Composable
internal fun AmbientGlow(frame: State<ImageBitmap?>, visible: Float = 1f) = Spacer(
    // It changes many times a second, so it's only read while drawing: nothing is rebuilt for it.
    Modifier.fillMaxSize().drawBehind {
        val glow = frame.value ?: return@drawBehind
        drawImage(glow, dstSize = IntSize(ceil(size.width).toInt(), ceil(size.height).toInt()), alpha = 0.6f * visible, filterQuality = FilterQuality.High)
    },
)

/**
 * Smooths the glow over time: the running image moves 2% of the way per 100 ms (however often it's
 * sampled), so a scene change drifts in over about 5 seconds, like YouTube's ambient mode. Colours
 * drift instead of jumping, and a lone black snapshot (taken while a frame was being swapped) is
 * ignored. A real cut to black is accepted once it persists.
 */
internal class GlowBlender(private val weight: Float = 0.02f) {
    private var acc: FloatArray? = null
    private var w = 0
    private var h = 0
    private var darkStreak = 0

    /** Whether the glow has reached the colours of the last frame. */
    var settled = false
        private set

    fun add(frame: Bitmap, elapsedMs: Long = 100): Bitmap? {
        val fw = frame.width
        val fh = frame.height
        val px = IntArray(fw * fh)
        frame.getPixels(px, 0, fw, 0, 0, fw, fh)
        val current = acc
        // Start from the first real picture, not the black frame shown before playback begins.
        if (current == null || fw != w || fh != h || (lumaOf(current) < BLACK && luma(px) >= BLACK)) {
            darkStreak = 0
            w = fw; h = fh
            acc = FloatArray(px.size * 3).also { a -> px.forEachIndexed { i, c -> a.set(i, c) } }
            settled = true
            return render()
        }
        if (luma(px) < 0.02f * lumaOf(current)) {
            // Suddenly almost black: wait about half a second to see if it's a real fade.
            darkStreak += elapsedMs.toInt()
            settled = false
            if (darkStreak < DARK_MS_TO_ACCEPT) return null
        } else darkStreak = 0
        val step = if (elapsedMs == 100L) weight
            else 1f - Math.pow((1f - weight).toDouble(), elapsedMs.coerceIn(1, 2_000) / 100.0).toFloat()
        var far = 0f
        for (i in px.indices) {
            for (k in 0..2) {
                val j = i * 3 + k
                val away = ((px[i] shr (16 - 8 * k)) and 0xFF) - current[j]
                current[j] += away * step
                far = maxOf(far, abs(away))
            }
        }
        settled = far < 0.5f
        return render()
    }

    private fun FloatArray.set(i: Int, c: Int) {
        this[i * 3] = ((c shr 16) and 0xFF).toFloat()
        this[i * 3 + 1] = ((c shr 8) and 0xFF).toFloat()
        this[i * 3 + 2] = (c and 0xFF).toFloat()
    }

    private fun render(): Bitmap {
        val a = acc!!
        val out = IntArray(w * h) { i ->
            val j = i * 3
            (0xFF shl 24) or (a[j].roundToInt().coerceIn(0, 255) shl 16) or (a[j + 1].roundToInt().coerceIn(0, 255) shl 8) or a[j + 2].roundToInt().coerceIn(0, 255)
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun luma(px: IntArray): Float =
        px.sumOf { ((it shr 16) and 0xFF) + ((it shr 8) and 0xFF) + (it and 0xFF) }.toFloat() / px.size

    private fun lumaOf(a: FloatArray): Float = a.sum() / (a.size / 3)

    private companion object {
        const val DARK_MS_TO_ACCEPT = 500
        /** Average channel sum below which a frame counts as black (out of 765). */
        const val BLACK = 6f
    }
}

/** Blurs the tiny glow image itself, which is far cheaper than blurring it across the whole screen. */
private fun softened(glow: Bitmap, radius: Int = 2): Bitmap {
    val px = IntArray(glow.width * glow.height)
    glow.getPixels(px, 0, glow.width, 0, 0, glow.width, glow.height)
    return Bitmap.createBitmap(SoftArt.blur(px, glow.width, glow.height, radius), glow.width, glow.height, Bitmap.Config.ARGB_8888)
}

/** A tiny snapshot of the picture (the view is sized to the video, so it's all picture). */
internal fun sampleFrame(view: TextureView): Bitmap? {
    if (!view.isAvailable || view.width <= 0 || view.height <= 0) return null
    val w = 48
    val h = (w * view.height / view.width.toFloat()).roundToInt().coerceAtLeast(1)
    return view.getBitmap(w, h)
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

/**
 * Ambient mode: samples the picture a few times a second, and lets the glow for the black bars glide
 * towards that in between. Moving only with each sample showed as stutter.
 */
@Composable
internal fun rememberAmbientGlow(controller: VideoController, view: TextureView?, active: Boolean): State<ImageBitmap?> {
    val glow = remember { mutableStateOf<ImageBitmap?>(null) }
    val blender = remember(controller) { GlowBlender() }
    LaunchedEffect(view, controller, active) {
        if (view == null || !active) return@LaunchedEffect
        var last = SystemClock.elapsedRealtime()
        var sampled = 0L
        var frame: Bitmap? = null
        while (true) {
            val now = SystemClock.elapsedRealtime()
            // Each sample is a GPU read-back, so there are only a few of them.
            if (frame == null || now - sampled >= if (controller.state.value.isPlaying) SAMPLE_MS else PAUSED_SAMPLE_MS) {
                sampleFrame(view)?.let { frame = it }
                sampled = now
            }
            frame?.let { f ->
                withContext(Dispatchers.Default) { blender.add(f, elapsedMs = (now - last).coerceAtMost(LONGEST_STEP_MS))?.let(::softened) }?.let { glow.value = it.asImageBitmap() }
            }
            last = now
            if (controller.state.value.isPlaying || frame != null && !blender.settled) delay(GLIDE_MS)
            // Nothing moves until the video goes on, or jumps to another place.
            else withTimeoutOrNull(PAUSED_SAMPLE_MS) { controller.state.first { it.isPlaying } }
        }
    }
    return glow
}
private const val SAMPLE_MS = 250L
private const val PAUSED_SAMPLE_MS = 2_000L
/** About as often as the video itself draws. */
private const val GLIDE_MS = 40L
/** After a pause it goes on gliding, rather than catching up at once. */
private const val LONGEST_STEP_MS = 100L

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

/**
 * Lets the screen slow to the video's own frame rate (24 a second for most shows) instead of
 * refreshing at up to 120 Hz. Touching the screen still brings the full rate back.
 */
@Composable
internal fun MatchFrameRate(controller: VideoController, view: TextureView?) {
    val playing by remember(controller) { controller.state.map { it.isPlaying && !it.isBuffering && it.durationMs > 0 }.distinctUntilChanged() }
        .collectAsState(false)
    LaunchedEffect(controller, view, playing) {
        if (view == null || Build.VERSION.SDK_INT < 35) return@LaunchedEffect
        view.requestedFrameRate = controller.frameRate()?.takeIf { playing && it in 10f..120f } ?: View.REQUESTED_FRAME_RATE_CATEGORY_DEFAULT
    }
}
