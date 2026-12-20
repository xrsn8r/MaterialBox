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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

/** Thrown when Simkl rejects the access token (expired or revoked). */
private class SimklUnauthorized : IOException("Simkl sign-in expired")

/**
 * Simkl sync: OAuth 2.0 device sign-in (no password in the app), watched history, plan-to-watch, and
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
    private val refreshKey = stringPreferencesKey("simkl_refresh_token")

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
        context.dataStore.edit { it.remove(tokenKey); it.remove(refreshKey) }
    }

    data class Pin(
        val userCode: String,
        val verificationUrl: String,
        val expiresInSec: Int,
        val intervalSec: Int,
        val deviceCode: String,
    )

    /** Starts sign-in (OAuth 2.0 device flow): the user enters [Pin.userCode] at [Pin.verificationUrl]. */
    suspend fun startPin(): Pin = withContext(Dispatchers.IO) {
        val clientId = account.first().clientId.ifBlank { throw IOException("No Simkl client ID set") }
        val o = postForm("$API/oauth2/device", buildJsonObject { put("client_id", clientId) })
        SimklBodies.parseDevice(o) ?: throw IOException(o.str("error_description") ?: o.str("message") ?: "Simkl didn't return a code")
    }

    /** One poll: saves the token once the user has approved. */
    suspend fun pollPin(pin: Pin): SimklBodies.Poll = withContext(Dispatchers.IO) {
        val clientId = account.first().clientId
        val o = postForm("$API/oauth2/token", buildJsonObject {
            put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
            put("device_code", pin.deviceCode)
            put("client_id", clientId)
        })
        val poll = SimklBodies.parseTokenPoll(o)
        if (poll is SimklBodies.Poll.Approved) saveTokens(poll.accessToken, poll.refreshToken)
        poll
    }

    private suspend fun saveTokens(access: String, refresh: String?) {
        context.dataStore.edit {
            it[tokenKey] = access
            if (refresh != null) it[refreshKey] = refresh
        }
    }

    /** Swaps the refresh token for a new access token; false if there is none or Simkl refuses. */
    private suspend fun refresh(acc: Account): Account? = withContext(Dispatchers.IO) {
        val refresh = context.dataStore.data.first()[refreshKey] ?: return@withContext null
        val o = runCatching {
            postForm("$API/oauth2/token", buildJsonObject {
                put("grant_type", "refresh_token")
                put("refresh_token", refresh)
                put("client_id", acc.clientId)
            })
        }.getOrNull() ?: return@withContext null
        val poll = SimklBodies.parseTokenPoll(o) as? SimklBodies.Poll.Approved ?: return@withContext null
        saveTokens(poll.accessToken, poll.refreshToken)
        acc.copy(token = poll.accessToken)
    }

    /** Runs [block] with the account, refreshing the token once if Simkl says it expired. */
    private suspend fun <T> authed(acc: Account, block: suspend (Account) -> T): T = try {
        block(acc)
    } catch (e: SimklUnauthorized) {
        val fresh = refresh(acc) ?: throw e
        block(fresh)
    }

    /** Marks a movie or episode watched on Simkl. Silently does nothing when signed out or on failure. */
    suspend fun markWatched(item: MediaItem, season: Int, episode: Int, isMovie: Boolean) {
        val acc = account.first().takeIf { it.signedIn } ?: return
        runCatching {
            val body = SimklBodies.history(item, season, episode, isMovie, malFor(item, season, episode)) ?: return
            authed(acc) { post("$API/sync/history", body, it) }
        }
    }

    /**
     * Marks several episodes of a show watched (or unwatched) on Simkl in one request. Anime episodes
     * are grouped under their MAL entries. Silently does nothing when signed out or on failure.
     */
    suspend fun setEpisodesWatched(item: MediaItem, episodes: List<Pair<Int, Int>>, watched: Boolean) {
        if (episodes.isEmpty()) return
        val acc = account.first().takeIf { it.signedIn } ?: return
        runCatching {
            val entries = episodes.mapNotNull { (season, episode) ->
                val mal = malFor(item, season, episode)
                val ids = SimklBodies.ids(item, mal) ?: return@mapNotNull null
                val (s, e) = if (mal != null) 1 to mal.episode else season to episode
                Triple(ids, s, e)
            }
            if (entries.isEmpty()) return
            val body = SimklBodies.episodes(entries)
            authed(acc) { post(if (watched) "$API/sync/history" else "$API/sync/history/remove", body, it) }
        }
    }

    /** Adds to Simkl's Plan to Watch. Returns false when signed out, unsupported or failed. */
    suspend fun addToPlanToWatch(item: MediaItem): Boolean {
        val acc = account.first().takeIf { it.signedIn } ?: return false
        return runCatching {
            val body = SimklBodies.planToWatch(item, malFor(item, 1, 1)) ?: return false
            authed(acc) { post("$API/sync/add-to-list", body, it) }
        }.isSuccess
    }

    private suspend fun malFor(item: MediaItem, season: Int, episode: Int): MalEpisode? =
        if (item.kind == MediaKind.ANIME) anime.malEpisode(item.id, season.coerceAtLeast(1), episode.coerceAtLeast(1)) else null

    /** OAuth endpoints answer 400 with a JSON error (e.g. authorization_pending), so the body is returned either way. */
    private fun postForm(url: String, body: JsonObject): JsonObject {
        val req = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { res ->
            val text = res.body.string()
            return runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
                ?: throw IOException("Simkl HTTP ${res.code}")
        }
    }

    private suspend fun post(url: String, body: JsonObject, acc: Account) = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url)
            .header("simkl-api-key", acc.clientId)
            .header("Authorization", "Bearer ${acc.token}")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(req).execute().use {
            if (it.code == 401) throw SimklUnauthorized()
            if (!it.isSuccessful) throw IOException("Simkl HTTP ${it.code}")
        }
    }

    private companion object {
        const val API = "https://api.simkl.com"
    }
}

