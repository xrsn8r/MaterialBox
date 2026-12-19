package app.materialbox.data.model

import kotlinx.serialization.Serializable

/** Decides the default player: anime goes to mpv, everything else to ExoPlayer. */
@Serializable
enum class MediaKind { ANIME, MOVIE, SERIES }

/** A title in a catalog row or search result. */
@Serializable
data class MediaItem(
    /** Stremio ID: kitsu:123 for anime, tt123 for movies and series. */
    val id: String,
    /** Stremio content type used for meta requests ("anime", "movie", "series"). */
    val type: String,
    val kind: MediaKind,
    val title: String,
    val poster: String? = null,
    val background: String? = null,
    val description: String? = null,
    val year: String? = null,
    /** Stylized title image, from the addon or TMDB. */
    val logo: String? = null,
    val genres: List<String> = emptyList(),
    val runtime: String? = null,
    val rating: String? = null,
)

data class Details(
    val item: MediaItem,
    /** Stremio type of the resolved meta ("movie" or "series"); used for stream requests. */
    val streamType: String,
    val description: String?,
    val background: String?,
    val logo: String?,
    val year: String?,
    val runtime: String?,
    val genres: List<String>,
    val rating: String?,
    val seasons: List<Season>,
    /** Set for movies: the single playable video. */
    val movie: EpisodeItem?,
    /** Credits and extras from the addon (TMDB, when set up, adds more on the screen). */
    val extra: ExtraInfo = ExtraInfo(),
)

data class Person(val name: String, val role: String? = null, val photo: String? = null)

data class Trailer(val youtubeId: String, val name: String, val year: String? = null) {
    val thumbnail: String get() = "https://img.youtube.com/vi/$youtubeId/hqdefault.jpg"
    val url: String get() = "https://www.youtube.com/watch?v=$youtubeId"
}

data class Company(val name: String, val logo: String?)

/** Everything beyond the basics shown on the details page. Empty fields are simply not shown. */
data class ExtraInfo(
    val tagline: String? = null,
    val overview: String? = null,
    val certification: String? = null,
    /** TMDB user score, 0–100. */
    val tmdbScore: Int? = null,
    val directors: List<String> = emptyList(),
    val creators: List<String> = emptyList(),
    val writers: List<String> = emptyList(),
    val cast: List<Person> = emptyList(),
    val companies: List<Company> = emptyList(),
    val trailers: List<Trailer> = emptyList(),
    /** Label/value pairs for the "Details" section (status, release date, budget…). */
    val facts: List<Pair<String, String>> = emptyList(),
) {
    /** This, with any empty field filled from [fallback]. */
    fun orElse(fallback: ExtraInfo) = ExtraInfo(
        tagline = tagline ?: fallback.tagline,
        overview = overview ?: fallback.overview,
        certification = certification ?: fallback.certification,
        tmdbScore = tmdbScore ?: fallback.tmdbScore,
        directors = directors.ifEmpty { fallback.directors },
        creators = creators.ifEmpty { fallback.creators },
        writers = writers.ifEmpty { fallback.writers },
        cast = cast.ifEmpty { fallback.cast },
        companies = companies.ifEmpty { fallback.companies },
        trailers = trailers.ifEmpty { fallback.trailers },
        facts = facts.ifEmpty { fallback.facts },
    )
}

data class Season(val number: Int, val label: String, val episodes: List<EpisodeItem>)

data class EpisodeItem(
    /** Stremio video ID used to request streams, e.g. kitsu:7442:1 or tt2560140:1:1. */
    val videoId: String,
    val season: Int,
    val number: Int,
    val title: String,
    val thumbnail: String? = null,
    val overview: String? = null,
    val released: String? = null,
    /** Equivalent IMDb video ID for addons that only accept IMDb IDs. */
    val imdbVideoId: String? = null,
)

data class StreamOption(
    val addonName: String,
    val label: String,
    val detail: String?,
    val url: String?,
    val infoHash: String?,
    val headers: Map<String, String>,
    val subtitles: List<SubtitleTrack>,
    val quality: Int?,
) {
    /** Torrent-only streams need a torrent engine or a debrid service; MaterialBox plays direct links. */
    val playable: Boolean get() = url != null
}

@Serializable
data class SubtitleTrack(val url: String, val language: String)

/** A catalog row. [key] identifies the catalog across reloads (addon id/type/catalog id). */
data class HomeRow(val title: String, val items: List<MediaItem>, val key: String = title)
