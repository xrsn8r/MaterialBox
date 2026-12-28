package app.materialbox.data

import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.data.stremio.StremioCatalogResponse
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import app.materialbox.data.stremio.StremioMetaResponse
import app.materialbox.data.stremio.StremioStreamResponse
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs against real responses captured from Anime Kitsu, Cinemeta and Torrentio. */
class ContentMappingTest {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true; explicitNulls = false; coerceInputValues = true }

    private fun fixture(name: String) = javaClass.classLoader!!.getResource("stremio/$name")!!.readText()
    private fun manifest(name: String) = json.decodeFromString(StremioManifest.serializer(), fixture(name))
    private fun meta(name: String) = json.decodeFromString(StremioMetaResponse.serializer(), fixture(name)).meta!!

    private val anime = MediaItem("kitsu:7442", "anime", MediaKind.ANIME, "Attack on Titan")
    private val series = MediaItem("tt2560140", "series", MediaKind.SERIES, "Attack on Titan")

    @Test
    fun torrentioManifestServesStreamsForKitsuAndImdb() {
        val res = manifest("manifest_torrentio.json").streamResource!!
        assertTrue(res.supportsPrefix("kitsu:7442:1"))
        assertTrue(res.supportsPrefix("tt2560140:1:1"))
        assertFalse(res.supportsPrefix("anilist:16498"))
    }

    @Test
    fun metadataOnlyAddonHasNoStreamResource() {
        assertNull(manifest("manifest_kitsu.json").streamResource)
    }

    @Test
    fun animeSeriesIsOneSeasonWithImdbFallbackIds() {
        val d = ContentMapping.toDetails(anime, meta("meta_kitsu_series.json"))
        assertNull(d.movie)
        assertEquals("series", d.streamType)
        assertEquals(1, d.seasons.size)
        val eps = d.seasons.single().episodes
        assertEquals(25, eps.size)
        assertEquals("kitsu:7442:1", eps.first().videoId)
        assertEquals(1, eps.first().number)
        assertEquals("tt2560140:1:1", eps.first().imdbVideoId)
    }

    @Test
    fun animeMovieBecomesSinglePlayable() {
        val item = MediaItem("kitsu:176", "anime", MediaKind.ANIME, "Spirited Away")
        val d = ContentMapping.toDetails(item, meta("meta_kitsu_movie.json"))
        assertEquals("movie", d.streamType)
        assertEquals("kitsu:176", d.movie!!.videoId)
        assertEquals("tt0245429", d.movie.imdbVideoId)
        assertTrue(d.seasons.isEmpty())
    }

    @Test
    fun cinemetaMovieWithoutVideosUsesMetaId() {
        val item = MediaItem("tt0245429", "movie", MediaKind.MOVIE, "Spirited Away")
        val d = ContentMapping.toDetails(item, meta("meta_cinemeta_movie.json"))
        assertEquals("tt0245429", d.movie!!.videoId)
    }

    @Test
    fun cinemetaSeriesGroupsSeasonsWithSpecialsLast() {
        val d = ContentMapping.toDetails(series, meta("meta_cinemeta_series.json"))
        assertEquals(listOf("Season 1", "Season 2", "Specials"), d.seasons.map { it.label })
        assertEquals(listOf(1, 2, 3), d.seasons[0].episodes.map { it.number })
        assertEquals("tt2560140:2:1", d.seasons[1].episodes.first().videoId)
    }

    @Test
    fun streamIdsPreferOwnIdThenImdb() {
        val torrentio = manifest("manifest_torrentio.json").streamResource!!
        val ep = EpisodeItem("kitsu:7442:1", 1, 1, "Ep 1", imdbVideoId = "tt2560140:1:1")
        assertEquals(listOf("kitsu:7442:1", "tt2560140:1:1"), ContentMapping.streamIdCandidates(torrentio, ep))
        val imdbOnly = StremioManifest.Resource(listOf("movie", "series"), listOf("tt"))
        assertEquals(listOf("tt2560140:1:1"), ContentMapping.streamIdCandidates(imdbOnly, ep))
        assertTrue(ContentMapping.streamIdCandidates(imdbOnly, ep.copy(imdbVideoId = null)).isEmpty())
    }

    @Test
    fun streamTypeFallsBackToAnime() {
        val torrentio = manifest("manifest_torrentio.json").streamResource!!
        assertEquals("series", ContentMapping.resolveStreamType(torrentio, "series"))
        assertEquals("anime", ContentMapping.resolveStreamType(StremioManifest.Resource(listOf("anime"), null), "series"))
    }

    @Test
    fun torrentioStreamsAreTorrentOnlyWithQuality() {
        val streams = json.decodeFromString(StremioStreamResponse.serializer(), fixture("streams_torrentio.json")).streams
        val options = streams.map { ContentMapping.toStreamOption("Torrentio", it) }
        assertTrue(options.isNotEmpty())
        assertTrue(options.all { !it.playable && it.infoHash != null })
        assertTrue(options.any { it.quality != null })
    }

    @Test
    fun sortingPutsPlayableAndHigherQualityFirst() {
        fun opt(label: String, url: String?, q: Int?) =
            StreamOption("A", label, null, url, if (url == null) "hash" else null, emptyMap(), emptyList(), q)
        val sorted = ContentMapping.sortStreams(
            listOf(opt("torrent4k", null, 2160), opt("http720", "https://x/a.mp4", 720), opt("http1080", "https://x/b.mkv", 1080))
        )
        assertEquals(listOf("http1080", "http720", "torrent4k"), sorted.map { it.label })
    }

    @Test
    fun catalogSearchDecodesAndMaps() {
        val metas = json.decodeFromString(StremioCatalogResponse.serializer(), fixture("catalog_cinemeta_search.json")).metas
        val item = ContentMapping.toMediaItem(metas.first())
        assertEquals("Spirited Away", item.title)
        assertEquals(MediaKind.MOVIE, item.kind)
        assertEquals("movie", item.type)
        assertTrue(item.id.startsWith("tt"))
        assertNotNull(item.poster)
    }

    @Test
    fun kindComesFromTypeOrAnimeDatabaseId() {
        assertEquals(MediaKind.ANIME, ContentMapping.kindOf("anime", "tt2560140"))
        assertEquals(MediaKind.ANIME, ContentMapping.kindOf("series", "kitsu:7442"))
        assertEquals(MediaKind.SERIES, ContentMapping.kindOf("series", "tvdb:81797"))
        assertEquals(MediaKind.MOVIE, ContentMapping.kindOf("movie", "tt0245429"))
    }

    // Synthetic: no public addon serves TVDB-keyed anime to capture, so this follows the Stremio meta format.
    @Test
    fun tvdbAnimeKeepsSeasonsAndIsDetectedByGenre() {
        val item = MediaItem("tvdb:81797", "series", MediaKind.SERIES, "One Piece")
        val d = ContentMapping.toDetails(item, meta("meta_tvdb_anime_synthetic.json"))
        assertEquals(MediaKind.ANIME, d.item.kind)
        assertEquals(listOf("Season 1", "Season 2", "Specials"), d.seasons.map { it.label })
        assertEquals(listOf("tvdb:81797:1:1", "tvdb:81797:1:2"), d.seasons[0].episodes.map { it.videoId })
        assertEquals("series", d.streamType)
    }

    @Test
    fun catalogDeclarationsFromRealManifests() {
        val kitsu = manifest("manifest_kitsu.json")
        assertNotNull(kitsu.resource("catalog"))
        assertNotNull(kitsu.metaResource)
        assertEquals(
            listOf("kitsu-anime-trending", "kitsu-anime-airing", "kitsu-anime-popular", "kitsu-anime-rating"),
            kitsu.catalogs.filter { it.browsable }.map { it.id },
        )
        assertEquals(listOf("kitsu-anime-list"), kitsu.catalogs.filter { it.searchable }.map { it.id })

        val cinemeta = manifest("manifest_cinemeta.json")
        // "year" requires a genre and "last-videos" requires IDs, so neither can be a plain row.
        assertEquals(
            listOf("movie/top", "series/top", "movie/imdbRating", "series/imdbRating"),
            cinemeta.catalogs.filter { it.browsable }.map { "${it.type}/${it.id}" },
        )
        assertEquals(listOf("movie/top", "series/top"), cinemeta.catalogs.filter { it.searchable }.map { "${it.type}/${it.id}" })
        assertNull(cinemeta.streamResource)
    }

    @Test
    fun metaResourceTypeAndPrefixChecks() {
        val res = StremioManifest.Resource(listOf("anime", "series"), listOf("tvdb:", "kitsu:"))
        assertTrue(res.supportsType("series"))
        assertFalse(res.supportsType("movie"))
        assertTrue(res.supportsPrefix("tvdb:81797"))
        assertFalse(res.supportsPrefix("tt2560140"))
        assertTrue(StremioManifest.Resource(emptyList(), null).supportsType("anything"))
    }

    @Test
    fun movieWithoutMetaIsStillPlayable() {
        val d = ContentMapping.movieFromItem(MediaItem("tt0245429", "movie", MediaKind.MOVIE, "Spirited Away"))
        assertEquals("tt0245429", d.movie!!.videoId)
        assertEquals("movie", d.streamType)
    }

    @Test
    fun manifestUrlNormalization() {
        assertEquals("https://torrentio.strem.fun/manifest.json", StremioClient.normalizeManifestUrl("stremio://torrentio.strem.fun/manifest.json"))
        assertEquals("https://torrentio.strem.fun/manifest.json", StremioClient.normalizeManifestUrl(" torrentio.strem.fun/ "))
        assertEquals(
            "https://torrentio.strem.fun/realdebrid=KEY/manifest.json",
            StremioClient.normalizeManifestUrl("https://torrentio.strem.fun/realdebrid=KEY")
        )
        assertEquals("https://x.org/cfg", StremioClient.baseUrl("https://x.org/cfg/manifest.json"))
        assertEquals("kitsu:7442:1", StremioClient.encode("kitsu:7442:1"))
        assertEquals("spirited%20away", StremioClient.encode("spirited away"))
    }

    @Test
    fun qualityAndMimeDetection() {
        assertEquals(2160, ContentMapping.parseQuality("Torrentio 4k DV"))
        assertEquals(1080, ContentMapping.parseQuality("Torrentio\n1080p"))
        assertNull(ContentMapping.parseQuality("Torrentio"))
        // Some addons are set to say it in words, or in decorative letters.
        for ((text, q) in listOf("FHD" to 1080, "\uD835\uDC05\uD835\uDC07\uD835\uDC03" to 1080, "Full HD" to 1080, "UHD" to 2160, "QHD" to 1440, "HD" to 720, "SD" to 480, "FHD DTS-HD MA" to 1080, "1080p UHD BluRay" to 1080))
            assertEquals(text, q, ContentMapping.parseQuality(text))
        assertNull(ContentMapping.parseQuality("DTS-HD MA 5.1"))
        assertNull(ContentMapping.parseQuality("TrueHD HDR Shadhd"))
        assertEquals("application/x-mpegURL", ContentMapping.mimeTypeFor("https://x/master.m3u8?t=1"))
        assertEquals("application/dash+xml", ContentMapping.mimeTypeFor("https://x/a.mpd"))
        assertNull(ContentMapping.mimeTypeFor("https://x/a.mkv"))
    }

    @Test
    fun addonExtrasAreReadLeniently() {
        val movie = ContentMapping.toDetails(
            MediaItem("tt0245429", "movie", MediaKind.MOVIE, "Spirited Away"), meta("meta_cinemeta_movie.json"),
        ).extra
        assertEquals(listOf("Hayao Miyazaki"), movie.directors)
        assertEquals(listOf("Miyu Irino", "Rumi Hiiragi", "Mari Natsuki"), movie.cast.map { it.name })
        assertEquals("GAp2_0JJskk", movie.trailers.first().youtubeId)
        assertEquals(movie.trailers.size, movie.trailers.map { it.youtubeId }.distinct().size)

        // Cinemeta series sends "director": null; Kitsu sends no credits at all.
        val show = ContentMapping.toDetails(series, meta("meta_cinemeta_series.json")).extra
        assertTrue(show.directors.isEmpty())
        assertEquals(listOf("Yasuko Kobayashi", "Hiroshi Seko"), show.writers)
        val kitsu = ContentMapping.toDetails(anime, meta("meta_kitsu_series.json")).extra
        assertTrue(kitsu.cast.isEmpty())
        assertEquals(listOf("LHtdKWJdif4"), kitsu.trailers.map { it.youtubeId })
    }
}
