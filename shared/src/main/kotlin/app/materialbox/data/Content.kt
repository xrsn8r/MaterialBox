package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.data.stremio.AddonTroubleException
import app.materialbox.data.ai.RawPick
import app.materialbox.data.ai.TitleMatch
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.data.stremio.StremioCatalogDef
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import java.io.IOException

/** How long an addon's answer is used before it's asked again. New episodes and changed rows can take this long to show. */
private const val HOUR = 3_600_000L
private const val ROWS_AGE = 3 * HOUR
private const val DETAILS_AGE = 6 * HOUR
/** A title's page checks for new episodes when what it shows is older than this. */
const val PAGE_AGE = 10 * 60_000L
/** Any saved answer will do, to have something to show at once. */
const val ANY_AGE = Long.MAX_VALUE
private const val SEARCH_AGE = HOUR
private const val FIND_AGE = 24 * HOUR

class NoAddonsException : IOException("No addons installed")

/**
 * Catalogs, search and details all come from the user's installed addons (e.g. an AIOStreams
 * instance); MaterialBox has no built-in metadata source.
 */
private val NOT_GENRES = setOf("none", "all", "any", "default", "top", "popular", "new", "trending", "rating", "year")

/** Where the installed addons come from (the phone's or the desktop's own storage). */
interface AddonSource {
    val addons: Flow<List<InstalledAddon>>
}

class ContentRepository(private val client: StremioClient, private val addons: AddonSource) {

    private suspend fun installed(): List<InstalledAddon> =
        addons.addons.first().ifEmpty { throw NoAddonsException() }

    /** One row per browsable catalog, in the order the addons declare them. [fresh] asks the addons for all of them again. */
    suspend fun home(fresh: Boolean = false): List<HomeRow> = coroutineScope {
        val all = installed()
        val answers = all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
            addon.manifest.catalogs.filter { it.browsable }.map { cat ->
                async { attempt { row(addon, cat, rowTitle(addon, cat, all.size), emptyMap(), if (fresh) 0 else ROWS_AGE) } }
            }
        }.awaitAll()
        val rows = answers.mapNotNull { it.getOrNull() }.distinctBy { it.key }
        if (rows.isEmpty() && all.any { it.manifest.catalogs.any { c -> c.browsable } }) {
            answers.firstNotNullOfOrNull { it.exceptionOrNull() as? AddonTroubleException }?.let { throw it }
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
                async { attempt { row(addon, cat, rowTitle(addon, cat, all.size), mapOf("search" to query), SEARCH_AGE) } }
            }
        }.awaitAll().rows()
    }

    /** The title a suggestion names, if any addon's search has it. */
    suspend fun find(pick: RawPick): MediaItem? {
        val all = installed()
        val catalogs = all.filter { it.manifest.resource("catalog") != null }.flatMap { addon ->
            addon.manifest.catalogs.filter { it.searchable && (it.type.startsWith("anime") || (it.type == "movie") == pick.isMovie) }.map { addon to it }
        }
        for (name in listOfNotNull(pick.title, pick.originalTitle).filter { it.isNotBlank() }.distinctBy(TitleMatch::normalize)) {
            val found = coroutineScope {
                catalogs.map { (addon, cat) ->
                    async { attempt { client.catalog(addon.baseUrl, cat.type, cat.id, mapOf("search" to name), FIND_AGE) }.getOrDefault(emptyList()) }
                }.awaitAll()
            }.flatten().map(ContentMapping::toMediaItem)
            TitleMatch.best(pick, found)?.let { return it }
        }
        return null
    }

    private suspend fun row(
        addon: InstalledAddon, cat: StremioCatalogDef, title: String, extra: Map<String, String>, maxAge: Long,
    ): HomeRow? = client.catalog(addon.baseUrl, cat.type, cat.id, extra, maxAge)
        .takeIf { it.isNotEmpty() }
        ?.let { HomeRow(title, it.map(ContentMapping::toMediaItem).distinctBy { m -> m.id }, catalogKey(addon, cat)) }

    /** The home catalogs the installed addons declare, as (key, title), for the hero picker. */
    fun homeCatalogs(all: List<InstalledAddon>): List<Pair<String, String>> = all.flatMap { addon ->
        if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
        addon.manifest.catalogs.filter { it.browsable }.map { catalogKey(addon, it) to rowTitle(addon, it, all.size) }
    }.distinctBy { it.first }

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

    /** Genres the addons' catalogs can be browsed by, the ones most catalogs share first. */
    fun genres(all: List<InstalledAddon>, limit: Int = 24): List<String> =
        all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) emptyList()
            else addon.manifest.catalogs.flatMap { cat -> cat.genreFilter?.options.orEmpty().map { it.trim() }.distinctBy { it.lowercase() } }
        }
            // Some catalogs put years, sort orders or "None" in the same list.
            .filter { g -> g.length in 3..24 && g.none(Char::isDigit) && g.lowercase() !in NOT_GENRES }
            .groupBy { it.lowercase() }.values
            .sortedByDescending { it.size }
            .map { it.first() }
            .take(limit)

    /** One row per catalog that lists [genre]; a failing catalog doesn't hide the others. */
    suspend fun browse(genre: String): List<HomeRow> = coroutineScope {
        val all = installed()
        all.flatMap { addon ->
            if (addon.manifest.resource("catalog") == null) return@flatMap emptyList()
            addon.manifest.catalogs.mapNotNull { cat ->
                val option = cat.genreFilter?.options?.firstOrNull { it.trim().equals(genre, ignoreCase = true) } ?: return@mapNotNull null
                async { attempt { row(addon, cat, rowTitle(addon, cat, all.size), mapOf("genre" to option), ROWS_AGE) } }
            }
        }.awaitAll().rows()
    }

    /** What was found. When every catalog failed, that's said instead of "nothing found". */
    private fun List<kotlin.Result<HomeRow?>>.rows(): List<HomeRow> {
        if (isNotEmpty() && all { it.isFailure }) throw first().exceptionOrNull()!!
        return mapNotNull { it.getOrNull() }.distinctBy { it.key }
    }

    /** Meta from the first addon that serves this type and ID; movies still play without one. */
    /** The title and its episode [videoId]; asks the addon again when that episode isn't known yet. */
    suspend fun detailsWith(item: MediaItem, videoId: String): Details {
        val known = details(item)
        if (known.movie != null || known.seasons.any { s -> s.episodes.any { it.videoId == videoId } }) return known
        return attempt { details(item, maxAge = 0) }.getOrDefault(known)
    }

    suspend fun details(item: MediaItem, maxAge: Long = DETAILS_AGE): Details {
        var trouble: Throwable? = null
        for (addon in installed()) {
            val res = addon.manifest.metaResource ?: continue
            if (!res.supportsType(item.type) || !res.supportsPrefix(item.id)) continue
            val meta = attempt { client.meta(addon.baseUrl, item.type, item.id, maxAge) }.onFailure { trouble = it }.getOrNull() ?: continue
            return ContentMapping.toDetails(item, meta)
        }
        if (item.kind == MediaKind.MOVIE) return ContentMapping.movieFromItem(item)
        (trouble as? AddonTroubleException)?.let { throw it }
        throw IOException("None of your addons provide episode details for ${item.title}.")
    }
}

data class InstalledAddon(val manifestUrl: String, val manifest: StremioManifest) {
    val baseUrl: String get() = StremioClient.baseUrl(manifestUrl)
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
                    val streams = attempt { client.streams(addon.baseUrl, type, id) }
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

