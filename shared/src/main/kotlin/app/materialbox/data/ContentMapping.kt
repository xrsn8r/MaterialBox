package app.materialbox.data

import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.Person
import app.materialbox.data.model.Trailer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Season
import app.materialbox.data.model.StreamOption
import app.materialbox.data.model.SubtitleTrack
import app.materialbox.data.stremio.StremioManifest
import app.materialbox.data.stremio.StremioMeta
import app.materialbox.data.stremio.StremioMetaPreview
import app.materialbox.data.stremio.StremioStream

/** Pure conversions between Stremio data and the app model. No Android or network here. */
object ContentMapping {

    /**
     * IDs from anime databases. Each of these entries is a single season, unlike TVDB/IMDb/TMDB
     * IDs (preferred for anime: one show with all its seasons), which only identify anime via type or genre.
     */
    fun isAnimeId(id: String): Boolean =
        id.startsWith("kitsu:") || id.startsWith("anilist:") || id.startsWith("mal:") || id.startsWith("anidb:")

    /** Anime when the addon says so (type "anime") or the ID comes from an anime database. */
    fun kindOf(type: String, id: String): MediaKind = when {
        type == "anime" || isAnimeId(id) -> MediaKind.ANIME
        type == "movie" -> MediaKind.MOVIE
        else -> MediaKind.SERIES
    }

    fun toMediaItem(preview: StremioMetaPreview): MediaItem = MediaItem(
        id = preview.id,
        type = preview.type,
        kind = kindOf(preview.type, preview.id),
        title = preview.name ?: preview.id,
        poster = preview.poster,
        background = preview.background,
        description = preview.description,
        year = preview.releaseInfo,
        logo = preview.logo,
        genres = preview.genres.orEmpty(),
        runtime = preview.runtime,
        rating = preview.imdbRating,
    )

    fun toDetails(item: MediaItem, meta: StremioMeta): Details {
        val videos = meta.videos.orEmpty()
        val isMovie = meta.type == "movie" || videos.isEmpty()
        val movie = if (isMovie) {
            EpisodeItem(
                videoId = videos.singleOrNull()?.id ?: meta.id,
                season = 0,
                number = 1,
                title = meta.name ?: item.title,
                thumbnail = meta.background ?: meta.poster,
                imdbVideoId = meta.imdbId,
            )
        } else null

        val seasons = if (isMovie) emptyList() else {
            videos
                // Lists are drawn by these IDs, and an addon can send one twice.
                .distinctBy { it.id }
                .map { v ->
                    val imdb = when {
                        v.imdbId != null && v.imdbSeason != null && v.imdbEpisode != null ->
                            "${v.imdbId}:${v.imdbSeason}:${v.imdbEpisode}"
                        v.id.startsWith("tt") -> v.id
                        else -> null
                    }
                    // Kitsu-style entries are already one season each; their "season" mirrors IMDb's and would split them.
                    val season = if (isAnimeId(item.id)) 1 else (v.season ?: 1)
                    EpisodeItem(
                        videoId = v.id,
                        season = season,
                        number = v.episode ?: 0,
                        title = v.title ?: v.name ?: "Episode ${v.episode ?: ""}".trim(),
                        thumbnail = v.thumbnail,
                        overview = v.overview,
                        released = v.released,
                        imdbVideoId = imdb,
                    )
                }
                .groupBy { it.season }
                .map { (number, eps) ->
                    Season(
                        number = number,
                        label = if (number == 0) "Specials" else "Season $number",
                        episodes = eps.sortedBy { it.number },
                    )
                }
                // Specials last.
                .sortedWith(compareBy<Season> { it.number == 0 }.thenBy { it.number })
        }

        // TVDB/IMDb anime often arrives from a generic "series" catalog; the genre gives it away.
        val kind = if (meta.genres.orEmpty().any { it.equals("anime", ignoreCase = true) }) MediaKind.ANIME else item.kind
        return Details(
            item = item.copy(
                kind = kind,
                title = meta.name ?: item.title,
                poster = meta.poster ?: item.poster,
                background = meta.background ?: item.background,
                logo = meta.logo ?: item.logo,
            ),
            streamType = if (isMovie) "movie" else meta.type.takeIf { it != "movie" } ?: "series",
            description = meta.description ?: item.description,
            background = meta.background ?: item.background,
            logo = meta.logo,
            year = meta.releaseInfo ?: item.year,
            runtime = meta.runtime,
            genres = meta.genres.orEmpty(),
            rating = meta.imdbRating,
            seasons = seasons,
            movie = movie,
            extra = extraFromMeta(meta),
        )
    }

