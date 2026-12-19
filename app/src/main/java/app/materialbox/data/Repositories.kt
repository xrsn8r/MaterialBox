package app.materialbox.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.io.IOException

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "materialbox")

/** Built-in metadata sources. Streams always come from addons the user installs. */
object Sources {
    /** Community Anime Kitsu addon: anime catalogs, search and per-season episode lists. */
    const val KITSU = "https://anime-kitsu.strem.fun"
    /** Stremio's official metadata addon: movies and TV series by IMDb ID. */
    const val CINEMETA = "https://v3-cinemeta.strem.io"
}

class ContentRepository(private val client: StremioClient) {

    suspend fun home(): List<HomeRow> = coroutineScope {
        val rows = listOf(
            async { row("Trending anime", Sources.KITSU, "anime", "kitsu-anime-trending", MediaKind.ANIME) },
            async { row("Airing this season", Sources.KITSU, "anime", "kitsu-anime-airing", MediaKind.ANIME) },
            async { row("Popular movies", Sources.CINEMETA, "movie", "top", MediaKind.MOVIE) },
            async { row("Popular series", Sources.CINEMETA, "series", "top", MediaKind.SERIES) },
            async { row("Top rated anime", Sources.KITSU, "anime", "kitsu-anime-rating", MediaKind.ANIME) },
        ).awaitAll().filterNotNull()
        if (rows.isEmpty()) throw IOException("Couldn't load any catalogs. Check your connection.")
        rows
    }

    private suspend fun row(title: String, base: String, type: String, id: String, kind: MediaKind): HomeRow? =
        runCatching { client.catalog(base, type, id) }.getOrNull()
            ?.takeIf { it.isNotEmpty() }
            ?.let { HomeRow(title, it.map { p -> ContentMapping.toMediaItem(p, kind) }) }

    /** Searches anime, movies and series in parallel; a failing source doesn't hide the others. */
    suspend fun search(query: String): List<HomeRow> = coroutineScope {
        val extra = mapOf("search" to query)
        listOf(
            async { searchRow("Anime", Sources.KITSU, "anime", "kitsu-anime-list", extra, MediaKind.ANIME) },
            async { searchRow("Movies", Sources.CINEMETA, "movie", "top", extra, MediaKind.MOVIE) },
            async { searchRow("Series", Sources.CINEMETA, "series", "top", extra, MediaKind.SERIES) },
        ).awaitAll().filterNotNull()
    }

    private suspend fun searchRow(
        title: String, base: String, type: String, id: String, extra: Map<String, String>, kind: MediaKind,
    ): HomeRow? = runCatching { client.catalog(base, type, id, extra) }.getOrNull()
        ?.takeIf { it.isNotEmpty() }
        ?.let { HomeRow(title, it.map { p -> ContentMapping.toMediaItem(p, kind) }) }

    suspend fun details(item: MediaItem): Details {
        val meta = if (item.kind == MediaKind.ANIME) {
            client.meta(Sources.KITSU, "anime", item.id)
        } else {
            client.meta(Sources.CINEMETA, item.type, item.id)
        } ?: throw IOException("No details found for ${item.title}")
        return ContentMapping.toDetails(item, meta)
    }
}

data class InstalledAddon(val manifestUrl: String, val manifest: StremioManifest) {
    val baseUrl: String get() = StremioClient.baseUrl(manifestUrl)
}

class AddonRepository(private val context: Context, private val client: StremioClient) {
    private val urlsKey = stringSetPreferencesKey("addon_urls")
    private fun manifestKey(url: String) = stringPreferencesKey("manifest:$url")

    val addons: Flow<List<InstalledAddon>> = context.dataStore.data.map { prefs ->
        prefs[urlsKey].orEmpty().sorted().mapNotNull { url ->
            val raw = prefs[manifestKey(url)] ?: return@mapNotNull null
            runCatching { client.json.decodeFromString(StremioManifest.serializer(), raw) }
                .getOrNull()?.let { InstalledAddon(url, it) }
        }
    }

    /** Fetches and validates the manifest, then installs it. Returns the addon's name. */
    suspend fun add(input: String): String {
        val url = StremioClient.normalizeManifestUrl(input)
        val (manifest, raw) = client.manifest(url)
        if (manifest.streamResource == null) throw IOException("${manifest.name} doesn't provide streams")
        context.dataStore.edit {
            it[urlsKey] = it[urlsKey].orEmpty() + url
            it[manifestKey(url)] = raw
        }
        return manifest.name
    }

