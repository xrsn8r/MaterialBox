package app.materialbox.data

import app.materialbox.data.ai.AiException
import app.materialbox.data.ai.AiModel
import app.materialbox.data.ai.OpenRouterClient
import app.materialbox.data.ai.OpenRouterParser
import app.materialbox.data.ai.RawPick
import app.materialbox.data.ai.SuggestionPrompt
import app.materialbox.data.ai.SuggestionsRepository
import app.materialbox.data.ai.SuggestionsRepository.Status
import app.materialbox.data.ai.TitleMatch
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import app.materialbox.data.ai.modelSections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CopyOnWriteArrayList

class SuggestionsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    @After fun stop() = scope.cancel()

    private class MemoryStore : PrefStore {
        override val data = MutableStateFlow<Map<String, Any>>(emptyMap())
        override suspend fun edit(block: (MutableMap<String, Any>) -> Unit) { data.value = data.value.toMutableMap().also(block) }
    }

    private fun title(id: String, name: String, year: String? = null, kind: MediaKind = MediaKind.SERIES) =
        MediaItem(id, if (kind == MediaKind.MOVIE) "movie" else "series", kind, name, year = year)

    private val models = OpenRouterParser.models(Json.parseToJsonElement(javaClass.classLoader!!.getResource("openrouter_models.json")!!.readText()))
    private fun model(id: String) = models.first { it.id == id }

    /** Stands in for OpenRouter and an addon whose search knows a few titles. */
    private inner class World(var answer: String, var code: Int = 200) {
        val asked = CopyOnWriteArrayList<String>()
        /** Given before [answer], one per question. */
        val early = ArrayDeque<String>()
        val store = MemoryStore()
        val addonTitles = listOf("Dark" to "2017", "Severance" to "2022", "Pluto" to "2023", "Mushi-Shi" to "2005", "Andor" to "2022", "Silo" to "2023")
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val url = chain.request().url
            val (status, body) = when {
                url.host == "openrouter.ai" -> {
                    if (!url.encodedPath.endsWith("/models")) assertEquals("Bearer sk-test", chain.request().header("Authorization"))
                    chain.request().body?.let { b -> asked += Buffer().also(b::writeTo).readUtf8() }
                    if (code != 200) code to """{"error":{"code":$code,"message":"no"}}"""
                    else 200 to when {
                        url.encodedPath.endsWith("/key") -> "{}"
                        url.encodedPath.endsWith("/models") -> javaClass.classLoader!!.getResource("openrouter_models.json")!!.readText()
                        else -> early.removeFirstOrNull() ?: answer
                    }
                }
                else -> {
                    val q = url.pathSegments.last().removeSuffix(".json").substringAfter("search=")
                    val hits = addonTitles.filter { it.first.contains(q, ignoreCase = true) }
                    200 to """{"metas":[${hits.joinToString { """{"id":"tt${it.first}","type":"series","name":"${it.first}","releaseInfo":"${it.second}-"}""" }}]}"""
                }
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status).message("x")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val stremio = StremioClient(http)
        val library = LibraryRepository(store, stremio.json)
        var now = 1_000_000_000_000L
        val repo = SuggestionsRepository(
            store, OpenRouterClient(http, stremio.json),
            ContentRepository(stremio, object : AddonSource {
                override val addons: Flow<List<InstalledAddon>> = flowOf(listOf(InstalledAddon("https://addon.test/secret-config/manifest.json", stremio.json.decodeFromString(
                    StremioManifest.serializer(),
                    """{"id":"a","name":"A","version":"1","types":["series"],"resources":["catalog"],"catalogs":[{"type":"series","id":"s","name":"S","extra":[{"name":"search","isRequired":true}]}]}""",
                ))))
            }),
            library, tmp.root, stremio.json, scope, now = { now },
        )

        suspend fun watch(vararg names: String) = names.forEach { library.record(WatchEntry(title("id-$it", it, "2020"), "v", "S1 · E1", 95, 100, now)) }
        suspend fun settle() = withTimeout(10_000) { repo.status.first { it !is Status.Working } }
    }

    private fun reply(content: String) = """{"choices":[{"finish_reason":"stop","message":{"content":${Json.encodeToString(kotlinx.serialization.serializer<String>(), content)}}}],"usage":{"cost":0.0021}}"""
    private fun pick(t: String, y: Int) = """{"title":"$t","originalTitle":"$t","year":$y,"type":"series","reason":"Because."}"""

    @Test fun suggestionsComeOnlyFromTheAddonsAndSkipWhatIsKnown() = runBlocking {
        val w = World(reply("""{"rows":[{"heading":"Top","picks":[${listOf(pick("Dark", 2017), pick("Severance", 2022), pick("Made Up Show", 2021), pick("Frieren", 2023), pick("Pluto", 2023)).joinToString()}]},
            {"heading":"Because you liked Frieren","picks":[${listOf(pick("Mushi-Shi", 2005), pick("Andor", 2022), pick("Silo", 2023), pick("Dark", 2017)).joinToString()}]}]}"""))
        w.watch("Frieren", "Monster", "Shogun")
        w.repo.refreshIfDue()
        assertTrue("nothing is sent before there's a key and a model", w.asked.isEmpty())
        w.repo.saveKey(" sk-test ")
        w.repo.setModel(model("~anthropic/claude-haiku-latest"))
        w.repo.refreshIfDue()
        assertEquals(Status.Idle, w.settle())
        val saved = withTimeout(10_000) { w.repo.saved.first { it != null && it.rows.isNotEmpty() }!! }
        assertEquals(listOf("For you", "Because you liked Frieren"), saved.rows.map { it.heading })
        assertEquals(listOf("Dark", "Severance", "Pluto"), saved.rows[0].picks.map { it.item.title })
        assertEquals("no repeats across rows", listOf("Mushi-Shi", "Andor", "Silo"), saved.rows[1].picks.map { it.item.title })
        assertEquals(0.0021, saved.cost!!, 0.0)
        val sent = w.asked.single()
        assertTrue("Frieren (2020, series): 1 episode, recently" in sent)
        assertFalse("addon addresses are never sent", "addon.test" in sent || "secret" in sent)

        // Not again until a day has passed and something new was watched.
        w.repo.refreshIfDue(); w.settle()
        w.now += 25 * 3_600_000L
        w.repo.refreshIfDue(); w.settle()
        assertEquals(1, w.asked.size)
        w.watch("Fallout")
        w.repo.setAutoRefresh(false)
        w.repo.refreshIfDue(); w.settle()
        assertEquals(1, w.asked.size)
        w.repo.setAutoRefresh(true)
        w.repo.decline(saved.rows[0].picks[0].item)
        w.repo.refreshIfDue(); w.settle()
        assertEquals(2, w.asked.size)
        assertTrue("Declined" in w.asked[1] && "- Dark (2017" in w.asked[1])
    }

    @Test fun aRefusedRequestExplainsItselfAndKeepsTheOldRows() = runBlocking {
        val w = World(reply("""{"rows":[{"heading":"Top","picks":[${listOf(pick("Dark", 2017), pick("Silo", 2023), pick("Pluto", 2023)).joinToString()}]}]}"""))
        w.watch("A one", "B two", "C three")
        w.repo.saveKey("sk-test"); w.repo.setModel(model("openrouter/auto"))
        w.repo.refresh(); w.settle()
        w.code = 402
        w.repo.refresh()
        assertEquals(Status.Failed("Your OpenRouter account or key is out of credit."), w.settle())
        assertEquals(3, w.repo.saved.first { it != null && it.rows.isNotEmpty() }!!.rows[0].picks.size)
        w.code = 401
        assertThrows(AiException::class.java) { runBlocking { w.repo.saveKey("sk-test") } }
        // Another profile starts with its own, empty, list.
        w.store.edit { it["sync_profile"] = "kid"; it.remove("ai_suggestions") }
        assertEquals(emptyList<Any>(), withTimeout(10_000) { w.repo.saved.first { it != null && it.rows.isEmpty() } }!!.rows)
    }

    @Test fun askingUsesTheQuestionAndReadsWrappedJson() = runBlocking {
        val w = World(reply("Here you go:\n```json\n{\"rows\":[{\"heading\":\"x\",\"picks\":[${pick("Severance", 2022)}]}]}\n```"))
        w.repo.saveKey("sk-test"); w.repo.setModel(model("openrouter/auto"))
        assertEquals(listOf("Severance"), w.repo.ask("office thriller").map { it.item.title })
        assertTrue("What they want: office thriller" in w.asked.single())
    }

    @Test fun modelsAreReadAndSorted() {
        assertTrue(models.none { it.id.endsWith(":batch") || "banana" in it.id })
        assertEquals("Free", model("~z-ai/glm-latest:free").priceLabel)
        assertEquals("Price varies", model("openrouter/auto").priceLabel)
        assertEquals("Under 1¢ per refresh", model("~anthropic/claude-haiku-latest").priceLabel)
        assertEquals("About 3¢ per refresh", model("~google/gemini-flash-latest").priceLabel)
        val latest = modelSections(models, "").first().second
        assertEquals(latest.sortedBy { it.estimate }, latest)
        assertEquals(listOf("google/gemini-4-neon"), modelSections(models, "gemini neon").single().second.map { it.id })
    }

    /** DeepSeek's thinking used the whole allowance and the user got an error instead of suggestions. */
    @Test fun thinkingThatUsesUpTheAnswerIsSwitchedOff() = runBlocking {
        val w = World(reply("""{"rows":[{"heading":"Top","picks":[${listOf(pick("Dark", 2017), pick("Severance", 2022), pick("Pluto", 2023)).joinToString()}]}]}"""))
        val cut = """{"choices":[{"finish_reason":"length","message":{"content":null}}],"usage":{"cost":0.004}}"""
        w.early += cut
        w.watch("Frieren", "Monster", "Shogun")
        w.repo.saveKey("sk-test")
        // As saved by 1.16: without the newer facts about the model.
        w.repo.setModel(model("~deepseek/deepseek-flash-latest").copy(maxAnswer = null, canSkipThinking = false))
        w.repo.refresh()
        assertEquals(Status.Idle, w.settle())
        assertEquals(2, w.asked.size)
        assertTrue("""{"effort":"low","exclude":true}""" in w.asked[0])
        assertTrue("""{"effort":"none"}""" in w.asked[1])
        assertEquals("both tries were paid for", 0.0061, w.repo.saved.first { it != null && it.rows.isNotEmpty() }!!.cost!!, 1e-9)
        assertTrue("remembered for next time", w.repo.model.first()!!.canSkipThinking)
        // One that can't stop thinking says so instead of trying forever.
        w.asked.clear(); w.early += cut
        w.repo.setModel(model("~z-ai/glm-latest:free"))
        w.repo.refresh()
        assertTrue(w.settle() is Status.Failed)
        assertEquals(1, w.asked.size)
    }

    @Test fun requestsAskOnlyForWhatTheModelSupports() {
        val full = OpenRouterParser.body(model("~anthropic/claude-haiku-latest"), "s", "u", SuggestionPrompt.schema)
        assertEquals("""{"effort":"low","exclude":true}""", full["reasoning"].toString())
        assertTrue("response_format" in full)
        val plain = OpenRouterParser.body(AiModel("x/y", "Y"), "s", "u", SuggestionPrompt.schema)
        assertEquals(setOf("model", "messages"), plain.keys)
        assertEquals("object", SuggestionPrompt.schema["type"].toString().trim('"'))
        assertThrows(AiException::class.java) { OpenRouterParser.answer(Json.parseToJsonElement("""{"choices":[{"error":{"code":429,"message":"x"}}]}""")) }
        assertThrows(AiException::class.java) { SuggestionPrompt.parse("Sorry, no.", Json) }
        assertTrue(full["messages"].toString().isNotEmpty() && full.jsonObject.isNotEmpty())
    }

    @Test fun titlesMatchTheRightVersion() {
        val found = listOf(title("1", "Dune", "1984", MediaKind.MOVIE), title("2", "Dune", "2021", MediaKind.MOVIE), title("3", "Dune", "2021"))
        assertEquals("2", TitleMatch.best(RawPick("Dune", year = 2021, type = "movie"), found)?.id)
        assertNull(TitleMatch.best(RawPick("Dune", year = 2000, type = "movie"), found))
        val frieren = listOf(title("f", "Frieren: Beyond Journey’s End", "2023", MediaKind.ANIME))
        assertEquals("f", TitleMatch.best(RawPick("Frieren", year = 2023, type = "anime"), frieren)?.id)
        assertNull(TitleMatch.best(RawPick("Frieren", year = 2019, type = "anime"), frieren))
        assertEquals("pokemon and friends", TitleMatch.normalize("Pokémon & Friends!"))
    }

    @Test fun suggestionsFromTheOldFileAreAdoptedOnce() = runBlocking {
        java.io.File(tmp.root, "suggestions_local.json").writeText("""{"at":5,"modelName":"Old","rows":[{"heading":"For you","picks":[]}]}""")
        val w = World("")
        assertEquals("Old", withTimeout(10_000) { w.repo.saved.first { it != null && it.at > 0 }!!.modelName })
        assertTrue("so they sync", "ai_suggestions" in w.store.data.value)
    }

    @Test fun storedSuggestionsStayUnderTheServersLimit() = runBlocking {
        val w = World("")
        repeat(130) { w.repo.decline(title("id-$it", "A rather long title for number $it ".repeat(12))) }
        val stored = w.store.data.value["ai_suggestions"] as String
        assertTrue(kotlinx.serialization.json.JsonPrimitive(stored).toString().length <= 64 * 1024)
        assertTrue("number 129" in stored)
    }

    @Test fun theKeyIsBackedUpOnlyOnRequest() {
        assertFalse(Backup.included(SuggestionsRepository.KEY_PREF, includeKeys = false))
        assertTrue(Backup.included(SuggestionsRepository.KEY_PREF, includeKeys = true))
    }
}
