package app.materialbox.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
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
import app.materialbox.data.stremio.StremioCatalogDef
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

/** Thrown when there's nothing to show because no addon is installed yet. */
class NoAddonsException : IOException("No addons installed")

/**
 * Catalogs, search and details all come from the user's installed addons (e.g. an AIOStreams
 * instance); MaterialBox has no built-in metadata source.
 */
class ContentRepository(private val client: StremioClient, private val addons: AddonRepository) {

    private suspend fun installed(): List<InstalledAddon> =
        addons.addons.first().ifEmpty { throw NoAddonsException() }

    /** One row per browsable catalog, in the order the addons declare them. */
    suspend fun home(): List<HomeRow> = coroutineScope {
        val all = installed()
        val rows = all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
            addon.manifest.catalogs.filter { it.browsable }.map { cat ->
                async { row(addon, cat, rowTitle(addon, cat, all.size), emptyMap()) }
            }
        }.awaitAll().filterNotNull()
        if (rows.isEmpty() && all.any { it.manifest.catalogs.any { c -> c.browsable } }) {
            throw IOException("Couldn't load any catalogs. Check your connection.")
        }
        rows
    }

    /** Queries every catalog that accepts a search; a failing catalog doesn't hide the others. */
    suspend fun search(query: String): List<HomeRow> = coroutineScope {
        val all = installed()
        all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
            addon.manifest.catalogs.filter { it.searchable }.map { cat ->
                async { row(addon, cat, rowTitle(addon, cat, all.size), mapOf("search" to query)) }
            }
        }.awaitAll().filterNotNull()
    }

    private suspend fun row(
        addon: InstalledAddon, cat: StremioCatalogDef, title: String, extra: Map<String, String>,
    ): HomeRow? = runCatching { client.catalog(addon.baseUrl, cat.type, cat.id, extra) }.getOrNull()
        ?.takeIf { it.isNotEmpty() }
        ?.let { HomeRow(title, it.map(ContentMapping::toMediaItem), catalogKey(addon, cat)) }

    /** The home catalogs the installed addons declare, as (key, title), for the hero picker. */
    fun homeCatalogs(all: List<InstalledAddon>): List<Pair<String, String>> = all.flatMap { addon ->
        if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
        addon.manifest.catalogs.filter { it.browsable }.map { catalogKey(addon, it) to rowTitle(addon, it, all.size) }
    }

    private fun catalogKey(addon: InstalledAddon, cat: StremioCatalogDef) = "${addon.manifestUrl}|${cat.type}|${cat.id}"

    private fun rowTitle(addon: InstalledAddon, cat: StremioCatalogDef, addonCount: Int): String {
        val name = cat.name?.takeIf { it.isNotBlank() } ?: cat.id
        val type = cat.type.replaceFirstChar { it.uppercase() }
        val base = if (name.contains(type, ignoreCase = true)) name else "$name · $type"
        // Only name the addon when several are installed.
        return if (addonCount > 1) "$base (${addon.manifest.name})" else base
    }

    /** Whether any installed addon can describe this ID (e.g. a tvdb: ID for series). */
    suspend fun metaSupports(type: String, id: String): Boolean = installed().any { addon ->
        addon.manifest.metaResource?.let { it.supportsType(type) && it.supportsPrefix(id) } == true
    }

    /**
     * "Watch next" titles for the player's watch view, from the installed addons only: their catalogs
     * of the same type that accept a genre filter, queried with this title's genres. Empty (and the
     * section hidden) when no catalog supports that.
     */
    suspend fun suggestions(details: Details, limit: Int = 20): List<MediaItem> = coroutineScope {
        val all = runCatching { installed() }.getOrElse { return@coroutineScope emptyList() }
        val types = setOf(details.item.type, details.streamType)
        val genres = (details.genres.ifEmpty { details.item.genres })
        if (genres.isEmpty()) return@coroutineScope emptyList()
        val queries = all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
            addon.manifest.catalogs.filter { it.type in types }.mapNotNull { cat ->
                val genreExtra = cat.extra.firstOrNull { it.name == "genre" }
                    ?: if ("genre" in cat.extraSupported) StremioCatalogDef.Extra("genre") else null
                genreExtra ?: return@mapNotNull null
                // Only catalogs that need nothing but the genre.
                if (cat.extra.any { it.isRequired && it.name != "genre" } || (cat.extraRequired - "genre").isNotEmpty()) return@mapNotNull null
                // Prefer a genre the catalog lists, matched case-insensitively.
                val options = genreExtra.options
                val genre = if (options.isNullOrEmpty()) genres.first()
                    else genres.firstNotNullOfOrNull { g -> options.firstOrNull { it.equals(g, ignoreCase = true) } } ?: return@mapNotNull null
                addon to (cat to genre)
            }
        }.take(4)
        queries.map { (addon, q) ->
            async { runCatching { client.catalog(addon.baseUrl, q.first.type, q.first.id, mapOf("genre" to q.second)) }.getOrDefault(emptyList()) }
        }.awaitAll()
            .flatten()
            .map(ContentMapping::toMediaItem)
            .filter { it.id != details.item.id }
            .distinctBy { it.id }
            .take(limit)
    }

    /** Meta from the first addon that serves this type and ID; movies still play without one. */
    suspend fun details(item: MediaItem): Details {
        for (addon in installed()) {
            val res = addon.manifest.metaResource ?: continue
            if (!res.supportsType(item.type) || !res.supportsPrefix(item.id)) continue
            val meta = runCatching { client.meta(addon.baseUrl, item.type, item.id) }.getOrNull() ?: continue
            return ContentMapping.toDetails(item, meta)
        }
        if (item.kind == MediaKind.MOVIE) return ContentMapping.movieFromItem(item)
        throw IOException("None of your addons provide episode details for ${item.title}.")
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
        if (listOf("catalog", "meta", "stream").all { manifest.resource(it) == null }) {
            throw IOException("${manifest.name} provides no catalogs, details or streams" +
                " (if it's configurable, copy the URL from its configuration page)")
        }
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

    /**
     * After a sync changed the addon list: downloads manifests this device doesn't have yet and
     * forgets ones no longer installed.
     */
    suspend fun syncManifests() {
        val prefs = context.dataStore.data.first()
        val urls = prefs[urlsKey].orEmpty()
        val stale = prefs.asMap().keys.map { it.name }.filter { it.startsWith("manifest:") && it.removePrefix("manifest:") !in urls }
        val missing = urls.filter { prefs[manifestKey(it)] == null }
        val fetched = missing.mapNotNull { url -> runCatching { url to client.manifest(url).second }.getOrNull() }
        if (stale.isEmpty() && fetched.isEmpty()) return
        context.dataStore.edit { p ->
            stale.forEach { p.remove(stringPreferencesKey(it)) }
            fetched.forEach { (url, raw) -> p[manifestKey(url)] = raw }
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
                    // No torrent engine by design: only direct links are offered.
                    val playable = streams.map { ContentMapping.toStreamOption(addon.manifest.name, it) }.filter { it.playable }
                    if (playable.isNotEmpty()) return@async addon to playable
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

/** How plain-text subtitles look. Styled (ASS) anime subtitles keep their own look in mpv. */
@Serializable
data class SubtitleStyle(
    /** Percent of the default size. */
    val sizePercent: Int = 100,
    val color: SubColor = SubColor.WHITE,
    val edge: SubEdge = SubEdge.OUTLINE,
    /** Lift from the bottom, percent of the screen height. */
    val bottomPercent: Int = 6,
)

enum class SubColor(val label: String, val argb: Long) {
    WHITE("White", 0xFFFFFFFF), YELLOW("Yellow", 0xFFFFEB3B), CYAN("Cyan", 0xFF80DEEA), GREEN("Green", 0xFFA5D6A7)
}

enum class SubEdge(val label: String) { OUTLINE("Outline"), SHADOW("Shadow"), BOX("Box"), NONE("None") }

/** Everything a player needs from settings when it starts. */
data class PlayerPrefs(
    val subtitleStyle: SubtitleStyle = SubtitleStyle(),
    val mpvConfig: String = "",
    /** Glow the picture's colours into the black bars around it, like YouTube's ambient mode. */
    val ambient: Boolean = true,
)

/** Anime openings/endings: don't show, offer a Skip button, or skip automatically. */
enum class SkipMode(val label: String) { OFF("Off"), BUTTON("Button"), AUTO("Automatic") }

/** App appearance: follow the system, or force light or dark. */
enum class ThemeMode(val label: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

enum class PlayerEngine(val label: String) { MPV("mpv"), EXOPLAYER("ExoPlayer") }

private const val MAX_REMEMBERED_SHOWS = 500
private const val MAX_RECENT_SEARCHES = 12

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

    private val themeModeKey = stringPreferencesKey("theme_mode")

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[themeModeKey]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[themeModeKey] = mode.name }
    }

    private val recentSearchesKey = stringPreferencesKey("recent_searches")
    private val stringList = ListSerializer(kotlinx.serialization.serializer<String>())

    val recentSearches: Flow<List<String>> = context.dataStore.data.map { prefs ->
        prefs[recentSearchesKey]?.let { runCatching { prefsJson.decodeFromString(stringList, it) }.getOrNull() }.orEmpty()
    }

    private suspend fun editRecent(change: (List<String>) -> List<String>) {
        context.dataStore.edit { prefs ->
            val list = prefs[recentSearchesKey]?.let { runCatching { prefsJson.decodeFromString(stringList, it) }.getOrNull() }.orEmpty()
            prefs[recentSearchesKey] = prefsJson.encodeToString(stringList, change(list))
        }
    }

    suspend fun addRecentSearch(query: String) {
        val q = query.trim().takeIf { it.length >= 2 } ?: return
        editRecent { list -> (listOf(q) + list.filterNot { it.equals(q, ignoreCase = true) }).take(MAX_RECENT_SEARCHES) }
    }

    suspend fun removeRecentSearch(query: String) = editRecent { list -> list - query }

    suspend fun clearRecentSearches() = editRecent { emptyList() }

    private val defaultLanguagesKey = stringPreferencesKey("default_languages")
    val defaultLanguages: Flow<app.materialbox.player.DefaultLanguages> = context.dataStore.data.map { prefs ->
        prefs[defaultLanguagesKey]?.let { runCatching { prefsJson.decodeFromString(app.materialbox.player.DefaultLanguages.serializer(), it) }.getOrNull() }
            ?: app.materialbox.player.DefaultLanguages()
    }
    suspend fun setDefaultLanguages(value: app.materialbox.player.DefaultLanguages) {
        context.dataStore.edit { it[defaultLanguagesKey] = prefsJson.encodeToString(app.materialbox.player.DefaultLanguages.serializer(), value) }
    }

    private val showTracksKey = stringPreferencesKey("show_tracks")
    private val showTracksSerializer = kotlinx.serialization.builtins.MapSerializer(
        kotlinx.serialization.serializer<String>(), app.materialbox.player.ShowTracks.serializer(),
    )

    /** The audio and subtitle picks remembered for a show (or film), if any. */
    suspend fun showTracks(id: String): app.materialbox.player.ShowTracks? {
        val raw = context.dataStore.data.first()[showTracksKey] ?: return null
        return runCatching { prefsJson.decodeFromString(showTracksSerializer, raw) }.getOrNull()?.get(id)
    }

    suspend fun rememberTrack(id: String, type: app.materialbox.player.TrackType, choice: app.materialbox.player.TrackChoice) {
        context.dataStore.edit { prefs ->
            val map = prefs[showTracksKey]?.let { runCatching { prefsJson.decodeFromString(showTracksSerializer, it) }.getOrNull() }.orEmpty()
            val updated = LinkedHashMap(map)
            val current = updated.remove(id) ?: app.materialbox.player.ShowTracks()
            updated[id] = current.with(type, choice) // most recent last
            while (updated.size > MAX_REMEMBERED_SHOWS) updated.remove(updated.keys.first())
            prefs[showTracksKey] = prefsJson.encodeToString(showTracksSerializer, updated)
        }
    }

    private val subStyleKey = stringPreferencesKey("subtitle_style")
    private val mpvConfigKey = stringPreferencesKey("mpv_config")
    private val animeSkipIdKey = stringPreferencesKey("anime_skip_client_id")
    private val prefsJson = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    val playerPrefs: Flow<PlayerPrefs> = context.dataStore.data.map { prefs ->
        PlayerPrefs(
            subtitleStyle = prefs[subStyleKey]?.let { runCatching { prefsJson.decodeFromString(SubtitleStyle.serializer(), it) }.getOrNull() }
                ?: SubtitleStyle(),
            mpvConfig = prefs[mpvConfigKey].orEmpty(),
            ambient = prefs[ambientKey] ?: true,
        )
    }
    suspend fun setSubtitleStyle(style: SubtitleStyle) {
        context.dataStore.edit { it[subStyleKey] = prefsJson.encodeToString(SubtitleStyle.serializer(), style) }
    }
    private val ambientKey = booleanPreferencesKey("ambient_mode")
    suspend fun setAmbient(on: Boolean) { context.dataStore.edit { it[ambientKey] = on } }

    suspend fun setMpvConfig(text: String) { context.dataStore.edit { it[mpvConfigKey] = text } }

    /** anime-skip.com client ID; blank uses their public shared one. */
    val animeSkipClientId: Flow<String> = context.dataStore.data.map { it[animeSkipIdKey].orEmpty() }
    suspend fun setAnimeSkipClientId(id: String) { context.dataStore.edit { it[animeSkipIdKey] = id.trim() } }

    private val pureBlackKey = booleanPreferencesKey("pure_black")
    /** AMOLED black backgrounds whenever the app is dark (Dark, or System while the phone is dark). */
    val pureBlack: Flow<Boolean> = context.dataStore.data.map { it[pureBlackKey] ?: false }
    suspend fun setPureBlack(on: Boolean) { context.dataStore.edit { it[pureBlackKey] = on } }

    private val autoplayKey = booleanPreferencesKey("autoplay_next")
    private val skipModeKey = stringPreferencesKey("skip_mode")

    /** Play the next episode automatically when one ends. */
    private val heroTrailersKey = booleanPreferencesKey("hero_trailers")
    val heroTrailers: Flow<Boolean> = context.dataStore.data.map { it[heroTrailersKey] ?: false }
    suspend fun setHeroTrailers(on: Boolean) { context.dataStore.edit { it[heroTrailersKey] = on } }

    val autoplayNext: Flow<Boolean> = context.dataStore.data.map { it[autoplayKey] ?: true }
    suspend fun setAutoplayNext(on: Boolean) { context.dataStore.edit { it[autoplayKey] = on } }

    val skipMode: Flow<SkipMode> = context.dataStore.data.map { prefs ->
        prefs[skipModeKey]?.let { runCatching { SkipMode.valueOf(it) }.getOrNull() } ?: SkipMode.BUTTON
    }
    suspend fun setSkipMode(mode: SkipMode) { context.dataStore.edit { it[skipModeKey] = mode.name } }

    private val heroHiddenKey = stringSetPreferencesKey("hero_hidden_catalogs")

    /** Catalog keys left out of the Home hero; everything is shown by default. */
    val heroHidden: Flow<Set<String>> = context.dataStore.data.map { it[heroHiddenKey].orEmpty() }

    private val rowOrderKey = stringPreferencesKey("home_row_order")
    private val rowsHiddenKey = stringSetPreferencesKey("home_rows_hidden")

    /** Catalog keys in the order the user arranged Home's rows; empty means the addons' order. */
    val rowOrder: Flow<List<String>> = context.dataStore.data.map { prefs ->
        prefs[rowOrderKey]?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
    }
    suspend fun setRowOrder(keys: List<String>) { context.dataStore.edit { it[rowOrderKey] = keys.joinToString("\n") } }

    /** Catalog keys whose rows are hidden from Home (they can still feed the hero). */
    val rowsHidden: Flow<Set<String>> = context.dataStore.data.map { it[rowsHiddenKey].orEmpty() }
    suspend fun setRowShown(catalogKey: String, shown: Boolean) {
        context.dataStore.edit {
            val now = it[rowsHiddenKey].orEmpty()
            it[rowsHiddenKey] = if (shown) now - catalogKey else now + catalogKey
        }
    }

    suspend fun setInHero(catalogKey: String, shown: Boolean) {
        context.dataStore.edit {
            val now = it[heroHiddenKey].orEmpty()
            it[heroHiddenKey] = if (shown) now - catalogKey else now + catalogKey
        }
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

    /**
     * Saves progress. Returns true the first time this video passes [WATCHED_AT] (so the caller
     * can sync it as watched once).
     */
    private val logKey = stringPreferencesKey("watch_log")

    /**
     * Everything watched, newest first: one entry per episode (or film), finished ones included,
     * unlike [history], which only keeps what's in progress. Shown as Library → History.
     */
    val log: Flow<List<WatchEntry>> = context.dataStore.data.map { decode(it[logKey]) }

    suspend fun removeFromLog(itemId: String, videoId: String) {
        context.dataStore.edit { prefs ->
            prefs[logKey] = client.json.encodeToString(serializer, decode(prefs[logKey]).filterNot { it.item.id == itemId && it.videoId == videoId })
        }
    }

    suspend fun clearLog() { context.dataStore.edit { it.remove(logKey) } }

    suspend fun record(entry: WatchEntry): Boolean {
        var newlyWatched = false
        context.dataStore.edit { prefs ->
            val logged = decode(prefs[logKey]).filterNot { it.item.id == entry.item.id && it.videoId == entry.videoId }
            prefs[logKey] = client.json.encodeToString(serializer, (listOf(entry.copy(item = entry.item.copy(description = null))) + logged).take(MAX_LOG))
            val list = decode(prefs[key]).filterNot { it.item.id == entry.item.id }
            // Finished titles (>95%) drop out of "continue watching".
            val updated = if (entry.progress > 0.95f) list else listOf(entry) + list
            prefs[key] = client.json.encodeToString(serializer, updated.take(MAX_ENTRIES))
            // Watching it again brings a title back if it was removed from Continue watching.
            prefs[continueHiddenKey]?.let { hidden -> if (entry.item.id in hidden) prefs[continueHiddenKey] = hidden - entry.item.id }
            if (entry.progress >= WATCHED_AT) {
                val mark = watchedKey(entry.item.id, entry.videoId)
                val now = prefs[watchedSetKey].orEmpty()
                if (mark !in now) {
                    prefs[watchedSetKey] = now + mark
                    newlyWatched = true
                }
            }
        }
        return newlyWatched
    }

    private val watchedSetKey = stringSetPreferencesKey("watched_videos")
    private val watchlistKey = stringPreferencesKey("watchlist")
    private val itemsSerializer = ListSerializer(MediaItem.serializer())

    /** Watched videos as "itemId|videoId". */
    val watched: Flow<Set<String>> = context.dataStore.data.map { it[watchedSetKey].orEmpty() }

    /** Marks several videos of one title watched or unwatched in a single write. */
    suspend fun setWatched(itemId: String, videoIds: Collection<String>, watched: Boolean) {
        if (videoIds.isEmpty()) return
        context.dataStore.edit {
            val now = it[watchedSetKey].orEmpty()
            val marks = videoIds.map { v -> watchedKey(itemId, v) }.toSet()
            it[watchedSetKey] = if (watched) now + marks else now - marks
        }
    }

    suspend fun setWatched(itemId: String, videoId: String, watched: Boolean) {
        context.dataStore.edit {
            val now = it[watchedSetKey].orEmpty()
            val mark = watchedKey(itemId, videoId)
            it[watchedSetKey] = if (watched) now + mark else now - mark
        }
    }

    /** Titles saved for later, newest first. Kept on the device; Simkl's Plan to Watch is synced on top. */
    val watchlist: Flow<List<MediaItem>> = context.dataStore.data.map { prefs ->
        prefs[watchlistKey]?.let { runCatching { client.json.decodeFromString(itemsSerializer, it) }.getOrNull() }.orEmpty()
    }

    suspend fun setWatchlisted(item: MediaItem, on: Boolean) {
        context.dataStore.edit { prefs ->
            val list = prefs[watchlistKey]?.let { runCatching { client.json.decodeFromString(itemsSerializer, it) }.getOrNull() }.orEmpty()
                .filterNot { it.id == item.id }
            prefs[watchlistKey] = client.json.encodeToString(itemsSerializer, if (on) listOf(item.copy(description = null)) + list else list)
        }
    }

    /** Adds or removes; returns true if the item is now on the watchlist. */
    suspend fun toggleWatchlist(item: MediaItem): Boolean {
        var added = false
        context.dataStore.edit { prefs ->
            val list = prefs[watchlistKey]?.let { runCatching { client.json.decodeFromString(itemsSerializer, it) }.getOrNull() }.orEmpty()
            val updated = if (list.any { it.id == item.id }) list.filterNot { it.id == item.id }
            else listOf(item.copy(description = null)).also { added = true } + list
            prefs[watchlistKey] = client.json.encodeToString(itemsSerializer, updated)
        }
        return added
    }

    suspend fun resumePosition(itemId: String, videoId: String): Long =
        decode(context.dataStore.data.first()[key])
            .firstOrNull { it.item.id == itemId && it.videoId == videoId }?.positionMs ?: 0L

    suspend fun remove(itemId: String) {
        context.dataStore.edit { prefs ->
            prefs[key] = client.json.encodeToString(serializer, decode(prefs[key]).filterNot { it.item.id == itemId })
        }
    }

    private val continueHiddenKey = stringSetPreferencesKey("continue_hidden")

    /** Titles removed from Continue watching (also hides ones Simkl says you're watching). */
    val continueHidden: Flow<Set<String>> = context.dataStore.data.map { it[continueHiddenKey].orEmpty() }

    /**
     * Removes a title from Continue watching: drops its local progress entry and hides it from
     * the Simkl "Watching" items there. Nothing is changed on Simkl. Watching it again undoes this.
     */
    suspend fun removeFromContinue(itemId: String) {
        context.dataStore.edit { prefs ->
            prefs[key] = client.json.encodeToString(serializer, decode(prefs[key]).filterNot { it.item.id == itemId })
            prefs[continueHiddenKey] = prefs[continueHiddenKey].orEmpty() + itemId
        }
    }

    companion object {
        private const val MAX_ENTRIES = 100
        private const val MAX_LOG = 500
        /** Progress at which a video counts as watched (credits usually start before the end). */
        const val WATCHED_AT = 0.9f
        fun watchedKey(itemId: String, videoId: String) = "$itemId|$videoId"
    }
}

/** Theme mode name and pure black flag, read directly for the crash screen. */
object CrashThemePrefs {
    suspend fun read(context: Context): Pair<String, Boolean> {
        val prefs = context.dataStore.data.first()
        return (prefs[stringPreferencesKey("theme_mode")] ?: "SYSTEM") to (prefs[booleanPreferencesKey("pure_black")] ?: false)
    }
}

/** Sorts [items] by their position in [order] (by [key]); ones not in it keep their order, after the rest. */
fun <T> arrangeByOrder(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
    if (order.isEmpty()) return items
    val index = order.withIndex().associate { it.value to it.index }
    return items.withIndex().sortedWith(compareBy({ index[key(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
}
