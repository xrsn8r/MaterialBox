package app.materialbox.player

import android.content.Context
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.text.TextOutput

/** ExoPlayer's renderers, with subtitles that can be shown earlier or later than the file says. */
@OptIn(UnstableApi::class)
internal class ShiftedSubtitles(context: Context) : DefaultRenderersFactory(context) {
    /** Positive: subtitles come later. Set on the main thread, read on the playback thread. */
    @Volatile var delayMs = 0L

    override fun buildTextRenderers(context: Context, output: TextOutput, outputLooper: Looper, extensionRendererMode: Int, out: ArrayList<Renderer>) {
        val built = ArrayList<Renderer>()
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, built)
        built.mapTo(out) { Shifted(it) { delayMs } }
    }

    /** Tells the subtitle renderer it's earlier (or later) than it is. */
    internal class Shifted(inner: Renderer, private val delayMs: () -> Long) : ForwardingRenderer(inner) {
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) = super.render(positionUs - delayMs() * 1_000, elapsedRealtimeUs)
    }
}
