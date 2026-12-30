package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.Company
import app.materialbox.data.model.ExtraInfo
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.Person
import app.materialbox.data.model.Trailer
import app.materialbox.data.model.RelatedTitle
import java.text.NumberFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.io.IOException

/**
 * Optional TMDB enrichment: stylized title logos (and backdrops when the addon has none).
 * Only used when the user saves their own TMDB key in Settings; the key stays on the device.
 * Addon-provided logos always win, so this only fills gaps.
 */
class TmdbRepository(
    private val store: PrefStore,
    private val http: OkHttpClient,
    private val anime: AnimeMapping,
    /** TMDB image size for backdrops; a monitor wants "original". */
    private val backdropSize: String = "w1280",
) {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val keyPref = stringKey("tmdb_key")
    private val enabledPref = booleanKey("tmdb_logos")

    /** Cached per item ID: the chosen artwork, or empty when TMDB has none. */
    private val cache = ConcurrentHashMap<String, TmdbArt>()

    data class Settings(val key: String, val enabled: Boolean) {
        val active: Boolean get() = enabled && key.isNotBlank()
    }

    val settings: Flow<Settings> = combine(store.value(keyPref), store.value(enabledPref)) { key, on ->
        Settings(key.orEmpty().trim(), on ?: true)
    }

    suspend fun save(key: String, enabled: Boolean) {
        store.edit {
            it[keyPref] = key.trim()
            it[enabledPref] = enabled
        }
        cache.clear()
        infoCache.clear()
        resolved.clear()
    }

    /** Logo and backdrop for an item, or null if TMDB isn't set up or has none. */
    suspend fun art(item: MediaItem): TmdbArt? {
        val s = settings.first()
        if (!s.active) return null
        val art = cache[item.id]
            ?: attempt { withContext(Dispatchers.IO) { fetchArt(s.key, item) } }.getOrNull()?.also { cache[item.id] = it }
        return art?.takeUnless { it.isEmpty }
    }

    private val infoCache = ConcurrentHashMap<String, ExtraInfo>()
    private val resolved = ConcurrentHashMap<String, TmdbMapping.Ref.Direct>()

    /**
     * Extra details (credits, studios, trailers, certification…) for the details page,
     * or null if TMDB isn't set up, can't identify the title, or is unreachable.
     */
    suspend fun info(item: MediaItem): ExtraInfo? {
        val s = settings.first()
        if (!s.active) return null
        infoCache[item.id]?.let { return it }
        return attempt {
            withContext(Dispatchers.IO) {
                val target = resolve(s.key, item) ?: return@withContext null
                val lang = Locale.getDefault().language
                val append = if (target.type == "movie") "credits,videos,release_dates,recommendations" else "credits,videos,content_ratings,recommendations"
                val raw = get(
                    s.key, "${target.type}/${target.id}",
                    mapOf(
                        "append_to_response" to append,
                        "language" to Locale.getDefault().toLanguageTag(),
                        "include_video_language" to "$lang,en,null",
                    ),
                )
                val details = json.decodeFromString(DetailsResponse.serializer(), raw)
                val info = TmdbMapping.toExtraInfo(details, isMovie = target.type == "movie", region = Locale.getDefault().country)
                // Films in a series (e.g. the other Dune films), oldest first.
                val collection = details.collection?.let { ref ->
                    runCatching {
                        json.decodeFromString(
                            CollectionResponse.serializer(),
                            get(s.key, "collection/${ref.id}", mapOf("language" to Locale.getDefault().toLanguageTag())),
                        )
                    }.getOrNull()
                }
                if (collection == null || collection.parts.size < 2) info
                else info.copy(
                    collectionName = collection.name,
                    collection = TmdbMapping.collectionParts(collection.parts),
                )
            }
        }.getOrNull()?.also { infoCache[item.id] = it }
    }

    /** IMDb and TVDB IDs for a TMDB title, to open it through the addons. */
    suspend fun externalIds(title: RelatedTitle): ExternalIds? {
        val s = settings.first()
        if (s.key.isBlank()) return null
        return attempt {
            withContext(Dispatchers.IO) {
                json.decodeFromString(
                    ExternalIds.serializer(),
                    get(s.key, "${if (title.isMovie) "movie" else "tv"}/${title.tmdbId}/external_ids", emptyMap()),
                )
            }
        }.getOrNull()
    }

    /** The TMDB entry for an item, or null if it can't be identified. */
    private fun resolve(key: String, item: MediaItem): TmdbMapping.Ref.Direct? {
        resolved[item.id]?.let { return it }
        // Anime-database IDs (Kitsu, MAL, AniList) are translated first.
        val refs = TmdbMapping.reference(item.id, item.kind)?.let(::listOf)
            ?: anime.externalIds(item.id)?.let { TmdbMapping.references(it, item.kind) }.orEmpty()
        return refs.firstNotNullOfOrNull { ref ->
            when (ref) {
                is TmdbMapping.Ref.Direct -> ref
                is TmdbMapping.Ref.External -> {
                    val found = get(key, "find/${ref.id}", mapOf("external_source" to ref.source))
                    TmdbMapping.pickFindResult(json.decodeFromString(FindResponse.serializer(), found), ref.preferMovie)
                }
            }
        }?.also { resolved[item.id] = it }
    }

    private fun fetchArt(key: String, item: MediaItem): TmdbArt? {
        val target = resolve(key, item) ?: return null
        val langs = TmdbMapping.languages(Locale.getDefault().language)
        val images = json.decodeFromString(
            ImagesResponse.serializer(),
            get(key, "${target.type}/${target.id}/images", mapOf("include_image_language" to (langs + "null").joinToString(","))),
        )
        return TmdbArt(
            logo = TmdbMapping.pickLogo(images.logos, langs)?.let { IMAGE_BASE + "w500" + it },
            backdrop = TmdbMapping.pickBackdrop(images.backdrops)?.let { IMAGE_BASE + backdropSize + it },
        )
    }

    private fun get(key: String, path: String, query: Map<String, String>): String {
        val url = "$API/$path".toHttpUrl().newBuilder().apply {
            query.forEach { (k, v) -> addQueryParameter(k, v) }
            if (!TmdbMapping.isBearerToken(key)) addQueryParameter("api_key", key)
        }.build()
        val request = Request.Builder().url(url).apply {
            if (TmdbMapping.isBearerToken(key)) header("Authorization", "Bearer $key")
        }.build()
        http.newCall(request).execute().use { res ->
            if (!res.isSuccessful) throw IOException("TMDB HTTP ${res.code}")
            return res.body.string()
        }
    }

    @Serializable
    data class FindResponse(
        @SerialName("movie_results") val movies: List<IdOnly> = emptyList(),
        @SerialName("tv_results") val tv: List<IdOnly> = emptyList(),
    )

    @Serializable
    data class IdOnly(val id: Int)

    @Serializable
    data class ImagesResponse(
        val logos: List<Image> = emptyList(),
        val backdrops: List<Image> = emptyList(),
    )

    @Serializable
    data class Image(
        @SerialName("file_path") val filePath: String,
        @SerialName("iso_639_1") val language: String? = null,
        @SerialName("vote_average") val voteAverage: Double = 0.0,
    )

    @Serializable
    data class DetailsResponse(
        val tagline: String? = null,
        val overview: String? = null,
        @SerialName("vote_average") val voteAverage: Double = 0.0,
        @SerialName("vote_count") val voteCount: Int = 0,
        val status: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("last_air_date") val lastAirDate: String? = null,
        @SerialName("original_language") val originalLanguage: String? = null,
        val budget: Long = 0,
        val revenue: Long = 0,
        @SerialName("production_companies") val companies: List<Org> = emptyList(),
        val networks: List<Org> = emptyList(),
        @SerialName("production_countries") val countries: List<Country> = emptyList(),
        @SerialName("created_by") val createdBy: List<Credit> = emptyList(),
        @SerialName("number_of_seasons") val seasons: Int? = null,
        @SerialName("number_of_episodes") val episodes: Int? = null,
        val credits: Credits? = null,
        val videos: Videos? = null,
        @SerialName("release_dates") val releaseDates: Results<RegionReleases>? = null,
        @SerialName("content_ratings") val contentRatings: Results<RegionRating>? = null,
        val recommendations: Results<TmdbTitle>? = null,
        @SerialName("belongs_to_collection") val collection: IdOnly? = null,
    )

    @Serializable
    data class TmdbTitle(
        val id: Int,
        val title: String? = null,
        val name: String? = null,
        @SerialName("poster_path") val posterPath: String? = null,
        @SerialName("backdrop_path") val backdropPath: String? = null,
        @SerialName("release_date") val releaseDate: String? = null,
        @SerialName("first_air_date") val firstAirDate: String? = null,
        @SerialName("genre_ids") val genreIds: List<Int> = emptyList(),
        @SerialName("original_language") val originalLanguage: String? = null,
        @SerialName("media_type") val mediaType: String? = null,
    )

    @Serializable
    data class CollectionResponse(val name: String, val parts: List<TmdbTitle> = emptyList())

    @Serializable
    data class ExternalIds(
        @SerialName("imdb_id") val imdb: String? = null,
        @SerialName("tvdb_id") val tvdb: Int? = null,
    )

    @Serializable
    data class Org(val name: String, @SerialName("logo_path") val logoPath: String? = null)

    @Serializable
    data class Country(@SerialName("iso_3166_1") val code: String, val name: String)

    @Serializable
    data class Credit(
        val name: String,
        val character: String? = null,
        val job: String? = null,
        val department: String? = null,
        @SerialName("profile_path") val profilePath: String? = null,
        val order: Int? = null,
    )

    @Serializable
    data class Credits(val cast: List<Credit> = emptyList(), val crew: List<Credit> = emptyList())

    @Serializable
    data class Videos(val results: List<Video> = emptyList())

    @Serializable
    data class Video(
        val key: String,
        val name: String = "",
        val site: String = "",
        val type: String = "",
        val official: Boolean = false,
        @SerialName("published_at") val publishedAt: String? = null,
    )

    @Serializable
    data class Results<T>(val results: List<T> = emptyList())

    @Serializable
    data class RegionReleases(
        @SerialName("iso_3166_1") val region: String,
        @SerialName("release_dates") val dates: List<ReleaseDate> = emptyList(),
    )

    @Serializable
    data class ReleaseDate(val certification: String = "", val type: Int = 0)

    @Serializable
    data class RegionRating(@SerialName("iso_3166_1") val region: String, val rating: String = "")

    private companion object { const val API = "https://api.themoviedb.org/3" }
}

