package app.materialbox.player

import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.screens.nextUnwatched
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPlannerTest {
    private fun ep(s: Int, n: Int) = EpisodeItem(videoId = "tt1:$s:$n", season = s, number = n, title = "E$n")
    private val details = Details(
        item = MediaItem(id = "tt1", type = "series", kind = MediaKind.SERIES, title = "Show"),
        streamType = "series", description = null, background = null, logo = null, year = null,
        runtime = null, genres = emptyList(), rating = null, movie = null,
        seasons = listOf(
            Season(0, "Specials", listOf(ep(0, 1), ep(0, 2))),
            Season(1, "Season 1", listOf(ep(1, 2), ep(1, 1))),
            Season(2, "Season 2", listOf(ep(2, 1))),
        ),
    )

    @Test fun nextEpisodeCrossesSeasonsAndSkipsSpecials() {
        assertEquals("tt1:1:2", PlaybackPlanner.nextEpisode(details, ep(1, 1))?.videoId)
        assertEquals("tt1:2:1", PlaybackPlanner.nextEpisode(details, ep(1, 2))?.videoId)
        assertNull(PlaybackPlanner.nextEpisode(details, ep(2, 1)))
        assertEquals("tt1:0:2", PlaybackPlanner.nextEpisode(details, ep(0, 1))?.videoId)
    }

    @Test fun nextUnwatchedFollowsFurthestWatched() {
        assertEquals("tt1:1:1", nextUnwatched(details, emptySet())?.videoId)
        assertEquals("tt1:2:1", nextUnwatched(details, setOf("tt1:1:2"))?.videoId)
        assertNull(nextUnwatched(details, setOf("tt1:2:1")))
    }

    private fun opt(addon: String, label: String, detail: String?, quality: Int?) =
        StreamOption(addon, label, detail, "https://x/$label", null, emptyMap(), emptyList(), quality)

    @Test fun matcherPrefersSameAddonAndRelease() {
        val previous = opt("AIOStreams", "RD 1080p", "Show.S01E01.1080p.WEB.H264-GROUP", 1080)
        val options = listOf(
            opt("Other", "1080p", "Show.S01E02.1080p.WEB.H264-GROUP", 1080),
            opt("AIOStreams", "RD 2160p", "Show.S01E02.2160p.HDR.HEVC-OTHER", 2160),
            opt("AIOStreams", "RD 1080p", "Show.S01E02.1080p.WEB.H264-GROUP", 1080),
            StreamOption("AIOStreams", "torrent", null, null, "abc", emptyMap(), emptyList(), 1080),
        )
        assertEquals(options[2], StreamMatcher.best(previous, options))
        assertEquals(options[0], StreamMatcher.best(null, options))
        assertNull(StreamMatcher.best(previous, options.takeLast(1)))
    }
}
