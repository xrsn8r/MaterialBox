package app.materialbox.data.sync

import app.materialbox.data.get
import kotlinx.coroutines.NonCancellable
import app.materialbox.common.attempt
import app.materialbox.data.PrefKey
import app.materialbox.data.PrefStore
import app.materialbox.data.remove
import app.materialbox.data.set
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Sends what changed here since the last time, and takes over what changed elsewhere. One at a time, see [SyncManager.syncNow]. */
internal class SyncExchange(
    private val store: PrefStore, private val files: SyncFiles, private val json: Json, private val codecKey: PrefKey<Long>,
    private val onAddonsChanged: suspend () -> Unit, private val send: suspend (SyncBody) -> SyncReply,
) {
    suspend fun run(scope: SyncScope, remote: String, sinceKey: PrefKey<Long>) {
        val prefs = store.data.first()
        val snapshot = files.snapshot(scope).filterKeys { SyncCodec.knows(it.kind, it.key, scope) }
        val current = SyncCodec.records(prefs, scope, json)
        val outgoing = SyncDiff.localChanges(current, snapshot, System.currentTimeMillis()).filterNot(SyncCodec::isStrayDeletion)
        var since = if ((prefs[codecKey] ?: 0) < SyncCodec.VERSION) 0 else prefs[sinceKey] ?: 0
        val pulled = mutableListOf<SyncRecord>()
        // Send in chunks; keep asking while the server says there's more.
        val chunks = outgoing.chunked(500).ifEmpty { listOf(emptyList()) }
        var index = 0
        while (true) {
            val chunk = chunks.getOrElse(index) { emptyList() }
            val reply = send(SyncBody(remote, since, chunk))
            if (reply.seq < since) {
                // The server started over (its data was reset), so nothing it once agreed on counts any more.
                files.saveSnapshot(scope, emptyMap())
                store.edit { it[sinceKey] = 0L }
                return run(scope, remote, sinceKey)
            }
            pulled += reply.changes.filter { SyncCodec.knows(it.kind, it.key, scope) }
            since = reply.seq
            index++
            if (index >= chunks.size && !reply.more) break
        }
        val nextSnapshot = SyncDiff.nextSnapshot(snapshot, outgoing, pulled)
        // Apply only what came from elsewhere (our own pushes are already on the phone).
        val ours = outgoing.associateBy { SyncCodec.Id(it.kind, it.key) }
        val foreign = pulled.filterNot(SyncCodec::isStrayDeletion).filter { r -> ours[SyncCodec.Id(r.kind, r.key)]?.let { it.updatedAt != r.updatedAt || it.deleted != r.deleted } ?: true }
        var changed = emptySet<String>()
        // Both or neither: applied changes missing from the snapshot would be sent back as our own.
        withContext(NonCancellable) {
            store.edit { p ->
                if (foreign.isNotEmpty()) {
                    // Something changed here while the server was answering is newer: it's sent next time.
                    val now = SyncCodec.records(p, scope, json)
                    val theirs = foreign.filter { r -> SyncCodec.Id(r.kind, r.key).let { now[it] == current[it] } }
                    val updates = SyncCodec.apply(p, theirs, scope, json) { id -> nextSnapshot[id]?.updatedAt ?: 0 }
                    for ((name, value) in updates) setPref(p, name, value)
                    changed = updates.keys
                }
                p[sinceKey] = since
            }
            files.saveSnapshot(scope, nextSnapshot)
        }
        if ("addon_urls" in changed) attempt { onAddonsChanged() }
    }

    private fun setPref(p: MutableMap<String, Any>, name: String, value: Any?) {
        if (value == null) p.remove(name)
        else p[name] = if (value is Set<*>) value.map { it.toString() }.toSet() else value
    }
}