private const val IMAGE_BASE = "https://image.tmdb.org/t/p/"

data class TmdbArt(val logo: String?, val backdrop: String?) {
    val isEmpty: Boolean get() = logo == null && backdrop == null
}

/** Pure TMDB helpers, unit-tested. */
object TmdbMapping {
    sealed interface Ref {
        /** Known TMDB entry ("movie" or "tv"). */
        data class Direct(val type: String, val id: Int) : Ref
        /** Needs a /find lookup by external ID. */
        data class External(val id: String, val source: String, val preferMovie: Boolean) : Ref
    }

    /** IMDb, TMDB and TVDB IDs can be looked up; anime-database IDs (Kitsu, MAL…) cannot. */
    fun reference(id: String, kind: MediaKind): Ref? = when {
        Regex("^tt\\d+$").matches(id) -> Ref.External(id, "imdb_id", preferMovie = kind == MediaKind.MOVIE)
        id.startsWith("tmdb:") -> id.removePrefix("tmdb:").toIntOrNull()
            ?.let { Ref.Direct(if (kind == MediaKind.MOVIE) "movie" else "tv", it) }
        id.startsWith("tvdb:") -> id.removePrefix("tvdb:").takeIf { it.all(Char::isDigit) && it.isNotEmpty() }
            ?.let { Ref.External(it, "tvdb_id", preferMovie = false) }
        else -> null
    }

