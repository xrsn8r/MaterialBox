package app.materialbox.data.stremio

import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.Mutex
import java.util.concurrent.ConcurrentHashMap
import java.net.SocketTimeoutException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

/** An addon that answered, but not with what was asked for. [busy] when it was asked too much at once. */
class AddonTroubleException(message: String, val busy: Boolean, val retryAfterMs: Long? = null) : IOException(message)

/**
 * Talks to any Stremio addon over HTTP. Addons are addressed by their base URL (manifest URL minus /manifest.json).
 *
 * Addons limit how much they can be asked (AIOStreams: 30 catalogs or 15 titles in 5 seconds, less for what's behind
 * it), so catalogs and titles are kept in [cache] and asked for at a steady pace.
 */
class StremioClient(private val http: OkHttpClient, private val cache: AddonCache? = null, private val now: () -> Long = System::currentTimeMillis) {
    private val paces = ConcurrentHashMap<String, Pace>()
    private val locks = ConcurrentHashMap<String, Mutex>()

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = false
        coerceInputValues = true
    }

    suspend fun manifest(manifestUrl: String): Pair<StremioManifest, String> {
        val body = get(manifestUrl)
        val manifest = runCatching { json.decodeFromString(StremioManifest.serializer(), body) }
            .getOrElse { throw IOException("Not a Stremio addon manifest") }
        return manifest to body
    }

    /** An answer younger than [maxAge] is used without asking the addon again. */
    suspend fun catalog(base: String, type: String, id: String, extra: Map<String, String> = emptyMap(), maxAge: Long = 0): List<StremioMetaPreview> {
        val extraPath = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
        val pace = paces.getOrPut("$base|catalog") { Pace(burst = 6, everyMs = 220, now) }
        return kept("$base/catalog/$type/$id$extraPath.json", StremioCatalogResponse.serializer(), pace, maxAge, worthKeeping = { it.metas.isNotEmpty() }, oldWhenOffline = extra.isEmpty()) { answer ->
            answer.metas.firstOrNull()?.takeIf { answer.metas.all { m -> isRefusal(m.id) } }?.description
        }.metas.filterNot { isRefusal(it.id) }
    }

    suspend fun meta(base: String, type: String, id: String, maxAge: Long = 0): StremioMeta? {
        val pace = paces.getOrPut("$base|meta") { Pace(burst = 4, everyMs = 500, now) }
        return kept("$base/meta/$type/${encode(id)}.json", StremioMetaResponse.serializer(), pace, maxAge, worthKeeping = { it.meta != null }) { answer ->
            answer.meta?.takeIf { isRefusal(it.id) }?.let { it.description.orEmpty() }
        }.meta
    }

    suspend fun streams(base: String, type: String, id: String): List<StremioStream> =
        json.decodeFromString(StremioStreamResponse.serializer(), get("$base/stream/$type/${encode(id)}.json")).streams

    /**
     * The answer for [url]: a saved one if it's younger than [maxAge], or else a new one. When the addon is in trouble,
     * the last good answer is used however old it is; without one, a busy addon is asked again a little later.
     * [refusal] finds the reason in an answer that is really an error.
     */
    private suspend fun <T> kept(
        url: String, strategy: DeserializationStrategy<T>, pace: Pace, maxAge: Long,
        worthKeeping: (T) -> Boolean, oldWhenOffline: Boolean = false, refusal: (T) -> String?,
    ): T {
        val started = now()
        // Two screens wanting the same thing share one request.
        return locks.getOrPut(url) { Mutex() }.withLock {
            val saved = withContext(Dispatchers.IO) { cache?.read(url) }
            fun last(): T? = saved?.let { runCatching { json.decodeFromString(strategy, it.body) }.getOrNull() }
            if (saved != null && (saved.at > started || now() - saved.at in 0 until maxAge)) last()?.let { return@withLock it }
            var tries = 0
            while (true) {
                try {
                    pace.take()
                    // Straight from the addon: how old an answer may be was decided above.
                    val body = get(url, fresh = true)
                    val answer = json.decodeFromString(strategy, body)
                    refusal(answer)?.let { why ->
                        throw if (BUSY.containsMatchIn(why)) busy(null) else AddonTroubleException("Your addon couldn't answer. ${why.take(120)}".trim(), busy = false)
                    }
                    if (worthKeeping(answer)) withContext(Dispatchers.IO) { cache?.write(url, body, now()) }
                    return@withLock answer
                } catch (e: AddonTroubleException) {
                    val wait = e.retryAfterMs ?: RETRY_MS.getOrNull(tries)
                    if (e.busy) pace.hold(wait ?: RETRY_MS.last())
                    last()?.let { return@withLock it }
                    if (!e.busy || wait == null || tries++ >= RETRY_MS.size) throw e
                } catch (e: IOException) {
                    // A dropped connection or a link that's gone for a moment: a row from earlier beats a missing one.
                    if (e !is SocketTimeoutException && !oldWhenOffline) throw e
                    return@withLock last() ?: throw e
                }
            }
            @Suppress("UNREACHABLE_CODE") error("the loop only ends with an answer")
        }
    }

    private fun busy(retryAfterMs: Long?) =
        AddonTroubleException("Your addon is getting too many requests right now. Try again in a minute.", busy = true, retryAfterMs)

    private suspend fun get(url: String, fresh: Boolean = false): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json")
            .apply { if (fresh) header("Cache-Control", "no-cache") }.build()
        http.newCall(request).execute().use { res ->
            if (res.code == 429) throw busy(res.header("Retry-After")?.toLongOrNull()?.let { (it * 1000).coerceIn(500, 10_000) })
            if (res.code >= 500) throw AddonTroubleException("Your addon isn't working right now (HTTP ${res.code}).", busy = false)
            if (!res.isSuccessful) throw IOException("HTTP ${res.code} for ${url.substringBefore('?')}")
            res.body.string()
        }
    }

    companion object {
        private val RETRY_MS = listOf(2_000L, 5_000L)
        private val BUSY = Regex("\\b429\\b|too many requests|rate.?limit", RegexOption.IGNORE_CASE)

        /** AIOStreams reports errors as a title with this kind of ID instead of an error code. */
        fun isRefusal(id: String): Boolean = id.startsWith("aiostreamserror")

        fun baseUrl(manifestUrl: String): String = manifestUrl.removeSuffix("/manifest.json")

        /** Turns user input or a stremio:// link into a canonical https manifest URL. */
        fun normalizeManifestUrl(input: String): String {
            var url = input.trim()
            if (url.startsWith("stremio://", ignoreCase = true)) url = "https://" + url.substring(10)
            if (!url.startsWith("http://", true) && !url.startsWith("https://", true)) url = "https://$url"
            url = url.removeSuffix("/")
            if (!url.endsWith("/manifest.json")) url += "/manifest.json"
            return url
        }

        // Stremio IDs contain ':' which must stay literal.
        fun encode(s: String): String =
            URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("%3A", ":")
    }
}
