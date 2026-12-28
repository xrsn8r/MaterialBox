package app.materialbox.ui

import app.materialbox.data.model.HomeRow
import app.materialbox.data.QualityDial
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import app.materialbox.ui.components.deckOf
import app.materialbox.ui.screens.SearchFilters
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhonePagesTest {
    private fun item(id: String, title: String = id, genres: List<String> = emptyList()) =
        MediaItem(id = id, type = "series", kind = MediaKind.SERIES, title = title, poster = "https://x.test/$id.jpg", genres = genres)

    private fun file(label: String, detail: String, addon: String = "A", url: String? = "https://x.test/$label") =
        StreamOption(addon, label, detail, url, if (url == null) "hash" else null, emptyMap(), emptyList(), null)

    @Test fun theDialHasOneStepPerQualityLowestFirst() {
        val steps = QualityDial.of(
            listOf(
                file("4K Remux", "2160p Remux HEVC 60 GB"), file("4K", "2160p WEB-DL HEVC 8 GB"), file("FHD", "1080p WEB-DL 3 GB"), file("FHD 2", "1080p BluRay 5 GB"),
                file("HD", "720p 1 GB"), file("Torrent", "480p", url = null), file("On this phone", "1080p", addon = "Downloaded"),
            ),
        )
        assertEquals(listOf("Offline", "Data", "Good", "Best", "Remux"), steps.map { it.word })
        assertEquals("Files that can't play don't count", 2, steps.first { it.word == "Good" }.count)
        assertEquals("FHD", steps.first { it.word == "Good" }.pick.label)
        assertEquals(3, QualityDial.indexOf(steps, steps[3].pick))
        assertEquals("Nothing chosen yet: the best there is", 4, QualityDial.indexOf(steps, null))
    }

    @Test fun whatYoureWatchingComesFirstAndOnlyOnce() {
        val watching = listOf(WatchEntry(item("b"), "b:1:1", "S1 · E1", 10, 100, 0))
        val deck = deckOf(watching, listOf(item("a"), item("b"), item("c")))
        assertEquals(listOf("b", "a", "c"), deck.map { it.item.id })
        assertEquals(listOf(true, false, false), deck.map { it.entry != null })
    }

    @Test fun theBestMatchIsTheExactName() {
        val rows = listOf(HomeRow("Popular", listOf(item("1", "The Harbour Road"), item("2", "Harbour Lights"), item("3", "Harbour"))))
        assertEquals("3", SearchFilters.best(rows, " harbour ")?.id)
        assertEquals("2", SearchFilters.best(rows, "harbour l")?.id)
        assertEquals("1", SearchFilters.best(rows, "road")?.id)
        assertNull(SearchFilters.best(emptyList(), "x"))
    }

    @Test fun eachGenreGetsItsOwnPosterWhileThereAreEnough() {
        val posters = SearchFilters.genrePosters(listOf(item("1", genres = listOf("Drama", "Mystery")), item("2", genres = listOf("Mystery"))))
        assertEquals("https://x.test/1.jpg", posters["Drama"])
        assertEquals("https://x.test/2.jpg", posters["Mystery"])
    }
}
