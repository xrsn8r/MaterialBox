package app.materialbox.data

import app.materialbox.ui.components.trailerHtml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupTest {
    private val values: Map<String, Any> = mapOf(
        "addon_urls" to "[\"https://aio.example/manifest.json\"]",
        "theme_mode" to "DARK",
        "pure_black" to true,
        "hero_hidden_catalogs" to setOf("a|series|top", "b|movie|new"),
        "update_last_check" to 123L,
        "simkl_token" to "secret-token",
        "simkl_refresh_token" to "secret-refresh",
        "tmdb_key" to "tmdb-secret",
        "mdblist_key" to "mdb-secret",
        "downloads" to "[]",
    )

    @Test
    fun roundTripsSettingsWithoutSecrets() {
        val raw = Backup.encode(values, includeKeys = false, exportedAt = 1L)
        assertFalse(raw.contains("secret"))
        val restored = Backup.decode(raw).associate { it.name to it.value }
        assertEquals(setOf("addon_urls", "theme_mode", "pure_black", "hero_hidden_catalogs"), restored.keys)
        assertEquals(true, restored["pure_black"])
        assertEquals(setOf("a|series|top", "b|movie|new"), restored["hero_hidden_catalogs"])
    }

    @Test
    fun apiKeysOnlyWhenAskedAndTokensNever() {
        val restored = Backup.decode(Backup.encode(values, includeKeys = true, exportedAt = 1L)).associate { it.name to it.value }
        assertEquals("tmdb-secret", restored["tmdb_key"])
        assertEquals("mdb-secret", restored["mdblist_key"])
        assertFalse("simkl_token" in restored)
        assertFalse("simkl_refresh_token" in restored)
    }

    @Test
    fun rejectsOtherFiles() {
        assertThrows(IllegalArgumentException::class.java) { Backup.decode("{\"hello\":1}") }
        assertThrows(IllegalArgumentException::class.java) { Backup.decode("not json") }
        // A hand-edited backup can't smuggle in a token.
        val tampered = """{"format":"materialbox-backup","version":1,"prefs":{"simkl_token":{"t":"s","v":"x"},"theme_mode":{"t":"s","v":"LIGHT"}}}"""
        assertEquals(listOf("theme_mode"), Backup.decode(tampered).map { it.name })
    }

    @Test
    fun trailerPageOnlyEmbedsASafeVideoId() {
        val html = trailerHtml("Way9Dexny3w'</script><script>alert(1)")
        assertTrue(html.contains("videoId:'Way9Dexny3wscriptscriptalert1'"))
        assertTrue(html.contains("function fit()"))
        assertFalse(html.contains("alert(1)"))
    }
}
