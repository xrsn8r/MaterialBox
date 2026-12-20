package app.materialbox.data

import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class AnimeSkipTest {
    // Shape of a real findEpisodesByShowId answer (Frieren), including a duplicate submission.
    private val episodes = SkipTimesRepository.parseAnimeSkipEpisodes(Json.parseToJsonElement("""
        [{"number":"1","season":"1","baseDuration":1559.8,"timestamps":[
            {"at":0,"type":{"name":"New Intro"}},{"at":90.04,"type":{"name":"Canon"}},
            {"at":1131.9,"type":{"name":"Title Card"}},{"at":1137,"type":{"name":"Canon"}},
            {"at":1460,"type":{"name":"New Credits"}},{"at":1550,"type":{"name":"Preview"}}]},
         {"number":"2","season":"1","baseDuration":1439.9,"timestamps":[{"at":0,"type":{"name":"Intro"}},{"at":91.5,"type":{"name":"Canon"}}]},
         {"number":"2","season":"1","baseDuration":1559.9,"timestamps":[
            {"at":0,"type":{"name":"Recap"}},{"at":40,"type":{"name":"Intro"}},{"at":130,"type":{"name":"Canon"}},
            {"at":1460.1,"type":{"name":"Credits"}}]}]
    """))

    @Test fun sectionsRunToTheNextMark() {
        val segs = SkipTimesRepository.animeSkipSegments(SkipTimesRepository.pickEpisode(episodes, 1, 1)!!)
        assertEquals(
            listOf(
                SkipSegment(SkipSegment.Kind.OPENING, 0, 90_040),
                SkipSegment(SkipSegment.Kind.ENDING, 1_460_000, 1_550_000),
                SkipSegment(SkipSegment.Kind.PREVIEW, 1_550_000, 1_559_800),
            ),
            segs,
        )
    }

    @Test fun picksTheMostDetailedSubmission() {
        val ep = SkipTimesRepository.pickEpisode(episodes, 1, 2)!!
        assertEquals(4, ep.timestamps.size)
        assertEquals(SkipSegment.Kind.RECAP, SkipTimesRepository.animeSkipSegments(ep).first().kind)
        assertNull(SkipTimesRepository.pickEpisode(episodes, 1, 3))
        // A different season number doesn't borrow season 1's times.
        assertNull(SkipTimesRepository.pickEpisode(episodes, 2, 1))
    }

    @Test fun matchesShowNames() {
        val results = Json.parseToJsonElement("""
            [{"id":"a","name":"Frieren: Beyond Journey's End"},{"id":"b","name":"Frieren"}]
        """).jsonArray
        assertEquals("b", SkipTimesRepository.pickShow(results, "Frieren"))
        assertEquals("a", SkipTimesRepository.pickShow(results.drop(0).take(1), "Frieren"))
        assertNull(SkipTimesRepository.pickShow(results, "Bocchi the Rock!"))
    }
}

class CalendarTest {
    private fun ep(n: Int, released: String?) = EpisodeItem("tt1:1:$n", 1, n, "E$n", released = released)

    @Test fun keepsAWeekBackToTwoMonthsAhead() {
        val details = Details(
            item = MediaItem("tt1", "series", MediaKind.SERIES, "Show"),
            streamType = "series", description = null, background = null, logo = null, year = null,
            runtime = null, genres = emptyList(), rating = null, movie = null,
            seasons = listOf(
                Season(0, "Specials", listOf(EpisodeItem("tt1:0:1", 0, 1, "Special", released = "2026-12-21T00:00:00.000Z"))),
                Season(1, "Season 1", listOf(
                    ep(1, "2026-11-01T00:00:00.000Z"),
                    ep(2, "2026-12-15T02:00:00.000Z"),
                    ep(3, "2026-12-22T02:00:00Z"),
                    ep(4, "2027-06-01"),
                    ep(5, null),
                )),
            ),
        )
        val got = CalendarRepository.select(listOf(details), LocalDate.of(2026, 12, 20), ZoneId.of("UTC"))
        assertEquals(listOf(2, 3), got.map { it.episode.number })
        assertEquals(LocalDate.of(2026, 12, 22), got[1].date)
        assertEquals(LocalDate.of(2027, 6, 1), CalendarRepository.parseDate("2027-06-01", ZoneId.of("UTC")))
    }
}

class DownloadNameTest {
    @Test fun safeFileNames() {
        assertEquals("Frieren - S1 E2.mkv", DownloadRepository.fileName("Frieren", "S1 · E2", "https://x/a/b.MKV?token=1"))
        assertEquals("Re Zero - Episode 3.mp4", DownloadRepository.fileName("Re:Zero", "Episode 3", "https://x/v.mp4"))
        assertEquals("Movie - Movie.mkv", DownloadRepository.fileName("Movie", "Movie", "https://x/resolve/abc"))
    }
}

class SimklRemovalTest {
    @Test fun removalBodyUsesShowOrMovieIds() {
        val show = MediaItem("tt0903747", "series", MediaKind.SERIES, "Breaking Bad")
        val body = SimklBodies.removal(show, null)!!
        assertEquals("tt0903747", body["shows"]!!.jsonArray[0].jsonObject["ids"]!!.jsonObject["imdb"]!!.toString().trim('"'))
        val anime = MediaItem("tvdb:267440", "series", MediaKind.ANIME, "Attack on Titan")
        assertEquals("16498", SimklBodies.removal(anime, MalEpisode(16498, 1))!!["shows"]!!.jsonArray[0].jsonObject["ids"]!!.jsonObject["mal"]!!.toString())
        assertNull(SimklBodies.removal(show.copy(id = "kitsu:1"), null))
    }
}
