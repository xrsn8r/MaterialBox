package app.materialbox.player

import androidx.media3.common.C
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.lang.reflect.Proxy

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SubtitleShiftTest {
    @Test fun laterSubtitlesAreRenderedForAnEarlierMoment() {
        val seen = mutableListOf<Long>()
        val inner = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Renderer::class.java)) { _, m, args -> if (m.name == "render") seen += args[0] as Long; null } as Renderer
        var delay = 0L
        val shifted = ShiftedSubtitles.Shifted(inner) { delay }
        shifted.render(5_000_000, 0)
        delay = 500; shifted.render(5_000_000, 0)
        delay = -250; shifted.render(5_000_000, 0)
        assertEquals(listOf(5_000_000L, 4_500_000L, 5_250_000L), seen)
    }

    /** Only subtitles are shifted, never picture or sound. */
    @Test fun onlyTheTextRendererIsWrapped() {
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val renderers = ShiftedSubtitles(ApplicationProvider.getApplicationContext()).createRenderers(
            handler, object : androidx.media3.exoplayer.video.VideoRendererEventListener {}, object : androidx.media3.exoplayer.audio.AudioRendererEventListener {}, {}, {},
        )
        val shifted = renderers.filterIsInstance<ForwardingRenderer>()
        assertEquals(listOf(C.TRACK_TYPE_TEXT), shifted.map { it.trackType }.distinct())
        assertEquals(renderers.count { it.trackType == C.TRACK_TYPE_TEXT }, shifted.size)
    }

    @Test fun defaultLanguageComesFirstAndPartialTracksAfterFullOnes() {
        val tracks = listOf(
            TrackInfo("1", "Spanish", "Spanish", false), TrackInfo("2", "Signs & Songs · English", "English", true),
            TrackInfo("3", "English", "English", false), TrackInfo("4", "Commentary", null, false),
        )
        assertEquals(listOf("3", "2", "1", "4"), TrackMatcher.arrange(tracks, "english").map { it.id })
        assertEquals(tracks, TrackMatcher.arrange(tracks, null))
        assertEquals(listOf("Spanish" to null, "English" to "Signs & Songs", "English" to null, "Commentary" to null), tracks.map(TrackMatcher::describe))
    }
}
