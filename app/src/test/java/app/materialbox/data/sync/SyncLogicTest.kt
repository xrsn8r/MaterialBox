package app.materialbox.data.sync

import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncLogicTest {
    private val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private fun item(id: String) = MediaItem(id = id, type = "series", kind = MediaKind.SERIES, title = id)
    private fun entry(id: String, at: Long) = WatchEntry(item(id), "$id:1:1", "S1 · E1", 1_000, 10_000, at)
    private fun entries(vararg e: WatchEntry) = json.encodeToString(ListSerializer(WatchEntry.serializer()), e.toList())

    private val prefs = mapOf<String, Any?>(
        "watch_history" to entries(entry("a", 100), entry("b", 50)),
        "watched_videos" to setOf("a|a:1:1"),
        "theme_mode" to "DARK",
        "simkl_token" to "secret",
        "addon_urls" to setOf("https://addon/manifest.json"),
    )

    @Test fun profileRecordsCoverLibraryAndProfileSettingsOnly() {
        val ids = SyncCodec.records(prefs, SyncScope.PROFILE, json).keys
        assertEquals(
            setOf(
                SyncCodec.Id("progress", "a"), SyncCodec.Id("progress", "b"), SyncCodec.Id("watched", "a|a:1:1"),
                SyncCodec.Id("setting", "theme_mode"), SyncCodec.Id("setting", "addon_urls"),
            ),
            ids,
        )
        // Addons are per profile now; nothing in this sample is account-wide.
        assertTrue(SyncCodec.records(prefs, SyncScope.ACCOUNT, json).isEmpty())
    }

    @Test fun firstSyncSendsEverythingThenNothing() {
        val current = SyncCodec.records(prefs, SyncScope.PROFILE, json)
        val first = SyncDiff.localChanges(current, emptyMap(), now = 1_000)
        assertEquals(5, first.size)
        // Watch entries keep the time they were watched.
        assertEquals(100L, first.single { it.key == "a" && it.kind == "progress" }.updatedAt)
        val snap = SyncDiff.nextSnapshot(emptyMap(), first, emptyList())
        assertTrue(SyncDiff.localChanges(current, snap, now = 2_000).isEmpty())
    }

    @Test fun removalsBecomeDeletionsNewerThanTheServerCopy() {
        val current = SyncCodec.records(prefs, SyncScope.PROFILE, json)
        val snap = SyncDiff.nextSnapshot(emptyMap(), SyncDiff.localChanges(current, emptyMap(), 5_000), emptyList())
        val after = SyncCodec.records(prefs - "watched_videos", SyncScope.PROFILE, json)
        val changes = SyncDiff.localChanges(after, snap, now = 6_000)
        val del = changes.single()
        assertTrue(del.deleted)
        assertEquals("a|a:1:1", del.key)
        assertTrue(del.updatedAt > snap.getValue(SyncCodec.Id("watched", "a|a:1:1")).updatedAt)
    }

    @Test fun pulledChangesUpdateTheLibrary() {
        val pulled = listOf(
            SyncRecord("progress", "c", json.encodeToJsonElement(WatchEntry.serializer(), entry("c", 500)), 500),
            SyncRecord("progress", "b", null, 600, deleted = true),
            SyncRecord("watched", "c|c:1:1", JsonPrimitive(true), 500),
            SyncRecord("setting", "theme_mode", JsonPrimitive("LIGHT"), 700),
            SyncRecord("setting", "simkl_token", JsonPrimitive("stolen"), 700),
        )
        val out = SyncCodec.apply(prefs, pulled, SyncScope.PROFILE, json) { 0 }
        val history = json.decodeFromString(ListSerializer(WatchEntry.serializer()), out["watch_history"] as String)
        assertEquals(listOf("c", "a"), history.map { it.item.id }) // newest first, b removed
        assertEquals(setOf("a|a:1:1", "c|c:1:1"), out["watched_videos"])
        assertEquals("LIGHT", out["theme_mode"])
        assertTrue("simkl_token" !in out) // never synced
    }

    @Test fun deletedSettingIsRemovedAndWatchlistKeepsNewestFirst() {
        val wl = listOf(
            SyncRecord("watchlist", "x", json.encodeToJsonElement(MediaItem.serializer(), item("x")), 10),
            SyncRecord("watchlist", "y", json.encodeToJsonElement(MediaItem.serializer(), item("y")), 20),
            SyncRecord("setting", "theme_mode", null, 30, deleted = true),
        )
        val order = mapOf("x" to 10L, "y" to 20L)
        val out = SyncCodec.apply(prefs, wl, SyncScope.PROFILE, json) { order[it.key] ?: 0 }
        val list = json.decodeFromString(ListSerializer(MediaItem.serializer()), out["watchlist"] as String)
        assertEquals(listOf("y", "x"), list.map { it.id })
        assertTrue(out.containsKey("theme_mode"))
        assertNull(out["theme_mode"])
    }

    @Test fun serverAddressGetsHttps() {
        assertEquals("https://sync.example.com", SyncManager.normalizeServer(" sync.example.com/ "))
        assertEquals("http://10.0.0.2:8080", SyncManager.normalizeServer("http://10.0.0.2:8080"))
    }
}
