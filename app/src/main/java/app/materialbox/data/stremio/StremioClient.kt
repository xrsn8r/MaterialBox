package app.materialbox.data.stremio

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder

/** Talks to any Stremio addon over HTTP. Addons are addressed by their base URL (manifest URL minus /manifest.json). */
class StremioClient(private val http: OkHttpClient) {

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

    suspend fun catalog(base: String, type: String, id: String, extra: Map<String, String> = emptyMap()): List<StremioMetaPreview> {
        val extraPath = if (extra.isEmpty()) "" else "/" + extra.entries.joinToString("&") { (k, v) -> "$k=${encode(v)}" }
        return fetch("$base/catalog/$type/$id$extraPath.json", StremioCatalogResponse.serializer()).metas
    }

    suspend fun meta(base: String, type: String, id: String): StremioMeta? =
        fetch("$base/meta/$type/${encode(id)}.json", StremioMetaResponse.serializer()).meta

    suspend fun streams(base: String, type: String, id: String): List<StremioStream> =
        fetch("$base/stream/$type/${encode(id)}.json", StremioStreamResponse.serializer()).streams

    private suspend fun <T> fetch(url: String, strategy: DeserializationStrategy<T>): T =
        json.decodeFromString(strategy, get(url))

    private suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json").build()
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("HTTP ${res.code} for ${url.substringBefore('?')}")
            res.body.string()
        }
    }

    companion object {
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