    suspend fun remove(url: String) {
        context.dataStore.edit {
            it[urlsKey] = it[urlsKey].orEmpty() - url
            it.remove(manifestKey(url))
        }
    }

    /** Re-downloads manifests so configuration changes on the addon's site are picked up. */
    suspend fun refresh() {
        val urls = context.dataStore.data.first()[urlsKey].orEmpty()
        for (url in urls) {
            val raw = runCatching { client.manifest(url).second }.getOrNull() ?: continue
            context.dataStore.edit { it[manifestKey(url)] = raw }
        }
    }
}

class StreamRepository(private val client: StremioClient) {

    data class Result(val options: List<StreamOption>, val failedAddons: List<String>)

    /** Asks every installed addon in parallel; per addon, tries the video's own ID then its IMDb ID. */
    suspend fun streams(addons: List<InstalledAddon>, details: Details, episode: EpisodeItem): Result = coroutineScope {
        val results = addons.map { addon ->
            async<Pair<InstalledAddon, List<StreamOption>?>> {
                val resource = addon.manifest.streamResource ?: return@async addon to emptyList()
                val type = ContentMapping.resolveStreamType(resource, details.streamType)
                var failed = false
                for (id in ContentMapping.streamIdCandidates(resource, episode)) {
                    val streams = runCatching { client.streams(addon.baseUrl, type, id) }
                        .onFailure { failed = true }
                        .getOrNull().orEmpty()
                    if (streams.isNotEmpty()) {
                        return@async addon to streams.map { ContentMapping.toStreamOption(addon.manifest.name, it) }
                    }
                }
                addon to (if (failed) null else emptyList())
            }
        }.awaitAll()
        Result(
            options = ContentMapping.sortStreams(results.flatMap { it.second.orEmpty() }),
            failedAddons = results.filter { it.second == null }.map { it.first.manifest.name },
        )
    }
}

enum class PlayerEngine(val label: String) { MPV("mpv"), EXOPLAYER("ExoPlayer") }

class SettingsRepository(private val context: Context) {
    private fun key(kind: MediaKind) = stringPreferencesKey("player_${kind.name.lowercase()}")

    /** Defaults: mpv for anime (better subtitle/ASS and codec support), ExoPlayer for the rest. */
    fun defaultEngine(kind: MediaKind) = if (kind == MediaKind.ANIME) PlayerEngine.MPV else PlayerEngine.EXOPLAYER

    val engines: Flow<Map<MediaKind, PlayerEngine>> = context.dataStore.data.map { prefs ->
        MediaKind.entries.associateWith { kind ->
            prefs[key(kind)]?.let { runCatching { PlayerEngine.valueOf(it) }.getOrNull() } ?: defaultEngine(kind)
        }
    }

    suspend fun setEngine(kind: MediaKind, engine: PlayerEngine) {
        context.dataStore.edit { it[key(kind)] = engine.name }
    }
}

@Serializable
data class WatchEntry(
    val item: MediaItem,
    val videoId: String,
    val episodeLabel: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** Continue-watching list: one entry per title, most recent first. */
class LibraryRepository(private val context: Context, private val client: StremioClient) {
    private val key = stringPreferencesKey("watch_history")
    private val serializer = ListSerializer(WatchEntry.serializer())

    val history: Flow<List<WatchEntry>> = context.dataStore.data.map { decode(it[key]) }

    private fun decode(raw: String?): List<WatchEntry> =
        raw?.let { runCatching { client.json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    suspend fun record(entry: WatchEntry) {
        context.dataStore.edit { prefs ->
            val list = decode(prefs[key]).filterNot { it.item.id == entry.item.id }
            // Finished titles (>95%) drop out of "continue watching".
            val updated = if (entry.progress > 0.95f) list else listOf(entry) + list
            prefs[key] = client.json.encodeToString(serializer, updated.take(MAX_ENTRIES))
        }
    }

    suspend fun resumePosition(itemId: String, videoId: String): Long =
        decode(context.dataStore.data.first()[key])
            .firstOrNull { it.item.id == itemId && it.videoId == videoId }?.positionMs ?: 0L

    suspend fun remove(itemId: String) {
        context.dataStore.edit { prefs ->
            prefs[key] = client.json.encodeToString(serializer, decode(prefs[key]).filterNot { it.item.id == itemId })
        }
    }

    private companion object {
        const val MAX_ENTRIES = 100
    }
}
