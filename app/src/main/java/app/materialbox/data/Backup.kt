package app.materialbox.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.float
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import kotlinx.serialization.json.put
import app.materialbox.data.ai.SuggestionsRepository
import app.materialbox.data.sync.SyncManager

/**
 * One-file backup of addons, settings and library (watchlist, history, watched episodes,
 * remembered tracks). Simkl sign-in tokens are never included; API keys only when asked.
 */
object Backup {
    private const val FORMAT = "materialbox-backup"
    private val json = Json { prettyPrint = true }

    /** Never exported: sign-in tokens, device-only state. */
    private val NEVER = setOf("simkl_token", "simkl_refresh_token", "update_last_check", "whats_new_seen", "biometric_unlock", "downloads") +
        SyncManager.PRIVATE_PREFS
    /** Exported only with "Include API keys". */
    private val KEYS = setOf("tmdb_key", "mdblist_key", "simkl_client_id", "anime_skip_client_id", SuggestionsRepository.KEY_PREF)

    fun included(name: String, includeKeys: Boolean) = name !in NEVER && (includeKeys || name !in KEYS)

    data class Entry(val name: String, val value: Any)

    /** Pure: values by key name → backup JSON. */
    fun encode(values: Map<String, Any>, includeKeys: Boolean, exportedAt: Long): String {
        val prefs = buildJsonObject {
            for ((name, value) in values.toSortedMap()) {
                if (!included(name, includeKeys)) continue
                val (type, v) = when (value) {
                    is String -> "s" to JsonPrimitive(value)
                    is Boolean -> "b" to JsonPrimitive(value)
                    is Int -> "i" to JsonPrimitive(value)
                    is Long -> "l" to JsonPrimitive(value)
                    is Float -> "f" to JsonPrimitive(value)
                    is Double -> "d" to JsonPrimitive(value)
                    is Set<*> -> "ss" to JsonArray(value.map { JsonPrimitive(it.toString()) })
                    else -> continue
                }
                put(name, buildJsonObject { put("t", type); put("v", v) })
            }
        }
        return json.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("format", FORMAT)
            put("version", 1)
            put("exportedAt", exportedAt)
            put("prefs", prefs)
        })
    }

    /** Pure: backup JSON → entries to restore. Throws [IllegalArgumentException] if it isn't a backup. */
    fun decode(raw: String): List<Entry> {
        val root = runCatching { Json.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: throw IllegalArgumentException("This file isn't a MaterialBox backup.")
        if ((root["format"] as? JsonPrimitive)?.content != FORMAT) throw IllegalArgumentException("This file isn't a MaterialBox backup.")
        val prefs = root["prefs"]?.jsonObject ?: return emptyList()
        return prefs.mapNotNull { (name, el) ->
            if (name in NEVER) return@mapNotNull null
            runCatching {
                val obj = el.jsonObject
                val v = obj["v"]!!
                val value: Any = when (obj["t"]!!.jsonPrimitive.content) {
                    "s" -> v.jsonPrimitive.content
                    "b" -> v.jsonPrimitive.boolean
                    "i" -> v.jsonPrimitive.int
                    "l" -> v.jsonPrimitive.long
                    "f" -> v.jsonPrimitive.float
                    "d" -> v.jsonPrimitive.double
                    "ss" -> v.jsonArray.map { it.jsonPrimitive.content }.toSet()
                    else -> return@mapNotNull null
                }
                Entry(name, value)
            }.getOrNull()
        }
    }

    suspend fun export(context: Context, includeKeys: Boolean): String {
        val values = context.dataStore.data.first().asMap().mapKeys { it.key.name }
        return encode(values, includeKeys, System.currentTimeMillis())
    }

    /** Restores entries over the current settings (anything not in the backup is kept). Returns the count. */
    suspend fun restore(context: Context, raw: String): Int {
        val entries = decode(raw)
        context.dataStore.edit { prefs ->
            for (e in entries) {
                @Suppress("UNCHECKED_CAST")
                when (val v = e.value) {
                    is String -> prefs[stringPreferencesKey(e.name)] = v
                    is Boolean -> prefs[booleanPreferencesKey(e.name)] = v
                    is Int -> prefs[intPreferencesKey(e.name)] = v
                    is Long -> prefs[longPreferencesKey(e.name)] = v
                    is Float -> prefs[floatPreferencesKey(e.name)] = v
                    is Double -> prefs[doublePreferencesKey(e.name)] = v
                    is Set<*> -> prefs[stringSetPreferencesKey(e.name)] = v as Set<String>
                }
            }
        }
        return entries.size
    }
}
