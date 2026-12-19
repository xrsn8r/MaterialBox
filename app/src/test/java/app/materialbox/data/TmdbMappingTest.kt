package app.materialbox.data

import app.materialbox.data.model.MediaKind
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic samples in TMDB's documented response format (no key available to capture real ones).
class TmdbMappingTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }

    @Test
    fun referencesForSupportedIds() {
        assertEquals(TmdbMapping.Ref.External("tt0245429", "imdb_id", true), TmdbMapping.reference("tt0245429", MediaKind.MOVIE))
        assertEquals(TmdbMapping.Ref.External("tt2560140", "imdb_id", false), TmdbMapping.reference("tt2560140", MediaKind.ANIME))
        assertEquals(TmdbMapping.Ref.Direct("movie", 129), TmdbMapping.reference("tmdb:129", MediaKind.MOVIE))
        assertEquals(TmdbMapping.Ref.Direct("tv", 1429), TmdbMapping.reference("tmdb:1429", MediaKind.SERIES))
        assertEquals(TmdbMapping.Ref.External("81797", "tvdb_id", false), TmdbMapping.reference("tvdb:81797", MediaKind.ANIME))
        assertNull(TmdbMapping.reference("kitsu:7442", MediaKind.ANIME))
        assertNull(TmdbMapping.reference("tvdb:abc", MediaKind.SERIES))
    }

    @Test
    fun findPrefersExpectedMediaType() {
        val found = json.decodeFromString(
            TmdbRepository.FindResponse.serializer(),
            """{"movie_results":[{"id":129,"title":"x"}],"tv_results":[{"id":1429,"name":"y"}],"person_results":[]}""",
        )
        assertEquals(TmdbMapping.Ref.Direct("movie", 129), TmdbMapping.pickFindResult(found, preferMovie = true))
        assertEquals(TmdbMapping.Ref.Direct("tv", 1429), TmdbMapping.pickFindResult(found, preferMovie = false))
        val empty = json.decodeFromString(TmdbRepository.FindResponse.serializer(), """{"movie_results":[],"tv_results":[]}""")
        assertNull(TmdbMapping.pickFindResult(empty, true))
    }

    @Test
    fun logoPrefersLanguageThenPngThenRating() {
        val images = json.decodeFromString(
            TmdbRepository.ImagesResponse.serializer(),
            """{"id":1429,"logos":[
                {"file_path":"/ja.png","iso_639_1":"ja","vote_average":9.0,"aspect_ratio":2.5},
                {"file_path":"/en-low.png","iso_639_1":"en","vote_average":3.0},
                {"file_path":"/en-high.svg","iso_639_1":"en","vote_average":8.0},
                {"file_path":"/en-mid.png","iso_639_1":"en","vote_average":5.0},
                {"file_path":"/none.png","iso_639_1":null,"vote_average":9.5}
              ],"backdrops":[{"file_path":"/b.jpg","iso_639_1":null,"vote_average":1.0}],"posters":[]}""",
        )
        assertEquals("/en-mid.png", TmdbMapping.pickLogo(images.logos, listOf("en")))
        assertEquals("/ja.png", TmdbMapping.pickLogo(images.logos, listOf("ja", "en")))
        // Only SVGs: nothing usable.
        assertNull(TmdbMapping.pickLogo(images.logos.filter { it.filePath.endsWith(".svg") }, listOf("en")))
        assertEquals("/none.png", TmdbMapping.pickLogo(images.logos.filter { it.language == null }, listOf("en")))
    }

    @Test
    fun keyTypes() {
        assertTrue(TmdbMapping.isBearerToken("eyJhbGciOiJIUzI1NiJ9.abc.def"))
        assertFalse(TmdbMapping.isBearerToken("0123456789abcdef0123456789abcdef"))
        assertEquals(listOf("en"), TmdbMapping.languages("en"))
        assertEquals(listOf("de", "en"), TmdbMapping.languages("de"))
    }
}
