package app.materialbox.desktop

import app.materialbox.data.AddonSource
import app.materialbox.data.InstalledAddon
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import app.materialbox.player.DefaultLanguages
import app.materialbox.player.ShowTracks
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import java.io.IOException

/**
 * The desktop's library, addons and settings. They use the same preference names and formats as
 * the phone app, so the shared sync code (SyncCodec) moves them to and from the server unchanged.
 */
class AddonStore(private val store: JsonPrefStore, private val client: StremioClient) : AddonSource {
    override val addons: Flow<List<InstalledAddon>> = store.data.map { prefs ->
        @Suppress("UNCHECKED_CAST")
        (prefs[URLS] as? Set<String>).orEmpty().sorted().mapNotNull { url ->
            val raw = prefs["manifest:$url"] as? String ?: return@mapNotNull null
            runCatching { client.json.decodeFromString(StremioManifest.serializer(), raw) }.getOrNull()?.let { InstalledAddon(url, it) }
        }
    }

    suspend fun add(input: String): String {
        val url = StremioClient.normalizeManifestUrl(input)
        val (manifest, raw) = client.manifest(url)
        if (listOf("catalog", "meta", "stream").all { manifest.resource(it) == null }) {
            throw IOException("${manifest.name} provides no catalogs, details or streams")
        }
        store.edit { it[URLS] = urls(it) + url; it["manifest:$url"] = raw }
        return manifest.name
    }

    suspend fun remove(url: String) = store.edit { it[URLS] = urls(it) - url; it.remove("manifest:$url") }

    /** Fetches manifests for addons that arrived by sync, and forgets removed ones. */
    suspend fun syncManifests() {
        val prefs = store.data.first()
        val urls = urls(prefs)
        val stale = prefs.keys.filter { it.startsWith("manifest:") && it.removePrefix("manifest:") !in urls }
        val fetched = urls.filter { prefs["manifest:$it"] == null }
            .mapNotNull { url -> runCatching { url to client.manifest(url).second }.getOrNull() }
        if (stale.isEmpty() && fetched.isEmpty()) return
        store.edit { p -> stale.forEach { p.remove(it) }; fetched.forEach { (u, raw) -> p["manifest:$u"] = raw } }
    }

    @Suppress("UNCHECKED_CAST")
    private fun urls(p: Map<String, Any>) = (p[URLS] as? Set<String>).orEmpty()

    companion object { const val URLS = "addon_urls" }
}

class LibraryStore(private val store: JsonPrefStore, private val json: Json) {
    private val entries = ListSerializer(WatchEntry.serializer())
    private val items = ListSerializer(MediaItem.serializer())

    private fun decode(raw: Any?): List<WatchEntry> = (raw as? String)?.let { runCatching { json.decodeFromString(entries, it) }.getOrNull() }.orEmpty()
    private fun decodeItems(raw: Any?): List<MediaItem> = (raw as? String)?.let { runCatching { json.decodeFromString(items, it) }.getOrNull() }.orEmpty()
    @Suppress("UNCHECKED_CAST")
    private fun set(raw: Any?): Set<String> = (raw as? Set<String>).orEmpty()

    /** In progress, newest first (Continue watching). */
    val history: Flow<List<WatchEntry>> = store.data.map { decode(it[HISTORY]) }
    /** Everything watched, newest first. */
    val log: Flow<List<WatchEntry>> = store.data.map { decode(it[LOG]) }
    val watched: Flow<Set<String>> = store.data.map { set(it[WATCHED]) }
    val watchlist: Flow<List<MediaItem>> = store.data.map { decodeItems(it[WATCHLIST]) }
    val hidden: Flow<Set<String>> = store.data.map { set(it[HIDDEN]) }

    /** Saves progress, exactly as the phone does. Returns true the first time a video counts as watched. */
    suspend fun record(entry: WatchEntry): Boolean {
        var newlyWatched = false
        store.edit { p ->
            val logged = decode(p[LOG]).filterNot { it.item.id == entry.item.id && it.videoId == entry.videoId }
            p[LOG] = json.encodeToString(entries, (listOf(entry.copy(item = entry.item.copy(description = null))) + logged).take(MAX_LOG))
            val list = decode(p[HISTORY]).filterNot { it.item.id == entry.item.id }
            p[HISTORY] = json.encodeToString(entries, (if (entry.progress > 0.95f) list else listOf(entry) + list).take(MAX_ENTRIES))
            val hidden = set(p[HIDDEN])
            if (entry.item.id in hidden) p[HIDDEN] = hidden - entry.item.id
            if (entry.progress >= WATCHED_AT) {
                val mark = watchedKey(entry.item.id, entry.videoId)
                val now = set(p[WATCHED])
                if (mark !in now) { p[WATCHED] = now + mark; newlyWatched = true }
            }
        }
        return newlyWatched
    }

