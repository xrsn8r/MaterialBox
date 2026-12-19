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
        assertEquals("tt0245429", d.movie!!.imdbVideoId)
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
        val imdbOnly = StremioManifest.StreamResource(listOf("movie", "series"), listOf("tt"))
        assertEquals(listOf("tt2560140:1:1"), ContentMapping.streamIdCandidates(imdbOnly, ep))
        assertTrue(ContentMapping.streamIdCandidates(imdbOnly, ep.copy(imdbVideoId = null)).isEmpty())
    }

    @Test
    fun streamTypeFallsBackToAnime() {
        val torrentio = manifest("manifest_torrentio.json").streamResource!!
        assertEquals("series", ContentMapping.resolveStreamType(torrentio, "series"))
        assertEquals("anime", ContentMapping.resolveStreamType(StremioManifest.StreamResource(listOf("anime"), null), "series"))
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
        val item = ContentMapping.toMediaItem(metas.first(), MediaKind.MOVIE)
        assertEquals("Spirited Away", item.title)
        assertTrue(item.id.startsWith("tt"))
        assertNotNull(item.poster)
    }

    @Test
    fun animeItemsUseAnimeMetaType() {
        val metas = json.decodeFromString(StremioCatalogResponse.serializer(), fixture("catalog_cinemeta_search.json")).metas
        assertEquals("anime", ContentMapping.toMediaItem(metas.first(), MediaKind.ANIME).type)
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
        assertEquals("application/x-mpegURL", ContentMapping.mimeTypeFor("https://x/master.m3u8?t=1"))
        assertEquals("application/dash+xml", ContentMapping.mimeTypeFor("https://x/a.mpd"))
        assertNull(ContentMapping.mimeTypeFor("https://x/a.mkv"))
    }
}
