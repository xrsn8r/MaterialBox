package app.materialbox.desktop

import app.materialbox.data.PrefStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import java.io.File

/**
 * Preferences in one JSON file (String, Boolean, Long, Set<String>), written atomically after every
 * edit. Strings are stored tagged so a numeric-looking string never comes back as a number.
 */
class JsonPrefStore(private val file: File) : PrefStore {
    private val state = MutableStateFlow(load())
    private val lock = Mutex()
    override val data: Flow<Map<String, Any>> get() = state
    val current: StateFlow<Map<String, Any>> get() = state

    override suspend fun edit(block: (MutableMap<String, Any>) -> Unit) = lock.withLock {
        val next = state.value.toMutableMap().also(block).toMap()
        if (next != state.value) {
            save(next)
            state.value = next
        }
    }

    private fun load(): Map<String, Any> {
        val raw = runCatching { file.readText() }.getOrNull() ?: return emptyMap()
        val obj = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return emptyMap()
        return obj.mapNotNull { (k, v) -> decode(v)?.let { k to it } }.toMap()
    }

    private fun save(map: Map<String, Any>) {
        file.parentFile?.mkdirs()
        val obj = JsonObject(map.mapValues { (_, v) -> encode(v) })
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(obj.toString())
        if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
    }

    private fun encode(v: Any): JsonElement = when (v) {
        is String -> JsonObject(mapOf("s" to JsonPrimitive(v)))
        is Boolean -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v.toLong())
        is Set<*> -> JsonArray(v.map { JsonPrimitive(it.toString()) })
        else -> JsonObject(mapOf("s" to JsonPrimitive(v.toString())))
    }

    private fun decode(e: JsonElement): Any? = when (e) {
        is JsonObject -> (e["s"] as? JsonPrimitive)?.contentOrNull
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.toSet()
        is JsonPrimitive -> e.booleanOrNull ?: e.longOrNull
    }
}