    /** An anime's IDs elsewhere, best first. */
    fun references(ids: AnimeMapping.ExternalIds, kind: MediaKind): List<Ref> {
        val movie = ids.isMovie ?: (kind == MediaKind.MOVIE)
        return listOfNotNull(
            ids.imdb?.let { Ref.External(it, "imdb_id", movie) },
            ids.tvdb?.let { Ref.External(it.toString(), "tvdb_id", preferMovie = false) },
            ids.tmdb?.let { Ref.Direct(if (movie) "movie" else "tv", it) },
        )
    }

    fun pickFindResult(found: TmdbRepository.FindResponse, preferMovie: Boolean): Ref.Direct? {
        val movie = found.movies.firstOrNull()?.let { Ref.Direct("movie", it.id) }
        val tv = found.tv.firstOrNull()?.let { Ref.Direct("tv", it.id) }
        return if (preferMovie) movie ?: tv else tv ?: movie
    }

    fun languages(deviceLanguage: String): List<String> = listOf(deviceLanguage, "en").distinct()

    /** Text-free backdrops first (they sit behind our own title), then the best rated. */
    fun pickBackdrop(backdrops: List<TmdbRepository.Image>): String? =
        backdrops.maxWithOrNull(compareBy({ it.language == null }, { it.voteAverage }))?.filePath

