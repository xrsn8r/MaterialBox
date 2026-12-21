package app.materialbox.data.sync

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.jsonPrimitive

/** What a record looked like when it last matched the server: a hash of its value and its time. */
@Serializable
data class Snap(val hash: Int, val updatedAt: Long)

/**
 * Works out what changed on this device since the last sync, by comparing the current records with
 * a snapshot of what the server last agreed on. Pure, so it's tested without a device.
 */
object SyncDiff {
    fun hash(value: JsonElement): Int = value.toString().hashCode()

    /** Records to send: new or changed entries, and deletions of entries that are gone. */
    fun localChanges(current: Map<SyncCodec.Id, JsonElement>, snapshot: Map<SyncCodec.Id, Snap>, now: Long): List<SyncRecord> {
        val changed = current.mapNotNull { (id, value) ->
            if (snapshot[id]?.hash == hash(value)) return@mapNotNull null
            // Watch entries carry the time they were watched; use it so the newest really wins.
            val at = (value as? JsonObject)?.get("updatedAt")?.jsonPrimitive?.longOrNull?.takeIf { it in 1..now } ?: now
            SyncRecord(id.kind, id.key, value, updatedAt = maxOf(at, (snapshot[id]?.updatedAt ?: 0) + 1))
        }
        val deleted = (snapshot.keys - current.keys).map { id ->
            SyncRecord(id.kind, id.key, null, updatedAt = maxOf(now, snapshot.getValue(id).updatedAt + 1), deleted = true)
        }
        return changed + deleted
    }

    /** The snapshot after [pushed] were sent and [pulled] (the server's final word) applied. */
    fun nextSnapshot(snapshot: Map<SyncCodec.Id, Snap>, pushed: List<SyncRecord>, pulled: List<SyncRecord>): Map<SyncCodec.Id, Snap> {
        val next = snapshot.toMutableMap()
        for (r in pushed + pulled) {
            val id = SyncCodec.Id(r.kind, r.key)
            if (r.deleted || r.value == null) next.remove(id) else next[id] = Snap(hash(r.value), r.updatedAt)
        }
        return next
    }
}
