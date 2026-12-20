package app.materialbox.data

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
import java.util.concurrent.ConcurrentHashMap

/** An opening or ending in an episode, in milliseconds. */
data class SkipSegment(val kind: Kind, val startMs: Long, val endMs: Long) {
    enum class Kind(val label: String) { OPENING("Skip opening"), ENDING("Skip ending") }
}

/** Anime opening/ending times from AniSkip (api.aniskip.com), a community database keyed by MAL episode. */
class SkipTimesRepository(private val http: OkHttpClient, private val anime: AnimeMapping) {
    private val cache = ConcurrentHashMap<String, List<SkipSegment>>()

    suspend fun segments(itemId: String, season: Int, episode: Int): List<SkipSegment> {
        val key = "$itemId|$season|$episode"
        cache[key]?.let { return it }
        val mal = anime.malEpisode(itemId, season, episode) ?: return emptyList()
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://api.aniskip.com/v2/skip-times/${mal.malId}/${mal.episode}?types[]=op&types[]=ed&episodeLength=0"
                http.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    // AniSkip answers 404 when nobody has submitted times for the episode.
                    if (r.isSuccessful) parse(json.parseToJsonElement(r.body.string())) else emptyList()
                }
            }.getOrNull()
        } ?: return emptyList()
        cache[key] = result
        return result
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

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
