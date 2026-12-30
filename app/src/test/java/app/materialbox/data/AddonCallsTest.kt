package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.stremio.AddonCache
import app.materialbox.data.stremio.AddonTroubleException
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

/** How often addons are asked, and what happens when they refuse. */
class AddonCallsTest {
    @get:Rule val tmp = TemporaryFolder()

    private val refusal = """{"id":"aiostreamserror.%7B%7D","type":"movie","name":"[❌] AIOMetadata","description":"429 - Too Many Requests"}"""

    /** An addon with 12 rows, which can be told to refuse. */
    private inner class World(catalogs: Int = 12) {
        val asked = CopyOnWriteArrayList<String>()
        /** How many of the next answers are refusals. */
        @Volatile var refusals = 0
        /** Refuses with an error code instead of a made-up title. */
        @Volatile var code = 200
        var skew = 0L
        @Volatile var episodes = 1
        private val http = OkHttpClient.Builder().addInterceptor { chain ->
            val path = chain.request().url.encodedPath
            asked += path
            val refuse = synchronized(this) { (refusals > 0).also { if (it) refusals-- } }
            val body = when {
                "/catalog/" in path -> if (refuse) """{"metas":[$refusal]}""" else """{"metas":[{"id":"tt1","type":"series","name":"Saltwind"}]}"""
                else -> """{"meta":${if (refuse) refusal else """{"id":"tt1","type":"series","name":"Saltwind","videos":[${(1..episodes).joinToString { """{"id":"tt1:1:$it","season":1,"episode":$it}""" }}]}"""}}"""
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (refuse) code else 200).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        private val rows = (1..catalogs).joinToString { """{"type":"series","id":"c$it","name":"Row $it"}""" }
        private val addon = InstalledAddon("https://addon.test/secret/manifest.json", StremioClient(http).json.decodeFromString(
            StremioManifest.serializer(), """{"id":"a","name":"A","version":"1","types":["series"],"resources":["catalog","meta"],"catalogs":[$rows]}""",
        ))

        /** The app as it is after being opened again: only what's on disk is left. */
        fun opened(now: () -> Long = { System.currentTimeMillis() + skew }) = ContentRepository(
            StremioClient(http, AddonCache(tmp.root), now),
            object : AddonSource { override val addons = flowOf(listOf(addon)) },
        )
    }

    private val show = MediaItem("tt1", "series", MediaKind.SERIES, "Saltwind")

    @Test fun openingTheAppAgainAsksNothing() = runBlocking {
        val w = World()
        assertEquals(12, w.opened().home().size)
        assertEquals(12, w.asked.size)
        assertEquals(12, w.opened().home().size)
        assertEquals("the second opening uses what's saved", 12, w.asked.size)
        w.opened().home(fresh = true)
        assertEquals("pulling down asks for all of them", 24, w.asked.size)
        w.skew = 4 * 3_600_000L
        w.opened().home()
        assertEquals("and so does an opening hours later", 36, w.asked.size)
    }

    @Test fun repeatsInAnAddonsAnswersAreShownOnce() = runBlocking {
        val item = """{"id":"tt1","type":"series","name":"Saltwind"}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val body = if ("/catalog/" in chain.request().url.encodedPath) """{"metas":[$item,$item]}"""
            else """{"meta":{"id":"tt1","type":"series","name":"Saltwind","videos":[{"id":"tt1:1:1","season":1,"episode":1},{"id":"tt1:1:1","season":1,"episode":1},{"id":"tt1:1:2","season":1,"episode":2}]}}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("x").body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val cat = """{"type":"series","id":"c","name":"Row"}"""
        val addon = InstalledAddon("https://addon.test/manifest.json", StremioClient(http).json.decodeFromString(
            StremioManifest.serializer(), """{"id":"a","name":"A","version":"1","types":["series"],"resources":["catalog","meta"],"catalogs":[$cat,$cat]}""",
        ))
        val content = ContentRepository(StremioClient(http, AddonCache(tmp.root)), object : AddonSource { override val addons = flowOf(listOf(addon)) })
        assertEquals(listOf("tt1"), content.home().single().items.map { it.id })
        assertEquals(1, content.homeCatalogs(listOf(addon)).size)
        assertEquals(listOf("tt1:1:1", "tt1:1:2"), content.details(show).seasons.single().episodes.map { it.videoId })
    }

    @Test fun searchingWithoutAConnectionSaysSoInsteadOfFindingNothing() = runBlocking {
        val http = OkHttpClient.Builder().addInterceptor { throw java.net.UnknownHostException("addon.test") }.build()
        val addon = InstalledAddon("https://addon.test/manifest.json", StremioClient(http).json.decodeFromString(
            StremioManifest.serializer(), """{"id":"a","name":"A","version":"1","types":["series"],"resources":["catalog"],"catalogs":[{"type":"series","id":"c","name":"Row","extra":[{"name":"search"}]}]}""",
        ))
        val content = ContentRepository(StremioClient(http), object : AddonSource { override val addons = flowOf(listOf(addon)) })
        assertTrue(attempt { content.search("saltwind") }.exceptionOrNull() is java.io.IOException)
    }

    @Test fun aNewEpisodeIsThereWhenAskedFor() = runBlocking {
        val w = World()
        fun count(d: app.materialbox.data.model.Details) = d.seasons.single().episodes.size
        w.opened().details(show)
        w.episodes = 2
        assertEquals("a refresh shows it at once", 2, count(w.opened().details(show, maxAge = 0)))
        w.episodes = 3
        assertEquals("nothing is asked again right after", 2, count(w.opened().details(show, PAGE_AGE)))
        w.skew = 11 * 60_000L
        assertEquals("what's saved is shown first", 2, count(w.opened().details(show, ANY_AGE)))
        assertEquals("opening the page finds it by itself", 3, count(w.opened().details(show, PAGE_AGE)))
        w.episodes = 4
        assertEquals("another device asks to play it", 4, count(w.opened().detailsWith(show, "tt1:1:4")))
    }

    @Test fun aRefreshIsNeverAnsweredFromBefore() = runBlocking {
        val w = World()
        val stopped = System.currentTimeMillis()
        // Even when no time at all has passed since the last answer.
        val app = w.opened { stopped }
        app.details(show)
        w.episodes = 2
        assertEquals(2, app.details(show, maxAge = 0).seasons.single().episodes.size)
    }

    @Test fun theSameTitleIsAskedOnce() = runBlocking {
        val w = World()
        val app = w.opened()
        val all = coroutineScope { (1..5).map { async { app.details(show) } }.awaitAll() }
        assertTrue(all.all { it.item.title == "Saltwind" })
        assertEquals(1, w.asked.size)
    }

    @Test fun requestsAreSpreadOut() = runBlocking {
        val w = World()
        val from = System.nanoTime()
        w.opened().home()
        val ms = (System.nanoTime() - from) / 1_000_000
        assertTrue("12 rows took $ms ms", ms in 1_100..5_000)
    }

    @Test fun aRefusalIsNeverShownAsATitle() = runBlocking {
        val w = World()
        w.refusals = 1
        assertEquals("asked again a little later", "Saltwind", w.opened().details(show).item.title)
        assertEquals(2, w.asked.size)
        // Hours later the addon refuses: the saved copy is shown.
        w.skew = 24 * 3_600_000L
        w.refusals = 1
        val old = w.opened().details(show)
        assertEquals("Saltwind", old.item.title)
        assertEquals(1, old.seasons.size)
        assertEquals("the saved copy is there at once", 3, w.asked.size)
    }

    @Test fun anAddonThatKeepsRefusingIsReportedPlainly() = runBlocking {
        for (code in listOf(200, 429)) {
            val w = World()
            w.code = code
            w.refusals = 99
            val e = attempt { w.opened().details(show) }.exceptionOrNull()
            assertTrue("$e", e is AddonTroubleException && e.busy)
            assertTrue("no addresses in the message", "addon.test" !in e!!.message!!)
            assertEquals(3, w.asked.size)
        }
    }

    @Test fun refusedRowsAreLeftOutOfHome() = runBlocking {
        val w = World(catalogs = 2)
        w.opened().home()
        w.refusals = 2
        val rows = w.opened().home(fresh = true)
        assertEquals(listOf("Saltwind", "Saltwind"), rows.flatMap { it.items }.map { it.title })
    }

    @Test fun picturesAreTriedAgain() {
        var calls = 0
        val waited = mutableListOf<Long>()
        val http = OkHttpClient.Builder().addInterceptor(RetryPictures(sleep = { waited += it })).addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (++calls < 3) 429 else 200).message("x").body("".toResponseBody()).build()
        }.build()
        http.newCall(Request.Builder().url("https://pictures.test/1.jpg").build()).execute().use { assertEquals(200, it.code) }
        assertEquals(listOf(1_000L, 3_000L), waited)
    }
}
