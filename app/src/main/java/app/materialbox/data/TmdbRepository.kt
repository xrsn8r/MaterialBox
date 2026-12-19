package app.materialbox.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Optional TMDB enrichment: stylized title logos (and backdrops when the addon has none).
 * Only used when the user saves their own TMDB key in Settings; the key stays on the device.
 * Addon-provided logos always win, so this only fills gaps.
 */
class TmdbRepository(private val context: Context, private val http: OkHttpClient) {

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val keyPref = stringPreferencesKey("tmdb_key")
    private val enabledPref = booleanPreferencesKey("tmdb_logos")

    /** Cached per item ID: the chosen artwork, or empty when TMDB has none. */
    private val cache = ConcurrentHashMap<String, TmdbArt>()

    data class Settings(val key: String, val enabled: Boolean) {
        val active: Boolean get() = enabled && key.isNotBlank()
    }

    val settings: Flow<Settings> = context.dataStore.data.map {
        Settings(it[keyPref].orEmpty(), it[enabledPref] ?: true)
    }

    suspend fun save(key: String, enabled: Boolean) {
        context.dataStore.edit {
            it[keyPref] = key.trim()
            it[enabledPref] = enabled
        }
        cache.clear()
    }

    /** Logo (and fallback backdrop) for an item, or null if TMDB isn't set up or has none. */
    suspend fun art(item: MediaItem): TmdbArt? {
        val s = settings.first()
        if (!s.active) return null
        cache[item.id]?.let { return it.takeUnless { a -> a.isEmpty } }
        val ref = TmdbMapping.reference(item.id, item.kind) ?: return null
        val art = runCatching { fetchArt(s.key, ref) }.getOrNull() ?: return null
        cache[item.id] = art
        return art.takeUnless { it.isEmpty }
    }

    private suspend fun fetchArt(key: String, ref: TmdbMapping.Ref): TmdbArt = withContext(Dispatchers.IO) {
        val target = when (ref) {
            is TmdbMapping.Ref.Direct -> ref
            is TmdbMapping.Ref.External -> {
                val found = get(key, "find/${ref.id}", mapOf("external_source" to ref.source))
                TmdbMapping.pickFindResult(json.decodeFromString(FindResponse.serializer(), found), ref.preferMovie)
                    ?: return@withContext TmdbArt(null, null)
            }
        }
        val langs = TmdbMapping.languages(Locale.getDefault().language)
        val images = json.decodeFromString(
            ImagesResponse.serializer(),
            get(key, "${target.type}/${target.id}/images", mapOf("include_image_language" to (langs + "null").joinToString(","))),
        )
        TmdbArt(
            logo = TmdbMapping.pickLogo(images.logos, langs)?.let { IMAGE_BASE + "w500" + it },
            backdrop = images.backdrops.maxByOrNull { it.voteAverage }?.filePath?.let { IMAGE_BASE + "w1280" + it },
        )
    }

    private fun get(key: String, path: String, query: Map<String, String>): String {
        val url = "$API/$path".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!TmdbMapping.isBearerToken(key)) addQueryParameter("api_key", key)
        }.build()
        val request = Request.Builder().url(url).apply {
            if (TmdbMapping.isBearerToken(key)) header("Authorization", "Bearer $key")
        }.build()
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw java.io.IOException("TMDB HTTP ${res.code}")
            return res.body.string()
        }
    }

    @Serializable
    data class FindResponse(
        @SerialName("movie_results") val movies: List<IdOnly> = emptyList(),
        @SerialName("tv_results") val tv: List<IdOnly> = emptyList(),
    )

    @Serializable
    data class IdOnly(val id: Int)

    @Serializable
    data class ImagesResponse(
        val logos: List<Image> = emptyList(),
        val backdrops: List<Image> = emptyList(),
    )

    @Serializable
    data class Image(
        @SerialName("file_path") val filePath: String,
        @SerialName("iso_639_1") val language: String? = null,
        @SerialName("vote_average") val voteAverage: Double = 0.0,
    )

    private companion object {
        const val API = "https://api.themoviedb.org/3"
        const val IMAGE_BASE = "https://image.tmdb.org/t/p/"
    }
}

data class TmdbArt(val logo: String?, val backdrop: String?) {
    val isEmpty: Boolean get() = logo == null && backdrop == null
}

/** Pure TMDB helpers, unit-tested. */
object TmdbMapping {
    sealed interface Ref {
        /** Known TMDB entry ("movie" or "tv"). */
        data class Direct(val type: String, val id: Int) : Ref
        /** Needs a /find lookup by external ID. */
        data class External(val id: String, val source: String, val preferMovie: Boolean) : Ref
    }

    /** IMDb, TMDB and TVDB IDs can be looked up; anime-database IDs (Kitsu, MAL…) cannot. */
    fun reference(id: String, kind: MediaKind): Ref? = when {
        Regex("^tt\\d+$").matches(id) -> Ref.External(id, "imdb_id", preferMovie = kind == MediaKind.MOVIE)
        id.startsWith("tmdb:") -> id.removePrefix("tmdb:").toIntOrNull()
            ?.let { Ref.Direct(if (kind == MediaKind.MOVIE) "movie" else "tv", it) }
        id.startsWith("tvdb:") -> id.removePrefix("tvdb:").takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            ?.let { Ref.External(it, "tvdb_id", preferMovie = false) }
        else -> null
    }

    fun pickFindResult(found: TmdbRepository.FindResponse, preferMovie: Boolean): Ref.Direct? {
        val movie = found.movies.firstOrNull()?.let { Ref.Direct("movie", it.id) }
        val tv = found.tv.firstOrNull()?.let { Ref.Direct("tv", it.id) }
        return if (preferMovie) movie ?: tv else tv ?: movie
    }

    fun languages(deviceLanguage: String): List<String> = listOf(deviceLanguage, "en").distinct()

    /** Best logo: preferred language first, PNG over SVG (Coil can't draw SVG), then highest rated. */
    fun pickLogo(logos: List<TmdbRepository.Image>, languages: List<String>): String? =
        logos.sortedWith(
            compareBy<TmdbRepository.Image> { img ->
                val i = languages.indexOf(img.language)
                if (i >= 0) i else if (img.language == null) languages.size else languages.size + 1
            }
                .thenBy { if (it.filePath.endsWith(".png", ignoreCase = true)) 0 else 1 }
                .thenByDescending { it.voteAverage }
        ).firstOrNull { !it.filePath.endsWith(".svg", ignoreCase = true) }?.filePath

    /** TMDB v4 read-access tokens are JWTs; v3 keys are 32 hex characters. */
    fun isBearerToken(key: String): Boolean = key.startsWith("eyJ")
}
