package app.materialbox.player

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

class DefaultLanguagesTest {
    private val ja = Locale.forLanguageTag("ja").displayLanguage
    private val en = Locale.forLanguageTag("en").displayLanguage

    @Test
    fun animeGetsJapaneseAudioAndEnglishSubtitles() {
        val t = (null as ShowTracks?).withDefaults(DefaultLanguages(), anime = true)
        assertEquals(TrackChoice(language = ja), t.audio)
        assertEquals(TrackChoice(language = en), t.subtitle)
    }

    @Test
    fun showsGetEnglishAudioAndNoSubtitles() {
        val t = (null as ShowTracks?).withDefaults(DefaultLanguages(), anime = false)
        assertEquals(TrackChoice(language = en), t.audio)
        assertEquals(TrackChoice(off = true), t.subtitle)
    }

    @Test
    fun aShowsOwnPickWins() {
        val saved = ShowTracks(audio = TrackChoice(language = en, label = "English"))
        val t = saved.withDefaults(DefaultLanguages(), anime = true)
        assertEquals(saved.audio, t.audio)
        assertEquals(TrackChoice(language = en), t.subtitle)
    }

    @Test
    fun fullSubtitlesBeatSignsAndSongs() {
        val tracks = listOf(
            TrackInfo("1", "Signs & Songs · $en", en, false),
            TrackInfo("2", "Full · $en", en, false),
        )
        assertEquals(TrackMatcher.Pick.Track("2"), TrackMatcher.pick(tracks, TrackChoice(language = en)))
    }
}
