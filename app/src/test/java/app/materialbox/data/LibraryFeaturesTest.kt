package app.materialbox.data

import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnimeMappingTest {
    @Test fun sourceOfKnownPrefixes() {
        assertEquals("thetvdb" to "81797", AnimeMapping.sourceOf("tvdb:81797"))
        assertEquals("kitsu" to "7442", AnimeMapping.sourceOf("kitsu:7442:3"))
        assertEquals("myanimelist" to "16498", AnimeMapping.sourceOf("mal:16498"))
        assertNull(AnimeMapping.sourceOf("tt2560140"))
        assertNull(AnimeMapping.sourceOf("kitsu:abc"))
    }

    @Test fun seasonEntriesSkipMoviesAndOvasOutsideSpecials() {
        val entries = AnimeMapping.parseTvdbEntries(Json.parseToJsonElement("""
            [{"myanimelist":38524,"thetvdb-season":3,"media":"TV"},
             {"myanimelist":35760,"thetvdb-season":3,"media":"TV"},
             {"myanimelist":40000,"thetvdb-season":3,"media":"MOVIE"},
             {"myanimelist":41000,"thetvdb-season":3,"media":"OVA"},
             {"myanimelist":42000,"thetvdb-season":0,"media":"OVA"},
             {"thetvdb-season":3},
             {"myanimelist":16498,"thetvdb-season":1,"media":"TV"}]
        """))
        assertEquals(listOf(35760, 38524), AnimeMapping.entriesForSeason(entries, 3).map { it.malId })
        assertEquals(listOf(42000), AnimeMapping.entriesForSeason(entries, 0).map { it.malId })
    }

    @Test fun splitWalksEpisodeCounts() {
        // Attack on Titan season 3: part 1 has 12 episodes, part 2 follows.
        val parts = listOf(35760 to 12, 38524 to null)
        assertEquals(MalEpisode(35760, 12), AnimeMapping.split(parts, 12))
        assertEquals(MalEpisode(38524, 1), AnimeMapping.split(parts, 13))
        assertEquals(MalEpisode(38524, 10), AnimeMapping.split(parts, 22))
        // Unknown count stops the walk at that entry.
        assertEquals(MalEpisode(1, 20), AnimeMapping.split(listOf(1 to null, 2 to 12), 20))
        assertNull(AnimeMapping.split(parts, 0))
    }
}

class SimklBodiesTest {
    private val show = MediaItem(id = "tt0903747", type = "series", kind = MediaKind.SERIES, title = "Breaking Bad")
    private val movie = MediaItem(id = "tt1375666", type = "movie", kind = MediaKind.MOVIE, title = "Inception")
    private val anime = MediaItem(id = "tvdb:267440", type = "series", kind = MediaKind.ANIME, title = "Attack on Titan")

