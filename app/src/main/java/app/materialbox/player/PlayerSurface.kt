@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package app.materialbox.player

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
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
import androidx.compose.foundation.Image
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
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
internal fun AmbientGlow(frame: ImageBitmap?, visible: Float = 1f) {
    if (frame == null) return
    Image(
        bitmap = frame,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        filterQuality = FilterQuality.High,
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer { alpha = 0.6f * visible },
    )
}

/**
 * The glow around the watch view's player: into the status bar above it and over the top of the page
 * below, fading out. Weaker than in fullscreen (and more so on a light page), as text sits on it.
 */
@Composable
internal fun WatchGlow(frame: ImageBitmap?, playerBottom: Dp, visible: Float, modifier: Modifier = Modifier) {
    if (frame == null || visible <= 0f) return
    val strength = if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) 0.42f else 0.3f
    val reach = 320.dp
    // Stretched over a page of text, shapes would show: only the colours should.
    val soft = remember(frame) { softened(frame.asAndroidBitmap(), radius = 7).asImageBitmap() }
    Image(
        bitmap = soft,
        contentDescription = null,
        contentScale = ContentScale.FillBounds,
        filterQuality = FilterQuality.High,
        modifier = modifier
            .fillMaxWidth()
            .height(playerBottom + reach)
            .graphicsLayer { alpha = strength * visible; compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val from = playerBottom.toPx()
                // Eased, so there's no visible line where it ends.
                drawRect(
                    Brush.verticalGradient(
                        0f to Color.Black, 0.25f to Color.Black.copy(alpha = 0.75f), 0.6f to Color.Black.copy(alpha = 0.25f), 1f to Color.Transparent,
                        startY = from, endY = size.height,
                    ),
                    blendMode = BlendMode.DstIn,
                )
            },
    )
}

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
            return render()
        }
        if (luma(px) < 0.02f * lumaOf(current)) {
            // Suddenly almost black: wait about half a second to see if it's a real fade.
            darkStreak += elapsedMs.toInt()
            if (darkStreak < DARK_MS_TO_ACCEPT) return null
        } else darkStreak = 0
        val step = if (elapsedMs == 100L) weight
            else 1f - Math.pow((1f - weight).toDouble(), elapsedMs.coerceIn(1, 2_000) / 100.0).toFloat()
        for (i in px.indices) {
            val c = px[i]
            val j = i * 3
            current[j] += (((c shr 16) and 0xFF) - current[j]) * step
            current[j + 1] += (((c shr 8) and 0xFF) - current[j + 1]) * step
            current[j + 2] += ((c and 0xFF) - current[j + 2]) * step
        }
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
            (0xFF shl 24) or (a[j].toInt().coerceIn(0, 255) shl 16) or (a[j + 1].toInt().coerceIn(0, 255) shl 8) or a[j + 2].toInt().coerceIn(0, 255)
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

/** Ambient mode: samples the picture a few times a second and blends it into the glow for the black bars. */
@Composable
internal fun rememberAmbientGlow(controller: VideoController, view: TextureView?, active: Boolean): ImageBitmap? {
    var glow by remember { mutableStateOf<ImageBitmap?>(null) }
    val blender = remember(controller) { GlowBlender() }
    LaunchedEffect(view, controller, active) {
        if (view == null || !active) return@LaunchedEffect
        var last = System.currentTimeMillis()
        while (true) {
            val now = System.currentTimeMillis()
            sampleFrame(view)?.let { frame ->
                withContext(Dispatchers.Default) { blender.add(frame, elapsedMs = now - last)?.let(::softened) }?.let { glow = it.asImageBitmap() }
            }
            last = now
            // Each sample is a GPU read-back. The blend takes seconds, so 4 a second is plenty.
            delay(if (controller.state.value.isPlaying) 250 else 2_000)
        }
    }
    return glow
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
