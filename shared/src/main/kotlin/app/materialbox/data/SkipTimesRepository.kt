package app.materialbox.data

import app.materialbox.common.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap

/** An opening or ending in an episode, in milliseconds. */
data class SkipSegment(val kind: Kind, val startMs: Long, val endMs: Long) {
    enum class Kind(val label: String) {
        OPENING("Skip opening"), ENDING("Skip ending"), RECAP("Skip recap"), PREVIEW("Skip preview")
    }
}

/**
 * Anime skip times from two community databases: anime-skip.com (openings, endings, recaps,
 * previews; matched by show name) first, then AniSkip (openings/endings; matched by MAL episode).
 */
class SkipTimesRepository(
    private val http: OkHttpClient,
    private val anime: AnimeMapping,
    /** The anime-skip.com client ID entered in Settings, or blank for the shared one. */
    private val clientId: suspend () -> String,
) {
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()
    private val animeSkipShows = ConcurrentHashMap<String, String>()
    private val animeSkipEpisodes = ConcurrentHashMap<String, List<AnimeSkipEpisode>>()

    suspend fun segments(itemId: String, title: String, season: Int, episode: Int): List<SkipSegment> {
        val key = "$itemId|$season|$episode"
        cache[key]?.let { return it }
        val result = animeSkip(title, season, episode).ifEmpty { aniSkip(itemId, season, episode) }
        if (result.isNotEmpty()) cache[key] = result
        return result
    }

    private suspend fun animeSkip(title: String, season: Int, episode: Int): List<SkipSegment> = withContext(Dispatchers.IO) {
        attempt {
            val clientId = clientId().ifBlank { ANIME_SKIP_SHARED_CLIENT_ID }
            val showId = animeSkipShows[title] ?: run {
                val data = graphql(clientId, "query(\$q:String!){searchShows(search:\$q,limit:5){id name}}", "q", title)
                pickShow((data?.get("searchShows") as? JsonArray).orEmpty(), title)?.also { animeSkipShows[title] = it }
            } ?: return@attempt emptyList()
            val episodes = animeSkipEpisodes[showId] ?: run {
                val data = graphql(
                    clientId,
                    "query(\$id:ID!){findEpisodesByShowId(showId:\$id){number season baseDuration timestamps{at type{name}}}}",
                    "id", showId,
                )
                parseAnimeSkipEpisodes((data ?: return@attempt emptyList())["findEpisodesByShowId"]).also { animeSkipEpisodes[showId] = it }
            }
            pickEpisode(episodes, season, episode)?.let(::animeSkipSegments).orEmpty()
        }.getOrDefault(emptyList())
    }

    private fun graphql(clientId: String, query: String, varName: String, value: String): JsonObject? {
        val body = buildJsonObject {
            put("query", query)
            putJsonObject("variables") { put(varName, value) }
        }.toString()
        val req = Request.Builder().url("https://api.anime-skip.com/graphql")
            .header("X-Client-ID", clientId)
            .post(body.toRequestBody("application/json".toMediaType()))
            .build()
        return http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            (json.parseToJsonElement(r.body.string()) as? JsonObject)?.get("data") as? JsonObject
        }
    }

    private suspend fun aniSkip(itemId: String, season: Int, episode: Int): List<SkipSegment> {
        val mal = anime.malEpisode(itemId, season, episode) ?: return emptyList()
        val result = withContext(Dispatchers.IO) {
            attempt {
                val url = "https://api.aniskip.com/v2/skip-times/${mal.malId}/${mal.episode}?types[]=op&types[]=ed&episodeLength=0"
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    // AniSkip answers 404 when nobody has submitted times for the episode.
                    if (r.isSuccessful) parse(json.parseToJsonElement(r.body.string())) else emptyList()
                }
            }.getOrNull()
        } ?: return emptyList()
        return result
    }

    data class AnimeSkipEpisode(val number: Int?, val season: Int?, val baseDurationSec: Double?, val timestamps: List<Pair<Double, String>>)

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        /** anime-skip.com's public client ID for apps without their own (rate-limited, shared). */
        const val ANIME_SKIP_SHARED_CLIENT_ID = "ZGfO0sMF3eCwLYf8yMSCJjlynwNGRXWE"

        private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

        /** Exact name match first, then a name starting with ours (e.g. "Frieren: Beyond Journey's End"). */
        fun pickShow(results: List<JsonElement>, title: String): String? {
            val shows = results.mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                val id = (o["id"] as? JsonPrimitive)?.content ?: return@mapNotNull null
                id to norm((o["name"] as? JsonPrimitive)?.content.orEmpty())
            }
            val t = norm(title)
            if (t.isEmpty()) return null
            return shows.firstOrNull { it.second == t }?.first
                ?: shows.firstOrNull { it.second.startsWith(t) || t.startsWith(it.second) && it.second.length >= 4 }?.first
        }

        fun parseAnimeSkipEpisodes(element: JsonElement?): List<AnimeSkipEpisode> = (element as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            fun num(k: String) = (o[k] as? JsonPrimitive)?.content?.toDoubleOrNull()
            AnimeSkipEpisode(
                number = num("number")?.toInt(),
                season = num("season")?.toInt(),
                baseDurationSec = num("baseDuration"),
                timestamps = (o["timestamps"] as? JsonArray).orEmpty().mapNotNull { t ->
                    val to = t as? JsonObject ?: return@mapNotNull null
                    val at = (to["at"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                    val name = ((to["type"] as? JsonObject)?.get("name") as? JsonPrimitive)?.content ?: return@mapNotNull null
                    at to name
                }.sortedBy { it.first },
            )
        }

        /** Same episode number (and season, when the show numbers seasons); the most detailed submission wins. */
        fun pickEpisode(episodes: List<AnimeSkipEpisode>, season: Int, episode: Int): AnimeSkipEpisode? {
            val byNumber = episodes.filter { it.number == episode && it.timestamps.isNotEmpty() }
            val inSeason = byNumber.filter { it.season == season }
            return (inSeason.ifEmpty { byNumber.filter { it.season == null || season <= 1 } })
                .maxByOrNull { it.timestamps.size }
        }

        /** anime-skip marks where each section starts; a section runs until the next mark (or the end). */
        fun animeSkipSegments(ep: AnimeSkipEpisode): List<SkipSegment> = ep.timestamps.mapIndexedNotNull { i, (at, name) ->
            val kind = when (name) {
                "Intro", "New Intro", "Mixed Intro" -> SkipSegment.Kind.OPENING
                "Credits", "New Credits", "Mixed Credits" -> SkipSegment.Kind.ENDING
                "Recap" -> SkipSegment.Kind.RECAP
                "Preview" -> SkipSegment.Kind.PREVIEW
                else -> return@mapIndexedNotNull null
            }
            val end = ep.timestamps.getOrNull(i + 1)?.first ?: ep.baseDurationSec ?: return@mapIndexedNotNull null
            if (end <= at) null else SkipSegment(kind, (at * 1000).toLong(), (end * 1000).toLong())
        }

        fun parse(root: JsonElement): List<SkipSegment> {
            val results = (root as? JsonObject)?.get("results") as? JsonArray ?: return emptyList()
            return results.mapNotNull { r ->
                val o = r as? JsonObject ?: return@mapNotNull null
                val kind = when ((o["skipType"] as? JsonPrimitive)?.content) {
                    "op" -> SkipSegment.Kind.OPENING
                    "ed" -> SkipSegment.Kind.ENDING
                    else -> return@mapNotNull null
                }
                val interval = o["interval"] as? JsonObject ?: return@mapNotNull null
                val start = (interval["startTime"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                val end = (interval["endTime"] as? JsonPrimitive)?.doubleOrNull ?: return@mapNotNull null
                if (end <= start) return@mapNotNull null
                SkipSegment(kind, (start * 1000).toLong(), (end * 1000).toLong())
            }.sortedBy { it.startMs }
        }
    }
}
