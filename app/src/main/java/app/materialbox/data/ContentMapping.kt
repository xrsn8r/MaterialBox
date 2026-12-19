package app.materialbox.data

import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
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

    fun isAnimeId(id: String): Boolean =
        id.startsWith("kitsu:") || id.startsWith("anilist:") || id.startsWith("mal:") || id.startsWith("anidb:")

    fun toMediaItem(preview: StremioMetaPreview, kind: MediaKind): MediaItem = MediaItem(
        id = preview.id,
        type = if (kind == MediaKind.ANIME) "anime" else preview.type,
        kind = kind,
        title = preview.name ?: preview.id,
        poster = preview.poster,
        background = preview.background,
        description = preview.description,
        year = preview.releaseInfo,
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
                .map { v ->
                    val imdb = when {
                        v.imdbId != null && v.imdbSeason != null && v.imdbEpisode != null ->
                            "${v.imdbId}:${v.imdbSeason}:${v.imdbEpisode}"
                        v.id.startsWith("tt") -> v.id
                        else -> null
                    }
                    // Kitsu entries are already one season each; their "season" mirrors IMDb's and would split them.
                    val season = if (item.kind == MediaKind.ANIME) 1 else (v.season ?: 1)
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

        return Details(
            item = item.copy(
                title = meta.name ?: item.title,
                poster = meta.poster ?: item.poster,
                background = meta.background ?: item.background,
            ),
            streamType = if (isMovie) "movie" else "series",
            description = meta.description ?: item.description,
            background = meta.background ?: item.background,
            logo = meta.logo,
            year = meta.releaseInfo ?: item.year,
            runtime = meta.runtime,
            genres = meta.genres.orEmpty(),
            rating = meta.imdbRating,
            seasons = seasons,
            movie = movie,
        )
    }

    /** IDs to request streams with, in order: the video's own ID, then its IMDb equivalent. */
    fun streamIdCandidates(resource: StremioManifest.StreamResource, episode: EpisodeItem): List<String> =
        listOfNotNull(
            episode.videoId.takeIf { resource.supportsPrefix(it) },
            episode.imdbVideoId?.takeIf { resource.supportsPrefix(it) },
        ).distinct()

    /** Addons declare the types they serve; anime-focused addons often use "anime". */
    fun resolveStreamType(resource: StremioManifest.StreamResource, type: String): String = when {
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

    fun parseQuality(text: String): Int? {
        val t = text.lowercase()
        return when {
            "2160" in t || "4k" in t || "uhd" in t -> 2160
            "1440" in t -> 1440
            "1080" in t -> 1080
            "720" in t -> 720
            "576" in t -> 576
            "480" in t -> 480
            "360" in t -> 360
            else -> null
        }
    }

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
