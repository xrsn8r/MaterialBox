package app.materialbox.data.sync

import app.materialbox.data.writeAtomically
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import java.io.File

/** What sync keeps in the app's private files. */
internal class SyncFiles(private val dir: File, private val json: Json) {
    /** A profile that isn't in use on this device: its library and settings as they were left, sent or not. */
    @Serializable
    class Parked(val prefs: Map<String, JsonElement>, val snapshot: Map<String, Snap>, val since: Long, val codec: Long)

    // --- Snapshots: what the server last agreed on, per scope ---

    private val snapshots = MapSerializer(String.serializer(), Snap.serializer())

    fun snapshot(scope: SyncScope): Map<SyncCodec.Id, Snap> = read(file(scope))?.let {
        runCatching { json.decodeFromString(snapshots, it) }.getOrNull()
    }.orEmpty().toIds()

    fun saveSnapshot(scope: SyncScope, snapshot: Map<SyncCodec.Id, Snap>) = write(file(scope), json.encodeToString(snapshots, snapshot.toNames()))

    // --- Parked profiles ---

    fun park(profile: String, prefs: Map<String, Any>, since: Long, codec: Long) = write(
        file(profile),
        json.encodeToString(Parked.serializer(), Parked(prefs.mapNotNull { (k, v) -> encode(v)?.let { k to it } }.toMap(), snapshot(SyncScope.PROFILE).toNames(), since, codec)),
    )

    fun parked(profile: String): Parked? = read(file(profile))?.let { runCatching { json.decodeFromString(Parked.serializer(), it) }.getOrNull() }

    fun forget(profile: String) { file(profile).delete() }

    fun prefs(parked: Parked): Map<String, Any> = parked.prefs.mapNotNull { (k, v) -> decode(v)?.let { k to it } }.toMap()
    fun snapshot(parked: Parked): Map<SyncCodec.Id, Snap> = parked.snapshot.toIds()

    fun clear() { dir.deleteRecursively() }

    private fun encode(v: Any): JsonElement? = when (v) {
        is String -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Set<*> -> JsonArray(v.map { JsonPrimitive(it.toString()) })
        else -> null
    }

    private fun decode(v: JsonElement): Any? = when (v) {
        is JsonArray -> v.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        is JsonPrimitive -> if (v.isString) v.content else v.booleanOrNull ?: v.longOrNull
        else -> null
    }

    private fun Map<SyncCodec.Id, Snap>.toNames() = mapKeys { (id, _) -> id.kind + SEP + id.key }
    private fun Map<String, Snap>.toIds() = mapKeys { (k, _) -> SyncCodec.Id(k.substringBefore(SEP), k.substringAfter(SEP)) }

    private fun file(scope: SyncScope) = File(dir, "${scope.name.lowercase()}.json")
    private fun file(profile: String) = File(dir, "parked-${profile.filter { it.isLetterOrDigit() || it == '-' }}.json")

    private fun read(file: File): String? = runCatching { file.readText() }.getOrNull()

    private fun write(file: File, text: String) {
        dir.mkdirs()
        file.writeAtomically(text)
    }

    private companion object { const val SEP = "\u0001" }
}