    /** Best logo: preferred language first, PNG over SVG (Coil can't draw SVG), then highest rated. */
    fun pickLogo(logos: List<TmdbRepository.Image>, languages: List<String>): String? =
        logos.sortedWith(
            compareBy<TmdbRepository.Image> { img ->
                val i = languages.indexOf(img.language)
                if (i >= 0) i else if (img.language == null) languages.size else languages.size + 1
            }
                .thenBy { if (it.filePath.endsWith(".png", ignoreCase = true)) 0 else 1 }
                .thenByDescending { it.voteAverage }
        ).firstOrNull { !it.filePath.endsWith(".svg", ignoreCase = true) }?.filePath

    /** A TMDB search/recommendation entry as a [RelatedTitle]; null without a poster. */
    fun toRelated(t: TmdbRepository.TmdbTitle, defaultMovie: Boolean): RelatedTitle? {
        val isMovie = when (t.mediaType) { "movie" -> true; "tv" -> false; null -> defaultMovie; else -> return null }
        val poster = t.posterPath ?: return null
        val title = (if (isMovie) t.title else t.name) ?: t.title ?: t.name ?: return null
        return RelatedTitle(
            tmdbId = t.id,
            isMovie = isMovie,
            title = title,
            poster = IMAGE_BASE + "w342" + poster,
            backdrop = t.backdropPath?.let { IMAGE_BASE + "w1280" + it },
            year = (t.releaseDate ?: t.firstAirDate)?.take(4)?.takeIf { it.length == 4 },
            anime = ANIMATION_GENRE in t.genreIds && t.originalLanguage == "ja",
        )
    }

    /** A collection's films, released ones in release order, upcoming ones last. */
    fun collectionParts(parts: List<TmdbRepository.TmdbTitle>): List<RelatedTitle> =
        parts.sortedWith(compareBy({ it.releaseDate.isNullOrBlank() }, { it.releaseDate }))
            .mapNotNull { toRelated(it, defaultMovie = true) }.distinctBy { it.tmdbId }

    private const val ANIMATION_GENRE = 16

