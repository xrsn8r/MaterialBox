package app.materialbox.tv

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import app.materialbox.data.SubtitleStyle
import app.materialbox.player.DrawsOnSurface
import app.materialbox.player.ExoController
import app.materialbox.player.MpvController
import app.materialbox.player.VideoController
import app.materialbox.player.applySubtitleStyle
import app.materialbox.player.from
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** SurfaceView for both engines: the cheapest path, and the one that lets the TV's hardware compose video. */
@OptIn(UnstableApi::class)
@Composable
internal fun TvVideoSurface(controller: VideoController, style: SubtitleStyle) {
    when (controller) {
        is ExoController -> AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    isFocusable = false
                    player = controller.player
                }
            },
            update = { view -> view.player = controller.player; view.subtitleView?.let { applySubtitleStyle(it, style) } },
            modifier = Modifier.fillMaxSize(),
        )
        is DrawsOnSurface -> AndroidView(
            factory = { ctx ->
                SurfaceView(ctx).apply {
                    isFocusable = false
                    holder.addCallback(object : SurfaceHolder.Callback {
                        override fun surfaceCreated(holder: SurfaceHolder) = controller.attachSurface(holder.surface)
                        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) =
                            controller.surfaceSizeChanged(width, height)
                        override fun surfaceDestroyed(holder: SurfaceHolder) = controller.detachSurface()
                    })
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
    }
}


/**
 * mpv sometimes can't play a file on the TV's hardware (it sits on the first frame at 0:00, often
 * with 4K HDR or Dolby Vision files). If nothing moves for 20 seconds, play it in ExoPlayer instead.
 * Only once the file has loaded, it isn't paused or buffering, and the clock hasn't moved at all for
 * 15 seconds; a slow start, a pause or a seek from the phone's remote doesn't count.
 */
@Composable
internal fun SwapWhenStuck(controller: VideoController, onStuck: () -> Unit) {
    val swap by rememberUpdatedState(onStuck)
    LaunchedEffect(controller) {
        if (controller !is MpvController) return@LaunchedEffect
        var still = 0
        var last = -1L
        var moved = false
        while (still < 15 && !moved) {
            delay(1_000)
            val s = controller.state.value
            if (s.error != null || s.ended) return@LaunchedEffect
            val ready = s.durationMs > 0 && s.isPlaying && !s.isBuffering
            when {
                !ready -> { still = 0; last = -1 }
                last >= 0 && abs(s.positionMs - last) > 300 -> moved = true
                else -> { still++; last = s.positionMs }
            }
        }
        if (!moved) swap()
    }
}
