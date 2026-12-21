package app.materialbox.data

import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.data.stremio.StremioClient
import kotlinx.serialization.SerializationException
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

class ReliabilityTest {
    private val json = StremioClient(OkHttpClient()).json

    @Test
    fun oneUnreadableEntryDoesNotEmptyTheList() {
        val raw = """[
            {"id":"tt1","type":"movie","kind":"MOVIE","title":"Good one"},
            {"id":"tt2","type":"movie","title":"Missing its kind"},
            {"id":"tt3","type":"series","kind":"SOMETHING_NEW","title":"Unknown kind"},
            {"id":"tt4","type":"series","kind":"SERIES","title":"Also good","extraFromTheFuture":1}
        ]"""
        val items = json.decodeListSafely(MediaItem.serializer(), raw)
        assertEquals(listOf("tt1", "tt4"), items.map { it.id }.filter { it != "tt3" })
        assertTrue(items.none { it.id == "tt2" })
        assertTrue(json.decodeListSafely(MediaItem.serializer(), "not json").isEmpty())
        assertTrue(json.decodeListSafely(MediaItem.serializer(), null).isEmpty())
    }

    @Test
    fun detailsSurviveARoundTripForTheOfflineCopy() {
        val ep = EpisodeItem("kitsu:1:1", 1, 1, "Pilot", released = "2020-01-01")
        val d = Details(
            item = MediaItem("kitsu:1", "anime", MediaKind.ANIME, "Show"),
            streamType = "series", description = "About", background = null, logo = null, year = "2020",
            runtime = null, genres = listOf("Action"), rating = "8.1",
            seasons = listOf(Season(1, "Season 1", listOf(ep))), movie = null,
            extra = ExtraInfo(facts = listOf("Status" to "Ended")),
        )
        val back = json.decodeFromString(Details.serializer(), json.encodeToString(Details.serializer(), d))
        assertEquals(d, back)
    }

    @Test
    fun errorsAreExplainedInPlainWords() {
        assertEquals("You're offline", explain(UnknownHostException("x"), online = false, what = "Home").title)
        assertTrue(explain(UnknownHostException("x"), online = false, what = "Home").offline)
        assertEquals("No addons yet", explain(NoAddonsException(), online = false, what = "Home").title)
        assertEquals("Couldn't reach your addon", explain(UnknownHostException("x"), true, "Home").title)
        assertEquals("Took too long", explain(SocketTimeoutException(), true, "Home").title)
        assertEquals("Not found", explain(IOException("HTTP 404 for https://a/meta"), true, "this title").title)
        assertEquals("Addon is having trouble", explain(IOException("HTTP 502 for https://a"), true, "streams").title)
        assertEquals("Addon refused", explain(IOException("HTTP 403 for https://a"), true, "streams").title)
        assertEquals("Unexpected answer", explain(SerializationException("bad"), true, "Home").title)
    }
}
