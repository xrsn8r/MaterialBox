package app.materialbox.data

import app.materialbox.data.model.EpisodeItem
import app.materialbox.ui.components.episodeMarks
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PrepUpdateTest {
    private fun ep(n: Int, season: Int = 1) = EpisodeItem(videoId = "tvdb:1:$season:$n", season = season, number = n, title = "E$n")
    private val season = (1..5).map { ep(it) }

    @Test fun marksForUnwatchedEpisode() {
        val marks = episodeMarks(season[2], season, watched = emptySet())
        assertEquals(listOf("Mark as watched", "Mark watched up to here", "Mark season watched"), marks.map { it.label })
        assertEquals(listOf(1, 2, 3), marks[1].episodes.map { it.number })
        assertTrue(marks.all { it.watched })
    }

    @Test fun marksForWatchedSeason() {
        val all = season.map { it.videoId }.toSet()
        val marks = episodeMarks(season[0], season, watched = all)
        assertEquals(listOf("Mark as unwatched", "Mark season unwatched"), marks.map { it.label })
        assertFalse(marks.any { it.watched })
    }

    @Test fun firstEpisodeHasNoUpToHere() {
        val marks = episodeMarks(season[0], season, watched = emptySet())
        assertFalse(marks.any { it.label == "Mark watched up to here" })
    }

    @Test fun rowsFollowSavedOrderAndNewOnesGoLast() {
        val rows = listOf("a", "b", "c", "d")
        assertEquals(listOf("c", "a", "b", "d"), arrangeByOrder(rows, listOf("c", "a", "b")) { it })
        assertEquals(rows, arrangeByOrder(rows, emptyList()) { it })
        assertEquals(listOf("b", "a", "c", "d"), arrangeByOrder(rows, listOf("gone", "b")) { it })
    }

    @Test fun simklEpisodesBodyGroupsByShowAndSeason() {
        val show = JsonObject(mapOf("tvdb" to JsonPrimitive("1")))
        val mal = JsonObject(mapOf("mal" to JsonPrimitive("99")))
        val body = SimklBodies.episodes(listOf(Triple(show, 2, 3), Triple(show, 1, 2), Triple(show, 2, 1), Triple(mal, 1, 7)))
        val shows = body["shows"]!!.jsonArray
        assertEquals(2, shows.size)
        val seasons = shows[0].jsonObject["seasons"]!!.jsonArray
        assertEquals(listOf(1, 2), seasons.map { it.jsonObject["number"]!!.jsonPrimitive.int })
        assertEquals(listOf(1, 3), seasons[1].jsonObject["episodes"]!!.jsonArray.map { it.jsonObject["number"]!!.jsonPrimitive.int })
        assertEquals(mal, shows[1].jsonObject["ids"])
    }
}
