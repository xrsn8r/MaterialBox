package app.materialbox.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.materialbox.BuildConfig
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException

/**
 * Simkl sync: PIN sign-in (no password in the app), watched history, plan-to-watch, and
 * reading the user's lists for the Library tab. The access token is stored only on this device.
 * Writes are best-effort: a Simkl failure never blocks playback or the local library.
 */
class SimklRepository(
    private val context: Context,
    private val http: OkHttpClient,
    private val anime: AnimeMapping,
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val tokenKey = stringPreferencesKey("simkl_token")
    private val userClientIdKey = stringPreferencesKey("simkl_client_id")

    data class Account(val clientId: String, val token: String) {
        val signedIn: Boolean get() = token.isNotBlank() && clientId.isNotBlank()
    }

    /** Client ID from the build (a repository secret), or one entered in Settings. */
    val account: Flow<Account> = context.dataStore.data.map { prefs ->
        Account(
            clientId = BuildConfig.SIMKL_CLIENT_ID.ifBlank { prefs[userClientIdKey].orEmpty() },
            token = prefs[tokenKey].orEmpty(),
        )
    }

    val builtInClientId: Boolean get() = BuildConfig.SIMKL_CLIENT_ID.isNotBlank()

    suspend fun setClientId(id: String) {
        context.dataStore.edit { it[userClientIdKey] = id.trim() }
    }

    suspend fun signOut() {
        context.dataStore.edit { it.remove(tokenKey) }
    }

    data class Pin(val userCode: String, val verificationUrl: String, val expiresInSec: Int, val intervalSec: Int)

    /** Starts sign-in: the user enters [Pin.userCode] at [Pin.verificationUrl]. */
    suspend fun startPin(): Pin = withContext(Dispatchers.IO) {
        val clientId = account.first().clientId.ifBlank { throw IOException("No Simkl client ID set") }
        val o = getJson("$API/oauth/pin?client_id=$clientId&redirect=urn:ietf:wg:oauth:2.0:oob", clientId, token = null)
        Pin(
            userCode = o.str("user_code") ?: throw IOException(o.str("message") ?: "Simkl didn't return a code"),
            verificationUrl = o.str("verification_url") ?: "https://simkl.com/pin",
            expiresInSec = o.int("expires_in") ?: 900,
            intervalSec = (o.int("interval") ?: 5).coerceAtLeast(2),
        )
    }

    /** Checks whether the user has entered the code; saves and returns true once they have. */
    suspend fun pollPin(pin: Pin): Boolean = withContext(Dispatchers.IO) {
        val clientId = account.first().clientId
        val o = getJson("$API/oauth/pin/${pin.userCode}?client_id=$clientId", clientId, token = null)
        val token = o.str("access_token")?.takeIf { o.str("result") == "OK" } ?: return@withContext false
        context.dataStore.edit { it[tokenKey] = token }
        true
    }

    /** Marks a movie or episode watched on Simkl. Silently does nothing when signed out or on failure. */
    suspend fun markWatched(item: MediaItem, season: Int, episode: Int, isMovie: Boolean) {
        val acc = account.first().takeIf { it.signedIn } ?: return
        runCatching {
            val body = SimklBodies.history(item, season, episode, isMovie, malFor(item, season, episode)) ?: return
            post("$API/sync/history", body, acc)
        }
    }

    /** Adds to Simkl's Plan to Watch. */
    suspend fun addToPlanToWatch(item: MediaItem) {
        val acc = account.first().takeIf { it.signedIn } ?: return
        runCatching {
            val body = SimklBodies.planToWatch(item, malFor(item, 1, 1)) ?: return
            post("$API/sync/add-to-list", body, acc)
        }
    }

    private suspend fun malFor(item: MediaItem, season: Int, episode: Int): MalEpisode? =
        if (item.kind == MediaKind.ANIME) anime.malEpisode(item.id, season.coerceAtLeast(1), episode.coerceAtLeast(1)) else null

    /** The user's lists from Simkl, grouped by status, as items the app can open. */
    suspend fun lists(): Map<SimklStatus, List<MediaItem>> {
        val acc = account.first().takeIf { it.signedIn } ?: return emptyMap()
        val raw = withContext(Dispatchers.IO) { getRaw("$API/sync/all-items/?extended=full", acc.clientId, acc.token) }
        val entries = SimklBodies.parseAllItems(json.parseToJsonElement(raw))
        // Anime lists are per MAL entry; map each to the app's ID (TVDB groups seasons).
        return entries.mapNotNull { e ->
            val id = e.appId ?: e.malId?.let { anime.appIdForMal(it) } ?: return@mapNotNull null
            e.status to e.toMediaItem(id)
        }.groupBy({ it.first }, { it.second }).mapValues { (_, items) -> items.distinctBy { it.id } }
    }

    private fun getJson(url: String, clientId: String, token: String?): JsonObject =
        json.parseToJsonElement(getRaw(url, clientId, token)) as? JsonObject ?: throw IOException("Unexpected Simkl response")

    private fun getRaw(url: String, clientId: String, token: String?): String {
        val req = Request.Builder().url(url.toHttpUrl())
            .header("simkl-api-key", clientId)
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .build()
        http.newCall(req).execute().use { res ->
            val body = res.body.string()
            // The PIN poll answers 400 while authorization is pending; its JSON body says so.
            if (!res.isSuccessful && !body.trimStart().startsWith("{")) throw IOException("Simkl HTTP ${res.code}")
            return body
        }
    }

    private suspend fun post(url: String, body: JsonObject, acc: Account) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .header("simkl-api-key", acc.clientId)
            .header("Authorization", "Bearer ${acc.token}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use { if (!it.isSuccessful) throw IOException("Simkl HTTP ${it.code}") }
    }

    private companion object {
        const val API = "https://api.simkl.com"
    }
}

