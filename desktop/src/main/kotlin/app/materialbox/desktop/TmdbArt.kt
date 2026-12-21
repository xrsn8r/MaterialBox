package app.materialbox.desktop

import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap

/**
 * Full-size backdrops and logos from TMDB, using the TMDB key synced from the phone (Settings →
 * Accounts there). Addon artwork is often small (AniList banners, 1280px backgrounds) and looks
 * pixelated stretched across a monitor. Anime IDs (Kitsu, AniList, MAL) are translated with ARM.
 */
class TmdbArt(private val prefs: JsonPrefStore, private val http: OkHttpClient) {
    data class Art(val backdrop: String?, val logo: String?)

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val cache = ConcurrentHashMap<String, Art>()

    suspend fun art(item: MediaItem): Art? {
        val p = prefs.data.first()
        val key = (p["tmdb_key"] as? String)?.trim().orEmpty()
        if (key.isEmpty() || p["tmdb_logos"] == false) return null
        cache[item.id]?.let { return it.takeIf { a -> a.backdrop != null || a.logo != null } }
        val art = runCatching { withContext(Dispatchers.IO) { fetch(key, item) } }.getOrNull() ?: return null
        cache[item.id] = art
        return art.takeIf { it.backdrop != null || it.logo != null }
    }

    private fun fetch(key: String, item: MediaItem): Art {
        val target = target(key, item) ?: return Art(null, null)
        val images = json.decodeFromString(
            Images.serializer(),
            get(key, "${target.first}/${target.second}/images", mapOf("include_image_language" to "en,null")),
        )
        // Text-free backdrops first (they sit behind our own title), then the best rated.
        val backdrop = images.backdrops.sortedWith(compareBy<Image> { if (it.language == null) 0 else 1 }.thenByDescending { it.voteAverage })
            .firstOrNull()?.filePath
        val logo = images.logos.sortedWith(compareBy<Image> { if (it.language == "en") 0 else 1 }.thenByDescending { it.voteAverage })
            .firstOrNull { !it.filePath.endsWith(".svg", true) }?.filePath
        return Art(backdrop?.let { IMAGES + "original" + it }, logo?.let { IMAGES + "w500" + it })
    }

    /** ("movie" | "tv", TMDB id) for an item, or null if it can't be identified. */
    private fun target(key: String, item: MediaItem): Pair<String, Int>? {
        val movie = item.kind == MediaKind.MOVIE
        val id = item.id
        val prefix = id.substringBefore(':')
        val value = id.substringAfter(':').substringBefore(':')
        return when {
            Regex("^tt\\d+").containsMatchIn(id) -> find(key, Regex("^tt\\d+").find(id)!!.value, "imdb_id", movie)
            prefix == "tmdb" -> value.toIntOrNull()?.let { (if (movie) "movie" else "tv") to it }
            prefix == "tvdb" -> find(key, value, "tvdb_id", false)
            prefix in ARM_SOURCES -> {
                val ids = json.decodeFromString(ArmIds.serializer(), plain("$ARM?source=${ARM_SOURCES[prefix]}&id=$value"))
                val isMovie = ids.media?.equals("MOVIE", true) ?: movie
                ids.imdb?.let { find(key, it, "imdb_id", isMovie) }
                    ?: ids.thetvdb?.let { find(key, it.toString(), "tvdb_id", false) }
                    ?: ids.themoviedb?.let { (if (isMovie) "movie" else "tv") to it }
            }
            else -> null
        }
    }

    private fun find(key: String, id: String, source: String, preferMovie: Boolean): Pair<String, Int>? {
        val r = json.decodeFromString(Find.serializer(), get(key, "find/$id", mapOf("external_source" to source)))
        val m = r.movies.firstOrNull()?.let { "movie" to it.id }
        val t = r.tv.firstOrNull()?.let { "tv" to it.id }
        return if (preferMovie) m ?: t else t ?: m
    }

    private fun get(key: String, path: String, query: Map<String, String>): String {
        val bearer = key.startsWith("eyJ")
        val url = "$API/$path".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!bearer) addQueryParameter("api_key", key)
        }.build()
        val req = Request.Builder().url(url).apply { if (bearer) header("Authorization", "Bearer $key") }.build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw java.io.IOException("TMDB HTTP ${it.code}"); return it.body.string() }
    }

    private fun plain(url: String): String =
        http.newCall(Request.Builder().url(url).build()).execute().use { if (!it.isSuccessful) throw java.io.IOException("HTTP ${it.code}"); it.body.string() }

    @Serializable private data class Find(@SerialName("movie_results") val movies: List<IdOnly> = emptyList(), @SerialName("tv_results") val tv: List<IdOnly> = emptyList())
    @Serializable private data class IdOnly(val id: Int)
    @Serializable private data class Images(val backdrops: List<Image> = emptyList(), val logos: List<Image> = emptyList())
    @Serializable private data class Image(
        @SerialName("file_path") val filePath: String,
        @SerialName("iso_639_1") val language: String? = null,
        @SerialName("vote_average") val voteAverage: Double = 0.0,
    )
    @Serializable private data class ArmIds(val imdb: String? = null, val thetvdb: Int? = null, val themoviedb: Int? = null, val media: String? = null)

    companion object {
        private const val API = "https://api.themoviedb.org/3"
        private const val IMAGES = "https://image.tmdb.org/t/p/"
        private const val ARM = "https://arm.haglund.dev/api/v2/ids"
        private val ARM_SOURCES = mapOf("kitsu" to "kitsu", "anilist" to "anilist", "mal" to "myanimelist")
    }
}
