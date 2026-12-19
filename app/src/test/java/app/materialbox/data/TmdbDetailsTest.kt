package app.materialbox.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// Synthetic sample in TMDB's documented details format (append_to_response=credits,videos,release_dates).
class TmdbDetailsTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val response = json.decodeFromString(
        TmdbRepository.DetailsResponse.serializer(),
        javaClass.classLoader!!.getResource("tmdb_movie_details_synthetic.json")!!.readText(),
    )

    @Test
    fun mapsCreditsScoreAndCertification() {
        val info = TmdbMapping.toExtraInfo(response, isMovie = true, region = "US")
        assertEquals("A synthetic tagline.", info.tagline)
        assertEquals(83, info.tmdbScore)
        assertEquals("R", info.certification)
        assertEquals(listOf("Dir One"), info.directors)
        // Screenplay before Story; duplicates removed.
        assertEquals(listOf("Screen Writer", "Story Person"), info.writers)
        // Billing order, with photo URLs only when TMDB has one.
        assertEquals(listOf("First Actor", "Second Actor"), info.cast.map { it.name })
        assertNull(info.cast[0].photo)
        assertEquals("https://image.tmdb.org/t/p/w185/b.jpg", info.cast[1].photo)
        assertEquals(listOf("Studio A", "Studio B"), info.companies.map { it.name })
        assertNull(info.companies[1].logo)
    }

    @Test
    fun certificationFollowsRegionThenUs() {
        assertEquals("PG12", TmdbMapping.toExtraInfo(response, isMovie = true, region = "JP").certification)
        assertEquals("R", TmdbMapping.toExtraInfo(response, isMovie = true, region = "DE").certification)
    }

    @Test
    fun trailersAreYouTubeOnlyTrailersFirst() {
        val info = TmdbMapping.toExtraInfo(response, isMovie = true, region = "US")
        assertEquals(listOf("tr1", "tz1", "clip1"), info.trailers.map { it.youtubeId })
        assertEquals("2025", info.trailers[0].year)
    }

    @Test
    fun factsSkipZeroValues() {
        val facts = TmdbMapping.toExtraInfo(response, isMovie = true, region = "US").facts.toMap()
        assertEquals("Released", facts["Status"])
        assertEquals("$20,000,000", facts["Budget"])
        assertTrue("Revenue" !in facts)
        assertTrue("Release date" in facts)
        assertEquals("Japan", facts["Country"])
    }
}