    /** Turns a TMDB details response into what the details page shows. Pure; unit-tested. */
    fun toExtraInfo(r: TmdbRepository.DetailsResponse, isMovie: Boolean, region: String): ExtraInfo {
        val regions = listOf(region.uppercase(), "US").distinct()
        val certification = if (isMovie) {
            regions.firstNotNullOfOrNull { reg ->
                r.releaseDates?.results?.firstOrNull { it.region == reg }?.dates
                    // Prefer the theatrical rating (type 3), then any other.
                    ?.sortedBy { if (it.type == 3) 0 else 1 }
                    ?.firstOrNull { it.certification.isNotBlank() }?.certification
            }
        } else {
            regions.firstNotNullOfOrNull { reg ->
                r.contentRatings?.results?.firstOrNull { it.region == reg }?.rating?.takeIf { it.isNotBlank() }
            }
        }
        val crew = r.credits?.crew.orEmpty()
        val writers = crew
            .filter { it.department == "Writing" }
            .sortedBy { WRITER_JOBS.indexOf(it.job).let { i -> if (i < 0) WRITER_JOBS.size else i } }
            .map { it.name }.distinct().take(4)
        val trailers = r.videos?.results.orEmpty()
            .filter { it.site == "YouTube" }
            .sortedWith(
                compareBy<TmdbRepository.Video> { VIDEO_TYPES.indexOf(it.type).let { i -> if (i < 0) VIDEO_TYPES.size else i } }
                    .thenBy { if (it.official) 0 else 1 }
            )
            .take(12)
            .map { Trailer(it.key, it.name.ifBlank { it.type }, it.publishedAt?.take(4)) }
        val date = if (isMovie) r.releaseDate else r.firstAirDate
        val facts = buildList {
            r.status?.takeIf { it.isNotBlank() }?.let { add("Status" to it) }
            date?.let(::formatDate)?.let { add((if (isMovie) "Release date" else "First aired") to it) }
            if (!isMovie) r.lastAirDate?.let(::formatDate)?.let { add("Last aired" to it) }
            r.seasons?.takeIf { it > 0 }?.let { add("Seasons" to it.toString()) }
            r.episodes?.takeIf { it > 0 }?.let { add("Episodes" to it.toString()) }
            r.networks.takeIf { it.isNotEmpty() }?.let { add("Network" to it.joinToString { n -> n.name }) }
            r.originalLanguage?.let { code ->
                Locale.forLanguageTag(code).getDisplayLanguage(Locale.getDefault()).ifBlank { code }
            }?.let { add("Original language" to it) }
            r.countries.takeIf { it.isNotEmpty() }?.let { add("Country" to it.joinToString { c -> c.name }) }
            r.budget.takeIf { it > 0 }?.let { add("Budget" to money(it)) }
            r.revenue.takeIf { it > 0 }?.let { add("Revenue" to money(it)) }
        }
        return ExtraInfo(
            similar = r.recommendations?.results.orEmpty().mapNotNull { toRelated(it, isMovie) }.distinctBy { it.tmdbId }.take(20),
            tagline = r.tagline?.takeIf { it.isNotBlank() },
            overview = r.overview?.takeIf { it.isNotBlank() },
            certification = certification,
            tmdbScore = if (r.voteCount >= 10) (r.voteAverage * 10).roundToInt() else null,
            directors = crew.filter { it.job == "Director" }.map { it.name }.distinct(),
            creators = r.createdBy.map { it.name },
            writers = writers,
            cast = r.credits?.cast.orEmpty().sortedBy { it.order ?: Int.MAX_VALUE }.take(20).map {
                Person(it.name, it.character?.takeIf { c -> c.isNotBlank() }, it.profilePath?.let { p -> IMAGE_BASE + "w185" + p })
            }.distinctBy { it.name to it.role },
            companies = (if (isMovie) r.companies else r.networks + r.companies)
                .distinctBy { it.name }
                .take(8)
                .map { Company(it.name, it.logoPath?.let { p -> IMAGE_BASE + "w300" + p }) },
            trailers = trailers,
            facts = facts,
        )
    }

    private val WRITER_JOBS = listOf("Screenplay", "Writer", "Story", "Novel", "Original Story", "Author", "Characters")
    private val VIDEO_TYPES = listOf("Trailer", "Teaser", "Clip", "Featurette", "Behind the Scenes")

    private fun formatDate(iso: String): String? = runCatching {
        LocalDate.parse(iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
    }.getOrNull()

    private fun money(amount: Long): String = "$" + NumberFormat.getIntegerInstance(Locale.US).format(amount)

    /** TMDB v4 read-access tokens are JWTs; v3 keys are 32 hex characters. */
    fun isBearerToken(key: String): Boolean = key.startsWith("eyJ")
}
