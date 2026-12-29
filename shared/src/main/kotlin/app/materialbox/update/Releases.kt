package app.materialbox.update

import app.materialbox.common.attempt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/** MaterialBox's GitHub releases, read the same way by the Android and Windows updaters. */
class Releases(private val http: OkHttpClient) {
    @Serializable
    data class Release(
        @SerialName("tag_name") val tag: String,
        val body: String? = null,
        val draft: Boolean = false,
        val prerelease: Boolean = false,
        val assets: List<Asset> = emptyList(),
    ) {
        val version: String get() = tag.removePrefix("v")
        val checksumsUrl: String? get() = assets.firstOrNull { it.name == "SHA256SUMS.txt" }?.url
    }

    @Serializable
    data class Asset(val name: String, val size: Long = 0, @SerialName("browser_download_url") val url: String)

    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    /** The newest release if its version code is above [installed], else null. */
    suspend fun newerThan(installed: Int, includePrereleases: Boolean = false): Release? = withContext(Dispatchers.IO) {
        json.decodeFromString(ListSerializer(Release.serializer()), get("releases?per_page=10"))
            .filter { !it.draft && (includePrereleases || !it.prerelease) }
            .mapNotNull { r -> versionCode(r.tag)?.let { r to it } }
            .maxByOrNull { it.second }
            ?.takeIf { it.second > installed }?.first
    }

    /** The release notes published with [version], or null if there are none or GitHub can't be reached. */
    suspend fun notesFor(version: String): String? = withContext(Dispatchers.IO) {
        attempt { json.decodeFromString(Release.serializer(), get("releases/tags/v$version")).body }
            .getOrNull()?.let(::cleanNotes)?.takeIf { it.isNotBlank() }
    }

    private fun get(path: String): String {
        val request = Request.Builder().url("https://api.github.com/repos/$REPO/$path")
            .header("Accept", "application/vnd.github+json")
            .header("Cache-Control", "no-cache")
            .build()
        return http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("GitHub returned HTTP ${res.code}")
            res.body.string()
        }
    }

    companion object {
        const val REPO = "xrsn8r/MaterialBox"

        /** Same formula as app/build.gradle.kts: v1.2.3 -> 10203. */
        fun versionCode(tag: String): Int? {
            val parts = tag.removePrefix("v").split(".", "-").take(3).map { it.toIntOrNull() ?: return null }
            if (parts.isEmpty()) return null
            val (major, minor, patch) = (parts + listOf(0, 0, 0)).take(3)
            return major * 10000 + minor * 100 + patch
        }

        /** Finds the hash for a file in `sha256sum` output ("<hash>  <name>"). */
        fun expectedChecksum(sums: String, fileName: String): String? =
            sums.lineSequence()
                .map { it.trim().split(Regex("\\s+"), limit = 2) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == fileName }
                ?.get(0)

        /** Release notes without GitHub's changelog link. */
        fun cleanNotes(raw: String): String = raw.lines()
            .filterNot { it.trim().startsWith("**Full Changelog**") }
            .joinToString("\n").trim()
    }
}