/** Pure request/response mapping for Simkl, unit-tested. */
object SimklBodies {

    fun parseDevice(o: JsonObject): SimklRepository.Pin? = SimklRepository.Pin(
        userCode = o.str("user_code") ?: return null,
        verificationUrl = o.str("verification_uri_complete") ?: o.str("verification_uri") ?: "https://simkl.com/pin",
        expiresInSec = o.int("expires_in") ?: 900,
        intervalSec = (o.int("interval") ?: 5).coerceAtLeast(2),
        deviceCode = o.str("device_code") ?: return null,
    )

    sealed interface Poll {
        data class Approved(val accessToken: String, val refreshToken: String?) : Poll
        data object Pending : Poll
        /** Polling too fast: wait longer between polls. */
        data object SlowDown : Poll
        /** Expired, denied or otherwise over; start again. */
        data class Failed(val message: String) : Poll
    }

    fun parseTokenPoll(o: JsonObject): Poll {
        o.str("access_token")?.let { return Poll.Approved(it, o.str("refresh_token")) }
        return when (o.str("error")) {
            "authorization_pending" -> Poll.Pending
            "slow_down" -> Poll.SlowDown
            "expired_token" -> Poll.Failed("The code expired. Close this and try again.")
            "access_denied" -> Poll.Failed("Sign-in was declined on Simkl.")
            else -> Poll.Failed(o.str("error_description") ?: "Simkl sign-in failed.")
        }
    }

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

    /**
     * Body naming specific episodes, as (ids, season, episode), grouped per show. Used for both
     * /sync/history and /sync/history/remove: with episodes listed, removal only touches those.
     */
    fun episodes(entries: List<Triple<JsonObject, Int, Int>>): JsonObject = buildJsonObject {
        put("shows", buildJsonArray {
            entries.groupBy { it.first }.forEach { (ids, eps) ->
                add(buildJsonObject {
                    put("ids", ids)
                    put("seasons", buildJsonArray {
                        eps.groupBy { it.second }.toSortedMap().forEach { (season, list) ->
                            add(buildJsonObject {
                                put("number", season)
                                put("episodes", buildJsonArray { list.map { it.third }.distinct().sorted().forEach { n -> add(buildJsonObject { put("number", n) }) } })
                            })
                        }
                    })
                })
            }
        })
    }

    fun planToWatch(item: MediaItem, mal: MalEpisode?): JsonObject? {
        val ids = ids(item, mal) ?: return null
        val key = if (item.kind == MediaKind.MOVIE) "movies" else "shows"
        return buildJsonObject {
            put(key, buildJsonArray { add(buildJsonObject { put("to", "plantowatch"); put("ids", ids) }) })
        }
    }

}

private fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