    suspend fun resumePosition(itemId: String, videoId: String): Long =
        decode(store.data.first()[HISTORY]).firstOrNull { it.item.id == itemId && it.videoId == videoId }?.positionMs ?: 0L

    suspend fun setWatched(itemId: String, videoIds: Collection<String>, on: Boolean) = store.edit { p ->
        val marks = videoIds.map { watchedKey(itemId, it) }.toSet()
        p[WATCHED] = if (on) set(p[WATCHED]) + marks else set(p[WATCHED]) - marks
    }

    suspend fun toggleWatchlist(item: MediaItem): Boolean {
        var added = false
        store.edit { p ->
            val list = decodeItems(p[WATCHLIST])
            val updated = if (list.any { it.id == item.id }) list.filterNot { it.id == item.id }
                else listOf(item.copy(description = null)).also { added = true } + list
            p[WATCHLIST] = json.encodeToString(items, updated)
        }
        return added
    }

    suspend fun removeFromContinue(itemId: String) = store.edit { p ->
        p[HISTORY] = json.encodeToString(entries, decode(p[HISTORY]).filterNot { it.item.id == itemId })
        p[HIDDEN] = set(p[HIDDEN]) + itemId
    }

    companion object {
        const val HISTORY = "watch_history"
        const val LOG = "watch_log"
        const val WATCHED = "watched_videos"
        const val WATCHLIST = "watchlist"
        const val HIDDEN = "continue_hidden"
        private const val MAX_ENTRIES = 100
        private const val MAX_LOG = 500
        const val WATCHED_AT = 0.9f
        fun watchedKey(itemId: String, videoId: String) = "$itemId|$videoId"
    }
}

enum class ThemeMode { SYSTEM, LIGHT, DARK }

class SettingsStore(private val store: JsonPrefStore, private val json: Json) {
    val themeMode: Flow<ThemeMode> = store.data.map { p -> (p["theme_mode"] as? String)?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM }
    suspend fun setThemeMode(m: ThemeMode) = store.edit { it["theme_mode"] = m.name }

    val pureBlack: Flow<Boolean> = store.data.map { it["pure_black"] as? Boolean ?: false }

    /** Accent colour name (see ui.Accent). Device-only: the phone takes its colours from the wallpaper. */
    val accent: Flow<String> = store.data.map { it["desktop_accent"] as? String ?: "VIOLET" }
    suspend fun setAccent(name: String) = store.edit { it["desktop_accent"] = name }
    suspend fun setPureBlack(on: Boolean) = store.edit { it["pure_black"] = on }

    val defaultLanguages: Flow<DefaultLanguages> = store.data.map { p ->
        (p["default_languages"] as? String)?.let { runCatching { json.decodeFromString(DefaultLanguages.serializer(), it) }.getOrNull() } ?: DefaultLanguages()
    }
    suspend fun setDefaultLanguages(v: DefaultLanguages) = store.edit { it["default_languages"] = json.encodeToString(DefaultLanguages.serializer(), v) }

    private val tracksSerializer = MapSerializer(String.serializer(), ShowTracks.serializer())
    private fun tracks(p: Map<String, Any>) = (p["show_tracks"] as? String)?.let { runCatching { json.decodeFromString(tracksSerializer, it) }.getOrNull() }.orEmpty()
    /** Audio and subtitle picks remembered for one show (shared with the phone). */
    suspend fun showTracks(itemId: String): ShowTracks? = tracks(store.data.first())[itemId]

    /** The mpv.exe to use; empty means the one bundled with the app (or mpv on PATH). Device-only. */
    val mpvPath: Flow<String> = store.data.map { it[MPV_PATH] as? String ?: "" }
    suspend fun setMpvPath(path: String) = store.edit { if (path.isBlank()) it.remove(MPV_PATH) else it[MPV_PATH] = path.trim() }

    /** Extra mpv options (the account's synced mpv.conf), passed to mpv at start. */
    val mpvConfig: Flow<String> = store.data.map { it["mpv_config"] as? String ?: "" }

    val recentSearches: Flow<List<String>> = store.data.map { p -> (p["recent_searches"] as? String)?.split('\n')?.filter { it.isNotBlank() }.orEmpty() }
    suspend fun addRecentSearch(q: String) = store.edit { p ->
        val list = (p["recent_searches"] as? String)?.split('\n')?.filter { it.isNotBlank() }.orEmpty()
        p["recent_searches"] = (listOf(q.trim()) + list.filterNot { it.equals(q.trim(), true) }).take(12).joinToString("\n")
    }

    companion object { const val MPV_PATH = "desktop_mpv_path" }
}

fun MediaItem.isAnime() = kind == MediaKind.ANIME
