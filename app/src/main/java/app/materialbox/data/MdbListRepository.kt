package app.materialbox.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.ScoreRating
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Scores from other sites (Rotten Tomatoes, Metacritic, Letterboxd, MyAnimeList…) through
 * MDBList, with the user's own free API key. The key is only stored on the device.
 */
class MdbListRepository(private val context: Context, private val http: OkHttpClient) {
    private val keyPref = stringPreferencesKey("mdblist_key")
    private val cache = ConcurrentHashMap<String, List<ScoreRating>>()

    val key: Flow<String> = context.dataStore.data.map { it[keyPref].orEmpty() }

    suspend fun saveKey(key: String) {
        context.dataStore.edit { it[keyPref] = key.trim() }
        cache.clear()
    }

    /** Ratings for an item, or empty when no key is set, the ID type isn't supported, or it fails. */
    suspend fun ratings(item: MediaItem): List<ScoreRating> {
        val apiKey = key.first().takeIf { it.isNotBlank() } ?: return emptyList()
        cache[item.id]?.let { return it }
        val (provider, id) = MdbListParser.lookup(item.id) ?: return emptyList()
        val type = if (item.kind == MediaKind.MOVIE) "movie" else "show"
        val result = runCatching {
            withContext(Dispatchers.IO) {
                val url = "https://api.mdblist.com/$provider/$type/$id".toHttpUrl().newBuilder()
                    .addQueryParameter("apikey", apiKey).build()
                http.newCall(Request.Builder().url(url).build()).execute().use { res ->
                    if (!res.isSuccessful) throw java.io.IOException("MDBList HTTP ${res.code}")
                    MdbListParser.parse(res.body.string())
                }
            }
        }.getOrNull() ?: return emptyList()
        cache[item.id] = result
        return result
    }
}

object MdbListParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** (provider, id) for MDBList from a Stremio ID; Kitsu IDs aren't supported. */
    fun lookup(stremioId: String): Pair<String, String>? = when {
        stremioId.startsWith("tt") -> "imdb" to stremioId.substringBefore(':')
        stremioId.startsWith("tvdb:") -> "tvdb" to stremioId.removePrefix("tvdb:").substringBefore(':')
        stremioId.startsWith("tmdb:") -> "tmdb" to stremioId.removePrefix("tmdb:").substringBefore(':')
        else -> null
    }

    private data class Source(val label: String, val accent: Long, val format: (Double) -> String)

    private fun decimal(v: Double) = String.format(Locale.US, "%.1f", v)
    private fun percent(v: Double) = "${v.toInt()}%"

    // In display order. TMDB is left out: the details page already shows it.
    private val sources = linkedMapOf(
        "imdb" to Source("IMDb", 0xFFF5C518, ::decimal),
        "tomatoes" to Source("RT", 0xFFFA320A, ::percent),
        "popcorn" to Source("RT Audience", 0xFFFA320A, ::percent),
        "metacritic" to Source("Metacritic", 0xFF66CC33) { it.toInt().toString() },
        "letterboxd" to Source("Letterboxd", 0xFFFF8000, ::decimal),
        "myanimelist" to Source("MAL", 0xFF2E51A2, ::decimal),
        "trakt" to Source("Trakt", 0xFFED1C24, ::percent),
    )

    fun parse(raw: String): List<ScoreRating> {
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyList()
        val ratings = root["ratings"] as? JsonArray ?: return emptyList()
        val values = ratings.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val source = (obj["source"] as? JsonPrimitive)?.content?.lowercase() ?: return@mapNotNull null
            val value = (obj["value"] as? JsonPrimitive)?.doubleOrNull?.takeIf { it > 0 } ?: return@mapNotNull null
            source to value
        }.toMap()
        return sources.mapNotNull { (key, src) ->
            values[key]?.let { ScoreRating(src.label, src.format(it), src.accent) }
        }
    }
}
