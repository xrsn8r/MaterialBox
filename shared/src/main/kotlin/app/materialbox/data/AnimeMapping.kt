package app.materialbox.data

import app.materialbox.common.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.ConcurrentHashMap
import kotlinx.serialization.json.JsonPrimitive

/** An anime episode as MyAnimeList numbers it: the MAL entry (one per season or part) and episode within it. */
data class MalEpisode(val malId: Int, val episode: Int)

/**
 * Maps the app's anime IDs (kitsu:, tvdb:, mal:, anilist:) to MyAnimeList entries, which is what
 * AniSkip and Simkl's anime lists use. TVDB groups a whole show; MAL splits it into an entry per
 * season (sometimes several per season), so TVDB episodes are mapped with per-entry episode counts.
 *
 * Sources: ARM (arm.haglund.dev) for ID mapping, AniList for episode counts. Results are cached.
 */
class AnimeMapping(private val http: OkHttpClient) {
    private val json = Json { ignoreUnknownKeys = true }
    private val armIds = ConcurrentHashMap<String, JsonObject>()
    private val tvdbEntries = ConcurrentHashMap<Int, List<TvdbEntry>>()
    private val episodeCounts = ConcurrentHashMap<Int, Int>()

    data class TvdbEntry(val malId: Int, val season: Int, val media: String?)

    /** MAL entry and episode for [episode] of [season] of the anime [itemId], or null if unknown. */
    suspend fun malEpisode(itemId: String, season: Int, episode: Int): MalEpisode? = attempt {
        withContext(Dispatchers.IO) {
            val (source, id) = sourceOf(itemId) ?: return@withContext null
            if (source == "thetvdb") {
                val entries = tvdbEntries.getOrPut(id.toInt()) { fetchTvdbEntries(id.toInt()) ?: return@withContext null }
                val inSeason = entriesForSeason(entries, season)
                if (inSeason.isEmpty()) return@withContext null
                val counts = episodeCountsFor(inSeason.dropLast(1))
                split(inSeason.map { it.malId to counts[it.malId] }, episode)
            } else {
                // Kitsu/AniList/MAL entries are already one MAL entry each.
                malIdFor(source, id)?.let { MalEpisode(it, episode) }
            }
        }
    }.getOrNull()

    data class ExternalIds(val imdb: String?, val tvdb: Int?, val tmdb: Int?, val isMovie: Boolean?)

    /** An anime's IDs on IMDb, TVDB and TMDB; null if it isn't an anime ID or can't be looked up. Blocking. */
    fun externalIds(itemId: String): ExternalIds? {
        val (source, id) = sourceOf(itemId) ?: return null
        val ids = arm(source, id) ?: return null
        return ExternalIds(ids.text("imdb"), ids.int("thetvdb"), ids.int("themoviedb"), ids.text("media")?.equals("MOVIE", ignoreCase = true))
    }

    private fun malIdFor(source: String, id: String): Int? =
        if (source == "myanimelist") id.toIntOrNull() else arm(source, id)?.int("myanimelist")

    private fun arm(source: String, id: String): JsonObject? = armIds.getOrPut("$source:$id") {
        val body = get("$ARM/ids?source=$source&id=$id") ?: return null
        (json.parseToJsonElement(body) as? JsonObject) ?: return null
    }

    private fun fetchTvdbEntries(tvdbId: Int): List<TvdbEntry>? {
        val body = get("$ARM/thetvdb?id=$tvdbId") ?: return null // not remembered, so the next episode tries again
        return parseTvdbEntries(json.parseToJsonElement(body))
    }

    /** Episode counts for the given entries, from AniList in one request (unknown/airing ones omitted). */
    private fun episodeCountsFor(entries: List<TvdbEntry>): Map<Int, Int> {
        val missing = entries.map { it.malId }.filter { !episodeCounts.containsKey(it) }
        if (missing.isNotEmpty()) {
            val query = buildJsonObject {
                put("query", "query(\$ids:[Int]){Page(perPage:50){media(idMal_in:\$ids,type:ANIME){idMal episodes}}}")
                putJsonObject("variables") { putJsonArray("ids") { missing.forEach { add(JsonPrimitive(it)) } } }
            }
            val request = Request.Builder().url(ANILIST)
                .post(query.toString().toRequestBody("application/json".toMediaType()))
                .build()
            runCatching {
                http.newCall(request).execute().use { res ->
                    if (res.isSuccessful) {
                        json.parseToJsonElement(res.body.string()).jsonObject["data"]?.jsonObject?.get("Page")
                            ?.jsonObject?.get("media")?.jsonArray?.forEach { m ->
                                val o = m.jsonObject
                                val mal = o["idMal"]?.jsonPrimitive?.intOrNull
                                val eps = o["episodes"]?.jsonPrimitive?.intOrNull
                                if (mal != null && eps != null) episodeCounts[mal] = eps
                            }
                    }
                }
            }
        }
        return entries.mapNotNull { e -> episodeCounts[e.malId]?.let { e.malId to it } }.toMap()
    }

    private fun get(url: String): String? = runCatching {
        http.newCall(Request.Builder().url(url).build()).execute().use { if (it.isSuccessful) it.body.string() else null }
    }.getOrNull()

    companion object {
        private const val ARM = "https://arm.haglund.dev/api/v2"
        private const val ANILIST = "https://graphql.anilist.co"

        /** ARM source name and ID for an app anime ID. */
        fun sourceOf(itemId: String): Pair<String, String>? {
            val (prefix, id) = itemId.split(':').takeIf { it.size >= 2 }?.let { it[0] to it[1] } ?: return null
            if (id.isEmpty() || !id.all(Char::isDigit)) return null
            return when (prefix) {
                "kitsu" -> "kitsu" to id
                "tvdb" -> "thetvdb" to id
                "mal" -> "myanimelist" to id
                "anilist" -> "anilist" to id
                else -> null
            }
        }

        fun parseTvdbEntries(element: JsonElement): List<TvdbEntry> = (element as? JsonArray).orEmpty().mapNotNull { e ->
            val o = e as? JsonObject ?: return@mapNotNull null
            TvdbEntry(
                malId = o.int("myanimelist") ?: return@mapNotNull null,
                season = o.int("thetvdb-season") ?: return@mapNotNull null,
                media = (o["media"] as? JsonPrimitive)?.content,
            )
        }

        /**
         * The MAL entries making up a TVDB season, in airing order. Movies are skipped (they're
         * not episodes); OVAs/specials only count in season 0.
         */
        fun entriesForSeason(entries: List<TvdbEntry>, season: Int): List<TvdbEntry> =
            entries.filter { it.season == season && it.media != "MOVIE" && (season == 0 || it.media != "OVA") }
                .sortedBy { it.malId }

        /**
         * Which entry an episode falls in, given each entry's episode count (null = unknown, e.g. still
         * airing). Walks the entries subtracting counts; an unknown count ends the walk there.
         */
        fun split(entries: List<Pair<Int, Int?>>, episode: Int): MalEpisode? {
            if (entries.isEmpty() || episode < 1) return null
            var remaining = episode
            entries.forEachIndexed { i, (malId, count) ->
                val last = i == entries.lastIndex
                if (last || count == null || remaining <= count) return MalEpisode(malId, remaining)
                remaining -= count
            }
            return null
        }

        private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
        private fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull
    }
}
