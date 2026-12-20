package app.materialbox.data

import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.ui.screens.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DiscoveryTest {

    @Test
    fun parsesMdbListRatingsInDisplayOrder() {
        val raw = """
            {"title":"Dune: Part Two","ratings":[
              {"source":"imdb","value":8.5,"score":85,"votes":600000},
              {"source":"metacritic","value":79,"score":79},
              {"source":"trakt","value":86,"score":86},
              {"source":"tomatoes","value":92,"score":92},
              {"source":"popcorn","value":95,"score":95},
              {"source":"letterboxd","value":4.4,"score":88},
              {"source":"tmdb","value":82,"score":82},
              {"source":"rogerebert","value":null,"score":null},
              {"source":"myanimelist","value":null}
            ]}
        """.trimIndent()
        val r = MdbListParser.parse(raw)
        assertEquals(listOf("IMDb", "RT", "RT Audience", "Metacritic", "Letterboxd", "Trakt"), r.map { it.source })
        assertEquals(listOf("8.5", "92%", "95%", "79", "4.4", "86%"), r.map { it.value })
    }

    @Test
    fun mdbListHandlesErrorsAndIds() {
        assertTrue(MdbListParser.parse("""{"error":"Invalid API key"}""").isEmpty())
        assertTrue(MdbListParser.parse("not json").isEmpty())
        assertEquals("imdb" to "tt1160419", MdbListParser.lookup("tt1160419"))
        assertEquals("tvdb" to "81797", MdbListParser.lookup("tvdb:81797"))
        assertNull(MdbListParser.lookup("kitsu:7442"))
    }

    private fun item(id: String, kind: MediaKind, vararg genres: String) =
        MediaItem(id = id, type = "x", kind = kind, title = id, genres = genres.toList())

    @Test
    fun searchFiltersByTypeAndGenre() {
        val rows = listOf(
            HomeRow("Movies", listOf(item("m1", MediaKind.MOVIE, "Action", "Drama"), item("m2", MediaKind.MOVIE, "Comedy"))),
            HomeRow("Anime", listOf(item("a1", MediaKind.ANIME, "Action", "Fantasy"))),
        )
        assertEquals(listOf("Action", "Comedy", "Drama", "Fantasy"), SearchFilters.genres(rows.flatMap { it.items }, null))
        assertEquals(listOf("Action", "Fantasy"), SearchFilters.genres(rows.flatMap { it.items }, MediaKind.ANIME))
        assertEquals(listOf("Anime"), SearchFilters.apply(rows, MediaKind.ANIME, null).map { it.title })
        val action = SearchFilters.apply(rows, null, "Action")
        assertEquals(listOf("m1", "a1"), action.flatMap { it.items }.map { it.id })
        assertTrue(SearchFilters.apply(rows, MediaKind.SERIES, null).isEmpty())
    }

    @Test
    fun mapsTmdbRecommendationsAndCollections() {
        val anime = TmdbRepository.TmdbTitle(
            id = 209867, name = "Frieren", posterPath = "/p.jpg", firstAirDate = "2023-09-29",
            genreIds = listOf(16, 10765), originalLanguage = "ja", mediaType = "tv",
        )
        val r = TmdbMapping.toRelated(anime, defaultMovie = true)!!
        assertEquals(false, r.isMovie)
        assertTrue(r.anime)
        assertEquals("2023", r.year)
        assertEquals(MediaKind.ANIME, r.preview().kind)
        assertNull(TmdbMapping.toRelated(anime.copy(posterPath = null), defaultMovie = true))
        assertNull(TmdbMapping.toRelated(anime.copy(mediaType = "person"), defaultMovie = true))

        val parts = listOf(
            TmdbRepository.TmdbTitle(id = 3, title = "Dune: Part Three", posterPath = "/c.jpg", releaseDate = ""),
            TmdbRepository.TmdbTitle(id = 2, title = "Dune: Part Two", posterPath = "/b.jpg", releaseDate = "2024-02-27"),
            TmdbRepository.TmdbTitle(id = 1, title = "Dune", posterPath = "/a.jpg", releaseDate = "2021-09-15"),
        )
        assertEquals(listOf(1, 2, 3), TmdbMapping.collectionParts(parts).map { it.tmdbId })
    }
}
