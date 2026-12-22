package app.materialbox.player

import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.StreamPrefs
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The rules the phone, TV and Windows players share. */
class PlaybackRulesTest {
    private val opening = SkipSegment(SkipSegment.Kind.OPENING, 60_000, 150_000)
    private val ending = SkipSegment(SkipSegment.Kind.ENDING, 1_300_000, 1_390_000)
    private val segments = listOf(opening, ending)
    private val length = 1_440_000L
    private val episode = EpisodeItem(videoId = "a:1:2", season = 1, number = 2, title = "Two")

    @Test fun skipShowsInsideASegmentUntilItsLastSecondOrDismissal() {
        assertNull(SkipRules.active(segments, 59_999))
        assertEquals(opening, SkipRules.active(segments, 60_000))
        assertNull(SkipRules.active(segments, 149_500))
        assertNull(SkipRules.active(segments, 70_000, ignored = listOf(opening)))
        assertEquals(ending, SkipRules.active(segments, 1_300_000, ignored = listOf(opening)))
    }

    @Test fun skipTimesAreForAnimeEpisodesOnly() {
        assertTrue(SkipRules.applies(SkipMode.BUTTON, MediaKind.ANIME, episode, isMovie = false))
        assertFalse(SkipRules.applies(SkipMode.OFF, MediaKind.ANIME, episode, isMovie = false))
        assertFalse(SkipRules.applies(SkipMode.AUTO, MediaKind.SERIES, episode, isMovie = false))
        assertFalse(SkipRules.applies(SkipMode.AUTO, MediaKind.ANIME, episode, isMovie = true))
    }

    @Test fun upNextStartsAtTheEndingOrTheLastThirtySeconds() {
        assertFalse(UpNextRules.due(segments, 1_299_999, length, ended = false))
        assertTrue(UpNextRules.due(segments, 1_300_000, length, ended = false))
        assertFalse(UpNextRules.due(emptyList(), length - 30_001, length, ended = false))
        assertTrue(UpNextRules.due(emptyList(), length - 30_000, length, ended = false))
        // A 30-second "still downloading" clip never runs on to the next episode.
        assertFalse(UpNextRules.due(emptyList(), 30_000, 30_000, ended = true))
    }

    private fun opt(label: String, detail: String, quality: Int) =
        StreamOption("AIOStreams", label, detail, "https://x/$label", null, emptyMap(), emptyList(), quality)

    @Test fun nextStreamMatchesTheCurrentOneWithinTheFilters() {
        val previous = opt("RD 2160p", "Show.S01E01.2160p.HEVC-GROUP", 2160)
        val uhd = opt("RD 2160p", "Show.S01E02.2160p.HEVC-GROUP", 2160)
        val hd = opt("RD 1080p", "Show.S01E02.1080p.H264-OTHER", 1080)
        assertEquals(uhd, StreamMatcher.forEpisode(previous, listOf(hd, uhd), StreamPrefs()))
        assertEquals(hd, StreamMatcher.forEpisode(previous, listOf(hd, uhd), StreamPrefs(maxQuality = 1080)))
        // Nothing passes the filters: play something rather than nothing.
        assertEquals(uhd, StreamMatcher.forEpisode(previous, listOf(uhd), StreamPrefs(maxQuality = 720)))
        // A lookalike that would have to download first loses to a cached stream.
        val waiting = opt("⏳ 2160p", "Show.S01E02.2160p.HEVC-GROUP", 2160)
        assertEquals(hd, StreamMatcher.forEpisode(previous, listOf(waiting, hd), StreamPrefs()))
    }

    private val request = PlaybackRequest(
        MediaItem(id = "a", type = "series", kind = MediaKind.ANIME, title = "A"), "a:1:2", "Episode 2", "A", "https://x/2",
        emptyMap(), emptyList(), app.materialbox.data.PlayerEngine.MPV, 0,
    )

    @Test fun upNextCanBeFoundAgainAfterSeekingOutOfTheCredits() = runBlocking {
        val never = CompletableDeferred<PlaybackRequest?>()
        var lookups = 0
        val upNext = UpNextState(episode, "Episode 2") { if (++lookups == 1) never.await() else request }
        val first = launch { upNext.find() }
        while (!upNext.loading) yield()
        first.cancel(); first.join()
        assertFalse(upNext.loading)
        assertNotNull(upNext.find())
        assertEquals(request, upNext.request)
        upNext.find()
        assertEquals(2, lookups)
    }

    @Test fun upNextReportsWhenNothingIsFound() = runBlocking {
        val upNext = UpNextState(episode, "Episode 2") { error("addon down") }
        assertNull(upNext.find())
        assertTrue(upNext.failed)
        assertFalse(upNext.loading)
    }
}
