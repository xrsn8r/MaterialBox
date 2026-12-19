package app.materialbox.data.stremio

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/**
 * The parts of the Stremio addon protocol MaterialBox uses.
 * Spec: https://github.com/Stremio/stremio-addon-sdk/tree/master/docs/api
 */

@Serializable
data class StremioManifest(
    val id: String,
    val name: String,
    val version: String = "",
    val description: String? = null,
    val logo: String? = null,
    val types: List<String> = emptyList(),
    val idPrefixes: List<String>? = null,
    /** Each entry is "stream" or {"name":"stream","types":[...],"idPrefixes":[...]}. */
    val resources: List<JsonElement> = emptyList(),
) {
    /** Supported types and ID prefixes for streams, or null if the addon serves no streams. */
    val streamResource: StreamResource?
        get() {
            for (res in resources) {
                if (res is JsonPrimitive && res.contentOrNull == "stream") {
                    return StreamResource(types, idPrefixes)
                }
                if (res is JsonObject && (res["name"] as? JsonPrimitive)?.contentOrNull == "stream") {
                    return StreamResource(
                        res["types"]?.stringList() ?: types,
                        res["idPrefixes"]?.stringList() ?: idPrefixes,
                    )
                }
            }
            return null
        }

    private fun JsonElement.stringList(): List<String>? =
        runCatching { jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull } }.getOrNull()

    data class StreamResource(val types: List<String>, val idPrefixes: List<String>?) {
        /** A missing prefix list means the addon accepts any ID. */
        fun supportsPrefix(id: String): Boolean =
            idPrefixes == null || idPrefixes.any { id.startsWith(it) }
    }
}

@Serializable
data class StremioStreamResponse(val streams: List<StremioStream> = emptyList())

@Serializable
data class StremioStream(
    val name: String? = null,
    val title: String? = null,
    val description: String? = null,
    val url: String? = null,
    val infoHash: String? = null,
    val fileIdx: Int? = null,
    val externalUrl: String? = null,
    val behaviorHints: BehaviorHints? = null,
    val subtitles: List<StremioSubtitle> = emptyList(),
) {
    @Serializable
    data class BehaviorHints(
        val filename: String? = null,
        val bingeGroup: String? = null,
        val proxyHeaders: ProxyHeaders? = null,
    )

    @Serializable
    data class ProxyHeaders(val request: Map<String, String>? = null)
}

@Serializable
data class StremioSubtitle(val id: String? = null, val url: String, val lang: String? = null)

@Serializable
data class StremioMetaResponse(val meta: StremioMeta? = null)

@Serializable
data class StremioMeta(
    val id: String,
    val type: String,
    val name: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val runtime: String? = null,
    val genres: List<String>? = null,
    val imdbRating: String? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
    val videos: List<StremioVideo>? = null,
)

@Serializable
data class StremioVideo(
    val id: String,
    val title: String? = null,
    val name: String? = null,
    val season: Int? = null,
    val episode: Int? = null,
    val thumbnail: String? = null,
    val overview: String? = null,
    val released: String? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
    val imdbSeason: Int? = null,
    val imdbEpisode: Int? = null,
)

@Serializable
data class StremioCatalogResponse(val metas: List<StremioMetaPreview> = emptyList())

@Serializable
data class StremioMetaPreview(
    val id: String,
    val type: String,
    val name: String? = null,
    val poster: String? = null,
    val background: String? = null,
    val logo: String? = null,
    val description: String? = null,
    val releaseInfo: String? = null,
    val imdbRating: String? = null,
)
