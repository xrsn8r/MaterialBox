package app.materialbox.data

import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.stremio.StremioCatalogDef
import app.materialbox.data.stremio.StremioCatalogDef.Extra
import app.materialbox.data.stremio.StremioClient
import app.materialbox.data.stremio.StremioManifest
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HomeLayoutTest {
    private fun row(title: String, n: Int = 20) =
        HomeRow(title, (1..n).map { MediaItem("$title$it", "series", MediaKind.SERIES, "T$it") })

    @Test fun onlyTheFirstChartIsRanked() {
        val rows = listOf(row("Popular · Short", n = 6), row("New"), row("Stopwatch"), row("Popular · Movie"), row("Top · Series"))
        assertEquals("Popular · Movie", rows.first { it.key == HomeLayout.rankedKey(rows) }.title)
        assertNull(HomeLayout.rankedKey(rows.take(3)))
    }

    @Test fun genresSkipYearsAndSortOrdersAndPutSharedOnesFirst() {
        fun cat(id: String, vararg options: String, required: List<Extra> = emptyList()) =
            StremioCatalogDef("series", id, extra = listOf(Extra("genre", options = options.toList())) + required)
        val manifest = StremioManifest(
            "a", "A", resources = listOf(JsonPrimitive("catalog")),
            catalogs = listOf(cat("1", "None", "Comedy", "Action", "2024"), cat("2", "action", "Top"), cat("3", "Secret", required = listOf(Extra("other", isRequired = true)))),
        )
        val repo = ContentRepository(StremioClient(OkHttpClient()), object : AddonSource { override val addons = flowOf(emptyList<InstalledAddon>()) })
        assertEquals(listOf("Action", "Comedy"), repo.genres(listOf(InstalledAddon("https://x.test/manifest.json", manifest))))
        assertNull(manifest.catalogs[2].genreFilter)
    }
}