enum class SimklStatus(val label: String) {
    WATCHING("Watching on Simkl"),
    PLAN_TO_WATCH("Plan to watch"),
    ON_HOLD("On hold"),
    COMPLETED("Completed"),
    DROPPED("Dropped");

    companion object {
        fun parse(s: String?): SimklStatus? = when (s) {
            "watching" -> WATCHING
            "plantowatch" -> PLAN_TO_WATCH
            "hold" -> ON_HOLD
            "completed" -> COMPLETED
            "dropped" -> DROPPED
            else -> null
        }
    }
}

/** Pure request/response mapping for Simkl, unit-tested. */
object SimklBodies {

    /** Simkl IDs for an item: IMDb/TMDB/TVDB from the app ID, or the MAL entry for anime. */
    fun ids(item: MediaItem, mal: MalEpisode?): JsonObject? {
        val id = item.id
        return buildJsonObject {
            when {
                mal != null -> put("mal", mal.malId)
                Regex("^tt\\d+$").matches(id) -> put("imdb", id)
                id.startsWith("tmdb:") -> id.removePrefix("tmdb:").toIntOrNull()?.let { put("tmdb", it) } ?: return null
                id.startsWith("tvdb:") -> id.removePrefix("tvdb:").toIntOrNull()?.let { put("tvdb", it) } ?: return null
                else -> return null
            }
        }
    }

    fun history(item: MediaItem, season: Int, episode: Int, isMovie: Boolean, mal: MalEpisode?): JsonObject? {
        val ids = ids(item, mal) ?: return null
        return buildJsonObject {
            if (isMovie) {
                put("movies", buildJsonArray { add(buildJsonObject { put("ids", ids) }) })
            } else {
                // MAL entries number episodes within the entry, as one season.
                val (s, e) = if (mal != null) 1 to mal.episode else season to episode
                put("shows", buildJsonArray {
                    add(buildJsonObject {
                        put("ids", ids)
                        put("seasons", buildJsonArray {
                            add(buildJsonObject {
                                put("number", s)
                                put("episodes", buildJsonArray { add(buildJsonObject { put("number", e) }) })
                            })
                        })
                    })
                })
            }
        }
    }

    fun planToWatch(item: MediaItem, mal: MalEpisode?): JsonObject? {
        val ids = ids(item, mal) ?: return null
        val key = if (item.kind == MediaKind.MOVIE) "movies" else "shows"
        return buildJsonObject {
            put(key, buildJsonArray { add(buildJsonObject { put("to", "plantowatch"); put("ids", ids) }) })
        }
    }

    data class Entry(
        val status: SimklStatus,
        val title: String,
        val year: Int?,
        val poster: String?,
        val kind: MediaKind,
        /** App ID when derivable from IMDb/TVDB; null for anime that only has a MAL ID. */
        val appId: String?,
        val malId: Int?,
    ) {
        fun toMediaItem(id: String) = MediaItem(
            id = id,
            type = when {
                kind == MediaKind.MOVIE -> "movie"
                id.startsWith("kitsu:") -> "anime"
                else -> "series"
            },
            kind = kind,
            title = title,
            poster = poster,
            year = year?.toString(),
        )
    }

    /** Parses /sync/all-items: {"movies":[{movie,status}], "shows":[{show,status}], "anime":[{show,status}]}. */
    fun parseAllItems(root: JsonElement): List<Entry> {
        val o = root as? JsonObject ?: return emptyList()
        return listOf("movies" to MediaKind.MOVIE, "shows" to MediaKind.SERIES, "anime" to MediaKind.ANIME).flatMap { (key, kind) ->
            (o[key] as? JsonArray).orEmpty().mapNotNull { el ->
                val row = el as? JsonObject ?: return@mapNotNull null
                val status = SimklStatus.parse(row.str("status")) ?: return@mapNotNull null
                val media = (row["movie"] ?: row["show"] ?: row["anime"]) as? JsonObject ?: return@mapNotNull null
                val ids = media["ids"] as? JsonObject
                val imdb = ids?.str("imdb")?.takeIf { it.startsWith("tt") }
                val tvdb = ids?.int("tvdb") ?: ids?.str("tvdb")?.toIntOrNull()
                val mal = ids?.int("mal") ?: ids?.str("mal")?.toIntOrNull()
                val appId = when (kind) {
                    MediaKind.MOVIE -> imdb ?: ids?.int("tmdb")?.let { "tmdb:$it" }
                    MediaKind.SERIES -> imdb ?: tvdb?.let { "tvdb:$it" }
                    // Anime: TVDB groups seasons (the app's preference); otherwise resolve from MAL.
                    MediaKind.ANIME -> tvdb?.let { "tvdb:$it" }
                }
                Entry(
                    status = status,
                    title = media.str("title") ?: return@mapNotNull null,
                    year = media.int("year"),
                    poster = media.str("poster")?.let { "https://simkl.in/posters/${it}_m.jpg" },
                    kind = kind,
                    appId = appId,
                    malId = mal,
                ).takeIf { it.appId != null || it.malId != null }
            }
        }
    }
}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
