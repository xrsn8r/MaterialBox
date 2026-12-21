package app.materialbox.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray

/**
 * Decodes a saved JSON list one entry at a time, skipping only entries that can't be read (say,
 * written by a newer or older version), so one bad entry never empties the whole list, and the
 * next save doesn't overwrite everything else with it.
 */
fun <T> Json.decodeListSafely(element: KSerializer<T>, raw: String?): List<T> {
    if (raw.isNullOrBlank()) return emptyList()
    val array = runCatching { parseToJsonElement(raw) as? JsonArray }.getOrNull() ?: return emptyList()
    return array.mapNotNull { runCatching { decodeFromJsonElement(element, it) }.getOrNull() }
}