    /** Credits, trailers and facts the addon provides, read leniently. */
    fun extraFromMeta(meta: StremioMeta): ExtraInfo {
        val trailers = (
            meta.trailerStreams.objects().mapNotNull { o ->
                o.str("ytId")?.let { Trailer(it, o.str("title") ?: "Trailer") }
            } + meta.trailers.objects().mapNotNull { o ->
                o.str("source")?.takeIf { o.str("type").orEmpty().ifEmpty { "Trailer" } == "Trailer" }
                    ?.let { Trailer(it, "Trailer") }
            }
        ).distinctBy { it.youtubeId }
        return ExtraInfo(
            directors = meta.director.strings(),
            writers = meta.writer.strings(),
            cast = meta.cast.strings().map { Person(it) },
            trailers = trailers,
            facts = listOfNotNull(
                meta.status.strings().firstOrNull()?.let { "Status" to it },
                meta.country.strings().joinToString().takeIf { it.isNotBlank() }?.let { "Country" to it },
                meta.awards.strings().firstOrNull()?.let { "Awards" to it },
            ),
        )
    }

    /** A string, or every string in an array; anything else is ignored. */
    private fun JsonElement?.strings(): List<String> = when (this) {
        is JsonPrimitive -> listOfNotNull(contentOrNull?.takeIf { isString && it.isNotBlank() })
        is JsonArray -> mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.takeIf { s -> s.isNotBlank() } }
        else -> emptyList()
    }.map { it.trim() }.distinct()

    private fun JsonElement?.objects(): List<JsonObject> = (this as? JsonArray)?.filterIsInstance<JsonObject>().orEmpty()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }

    /** Details for a movie whose addons serve no meta: the catalog entry is enough to play it. */
    fun movieFromItem(item: MediaItem): Details = Details(
        item = item,
        streamType = "movie",
        description = item.description,
        background = item.background,
        logo = null,
        year = item.year,
        runtime = null,
        genres = emptyList(),
        rating = null,
        seasons = emptyList(),
        movie = EpisodeItem(videoId = item.id, season = 0, number = 1, title = item.title, imdbVideoId = item.id.takeIf { it.startsWith("tt") }),
    )

    /** IDs to request streams with, in order: the video's own ID, then its IMDb equivalent. */
    fun streamIdCandidates(resource: StremioManifest.Resource, episode: EpisodeItem): List<String> =
        listOfNotNull(
            episode.videoId.takeIf { resource.supportsPrefix(it) },
            episode.imdbVideoId?.takeIf { resource.supportsPrefix(it) },
        ).distinct()

    /** Addons declare the types they serve; anime-focused addons often use "anime". */
    fun resolveStreamType(resource: StremioManifest.Resource, type: String): String = when {
        resource.types.isEmpty() || type in resource.types -> type
        "anime" in resource.types -> "anime"
        else -> type
    }

    fun toStreamOption(addonName: String, stream: StremioStream): StreamOption {
        val label = (stream.name ?: addonName).replace('\n', ' ').trim()
        val detail = (stream.title ?: stream.description)?.trim()?.takeIf { it.isNotEmpty() }
        return StreamOption(
            addonName = addonName,
            label = label,
            detail = detail,
            url = stream.url,
            infoHash = stream.infoHash,
            headers = stream.behaviorHints?.proxyHeaders?.request.orEmpty(),
            subtitles = stream.subtitles.map { SubtitleTrack(it.url, it.lang ?: "Unknown") },
            quality = parseQuality("$label ${detail ?: ""}"),
        )
    }

    /** From the number, or from words such as "FHD", which some addons are set to say instead. */
    fun parseQuality(text: String): Int? {
        // Addons also write in decorative letters.
        val t = java.text.Normalizer.normalize(text, java.text.Normalizer.Form.NFKC).lowercase().replace(dtsHd, "")
        return when {
            "2160" in t || "4k" in t -> 2160
            "1440" in t -> 1440
            "1080" in t -> 1080
            "720" in t -> 720
            "576" in t -> 576
            "480" in t -> 480
            "360" in t -> 360
            else -> qualityWords.firstOrNull { (words, _) -> words.containsMatchIn(t) }?.second
        }
    }

    /** A sound format, not a picture in HD. */
    private val dtsHd = Regex("dts[- ]?hd")
    private val qualityWords = listOf(
        Regex("\\buhd\\b|\\bultra ?hd\\b") to 2160,
        Regex("\\bqhd\\b|\\b2k\\b") to 1440,
        Regex("\\bfhd\\b|\\bfull ?hd\\b") to 1080,
        Regex("\\bhd\\b") to 720,
        Regex("\\bsd\\b") to 480,
    )

    /** Playable direct links first, then by quality (highest first), keeping each addon's own order otherwise. */
    fun sortStreams(options: List<StreamOption>): List<StreamOption> =
        options.withIndex()
            .sortedWith(
                compareByDescending<IndexedValue<StreamOption>> { it.value.playable }
                    .thenByDescending { it.value.quality ?: 0 }
                    .thenBy { it.index }
            )
            .map { it.value }

    fun mimeTypeFor(url: String): String? {
        val path = url.substringBefore('?').lowercase()
        return when {
            path.endsWith(".m3u8") -> "application/x-mpegURL"
            path.endsWith(".mpd") -> "application/dash+xml"
            else -> null
        }
    }
}
