package app.materialbox.player

import android.os.Looper
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class PlayerComfortTest {

    private val tracks = listOf(
        TrackInfo("1", "English", "English", selected = true),
        TrackInfo("2", "Japanese", "Japanese", selected = false),
        TrackInfo("3", "Signs & Songs", "English", selected = false),
    )

    @Test
    fun matchesByLanguageAndLabelFirst() {
        val pick = TrackMatcher.pick(tracks, TrackChoice(language = "English", label = "Signs & Songs"))
        assertEquals(TrackMatcher.Pick.Track("3"), pick)
    }

    @Test
    fun fallsBackToLanguageWhenLabelsDiffer() {
        // Next episode's release names its track differently, same language.
        val pick = TrackMatcher.pick(tracks, TrackChoice(language = "japanese", label = "Japanese 2.0 FLAC"))
        assertEquals(TrackMatcher.Pick.Track("2"), pick)
    }

    @Test
    fun offAndNoMatch() {
        assertEquals(TrackMatcher.Pick.Off, TrackMatcher.pick(tracks, TrackMatcher.choiceFor(null)))
        assertEquals(TrackMatcher.Pick.None, TrackMatcher.pick(tracks, TrackChoice(language = "German", label = "German")))
    }

    @Test
    fun showTracksKeepsBothTypes() {
        val s = ShowTracks().with(TrackType.AUDIO, TrackChoice(language = "Japanese"))
            .with(TrackType.SUBTITLE, TrackChoice(off = true))
        assertEquals("Japanese", s.of(TrackType.AUDIO)?.language)
        assertTrue(s.of(TrackType.SUBTITLE)!!.off)
    }

    private class FakeController : VideoController {
        val flow = MutableStateFlow(PlaybackState(isPlaying = true, isBuffering = false, positionMs = 5_000, durationMs = 60_000))
        override val state: StateFlow<PlaybackState> = flow
        override val engineName = "fake"
        var seekedTo = -1L
        override fun togglePlay() { flow.value = flow.value.copy(isPlaying = !flow.value.isPlaying) }
        override fun seekTo(positionMs: Long) { seekedTo = positionMs; flow.value = flow.value.copy(positionMs = positionMs) }
        override fun tracks(type: TrackType) = emptyList<TrackInfo>()
        override fun selectTrack(type: TrackType, id: String?) {}
        override fun pause() { flow.value = flow.value.copy(isPlaying = false) }
        override fun release() {}
    }

    @Test
    fun sessionPlayerMirrorsAndControlsTheEngine() {
        val engine = FakeController()
        val player = SessionPlayer(engine, MediaMetadata.Builder().setTitle("Frieren").build())
        assertEquals(Player.STATE_READY, player.playbackState)
        assertTrue(player.playWhenReady)
        assertEquals(60_000L, player.duration)
        assertEquals("Frieren", player.mediaMetadata.title.toString())

        player.pause()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(false, engine.state.value.isPlaying)

        player.play()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(true, engine.state.value.isPlaying)

        player.seekForward()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(15_000L, engine.seekedTo)
        player.release()
    }
}