    @Test fun episodeHistoryUsesImdbAndSeason() {
        val body = SimklBodies.history(show, 2, 5, isMovie = false, mal = null)!!
        val entry = body["shows"]!!.jsonArray[0].jsonObject
        assertEquals("tt0903747", entry["ids"]!!.jsonObject["imdb"]!!.jsonPrimitive.content)
        val season = entry["seasons"]!!.jsonArray[0].jsonObject
        assertEquals(2, season["number"]!!.jsonPrimitive.content.toInt())
        assertEquals(5, season["episodes"]!!.jsonArray[0].jsonObject["number"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun animeHistoryUsesMalEntryEpisode() {
        val body = SimklBodies.history(anime, 3, 13, isMovie = false, mal = MalEpisode(38524, 1))!!
        val entry = body["shows"]!!.jsonArray[0].jsonObject
        assertEquals(38524, entry["ids"]!!.jsonObject["mal"]!!.jsonPrimitive.content.toInt())
        val season = entry["seasons"]!!.jsonArray[0].jsonObject
        assertEquals(1, season["number"]!!.jsonPrimitive.content.toInt())
        assertEquals(1, season["episodes"]!!.jsonArray[0].jsonObject["number"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun movieHistoryAndPlanToWatch() {
        val h = SimklBodies.history(movie, 0, 0, isMovie = true, mal = null)!!
        assertEquals("tt1375666", h["movies"]!!.jsonArray[0].jsonObject["ids"]!!.jsonObject["imdb"]!!.jsonPrimitive.content)
        val p = SimklBodies.planToWatch(movie, null)!!
        assertEquals("plantowatch", p["movies"]!!.jsonArray[0].jsonObject["to"]!!.jsonPrimitive.content)
        // Unknown ID schemes can't be synced.
        assertNull(SimklBodies.planToWatch(movie.copy(id = "kitsu:1"), null))
    }

    @Test fun parsesAllItems() {
        val entries = SimklBodies.parseAllItems(Json.parseToJsonElement("""
            {"movies":[{"status":"plantowatch","movie":{"title":"Inception","year":2010,"poster":"ab/cd","ids":{"imdb":"tt1375666","tmdb":27205}}}],
             "shows":[{"status":"watching","show":{"title":"Severance","ids":{"tvdb":371980}}}],
             "anime":[{"status":"completed","show":{"title":"Frieren","ids":{"mal":52991}}},
                      {"status":"mystery","show":{"title":"Nope","ids":{"mal":1}}}]}
        """))
        assertEquals(3, entries.size)
        val m = entries[0]
        assertEquals(SimklStatus.PLAN_TO_WATCH, m.status)
        assertEquals("tt1375666", m.appId)
        assertEquals("https://simkl.in/posters/ab/cd_m.jpg", m.poster)
        assertEquals("tvdb:371980", entries[1].appId)
        assertEquals(SimklStatus.COMPLETED, entries[2].status)
        assertNull(entries[2].appId)
        assertEquals(52991, entries[2].malId)
    }
}

class SkipTimesTest {
    @Test fun parsesOpeningsAndEndings() {
        val segs = SkipTimesRepository.parse(Json.parseToJsonElement("""
            {"found":true,"results":[
              {"interval":{"startTime":1310.5,"endTime":1400.0},"skipType":"ed","skipId":"a","episodeLength":1420.0},
              {"interval":{"startTime":85.2,"endTime":175.2},"skipType":"op","skipId":"b","episodeLength":1420.0},
              {"interval":{"startTime":10,"endTime":5},"skipType":"op"},
              {"interval":{"startTime":1,"endTime":5},"skipType":"recap"}]}
        """))
        assertEquals(2, segs.size)
        assertEquals(SkipSegment(SkipSegment.Kind.OPENING, 85_200, 175_200), segs[0])
        assertEquals(SkipSegment.Kind.ENDING, segs[1].kind)
        assertEquals(emptyList<SkipSegment>(), SkipTimesRepository.parse(Json.parseToJsonElement("""{"found":false,"results":[]}""")))
    }
}

class SimklAuthTest {
    private fun obj(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test fun parsesDeviceCode() {
        // Shape of a real /oauth2/device answer.
        val pin = SimklBodies.parseDevice(obj("""
            {"device_code":"abc","user_code":"FK9F-GVS2","verification_uri":"https://simkl.com/pin",
             "verification_uri_complete":"https://simkl.com/pin?user_code=FK9F-GVS2","expires_in":900,"interval":5}
        """))!!
        assertEquals("FK9F-GVS2", pin.userCode)
        assertEquals("abc", pin.deviceCode)
        assertEquals("https://simkl.com/pin?user_code=FK9F-GVS2", pin.verificationUrl)
        assertEquals(5, pin.intervalSec)
        assertNull(SimklBodies.parseDevice(obj("""{"error":"invalid_client"}""")))
    }

    @Test fun parsesTokenPolls() {
        assertEquals(SimklBodies.Poll.Pending, SimklBodies.parseTokenPoll(obj("""{"error":"authorization_pending"}""")))
        assertEquals(SimklBodies.Poll.SlowDown, SimklBodies.parseTokenPoll(obj("""{"error":"slow_down"}""")))
        assert(SimklBodies.parseTokenPoll(obj("""{"error":"expired_token"}""")) is SimklBodies.Poll.Failed)
        assertEquals(
            SimklBodies.Poll.Approved("tok", "ref"),
            SimklBodies.parseTokenPoll(obj("""{"access_token":"tok","token_type":"bearer","refresh_token":"ref"}""")),
        )
    }
}
