package app.materialbox.data.sync

import app.materialbox.data.decodeListSafely
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.MediaItem
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

/** One synced value, as the server stores it (see server/README.md). */
@Serializable
data class SyncRecord(
    val kind: String,
    val key: String,
    val value: JsonElement? = null,
    val updatedAt: Long,
    val deleted: Boolean = false,
)

/** Where a record lives on the server: the signed-in profile, or shared by the whole account. */
enum class SyncScope { PROFILE, ACCOUNT }

/**
 * Converts between the app's stored preferences (name → String / Boolean / Set<String>) and sync
 * records. Pure, so it can be tested without a device:
 * - the library (progress, history, watched episodes, watchlist, hidden) syncs per profile, one
 *   record per entry, so two devices changing different entries never clash;
 * - chosen settings sync as one record each (per profile, or account-wide for addons and keys).
 * Device-only state (sign-ins, downloads, update checks) never syncs.
 */
object SyncCodec {
    const val PROGRESS = "progress"
    const val LOG = "log"
    const val WATCHED = "watched"
    const val WATCHLIST = "watchlist"
    const val HIDDEN = "hidden"
    const val SETTING = "setting"

    const val HISTORY_PREF = "watch_history"
    const val LOG_PREF = "watch_log"
    const val WATCHED_PREF = "watched_videos"
    const val WATCHLIST_PREF = "watchlist"
    const val HIDDEN_PREF = "continue_hidden"

    private const val MAX_PROGRESS = 100
    private const val MAX_LOG = 500

    enum class Type { STRING, BOOLEAN, STRING_SET }

    /** Settings that follow the profile: its addons, and how it looks and plays. */
    val profileSettings: Map<String, Type> = mapOf(
        "addon_urls" to Type.STRING_SET,
        "theme_mode" to Type.STRING,
        "pure_black" to Type.BOOLEAN,
        "autoplay_next" to Type.BOOLEAN,
        "skip_mode" to Type.STRING,
        "hero_trailers" to Type.BOOLEAN,
        "ambient_mode" to Type.BOOLEAN,
        "subtitle_style" to Type.STRING,
        "player_anime" to Type.STRING,
        "player_movie" to Type.STRING,
        "player_series" to Type.STRING,
        "home_row_order" to Type.STRING,
        "home_rows_hidden" to Type.STRING_SET,
        "hero_hidden_catalogs" to Type.STRING_SET,
        "show_tracks" to Type.STRING,
        "default_languages" to Type.STRING,
        "recent_searches" to Type.STRING,
        "stream_prefs" to Type.STRING,
        "stream_habit" to Type.STRING,
        "ask_resume" to Type.BOOLEAN,
        "ai_suggestions" to Type.STRING,
        "ai_on_home" to Type.BOOLEAN,
        "ai_auto_refresh" to Type.BOOLEAN,
    )

    /** Settings shared by every profile: service keys and the mpv config. */
    val accountSettings: Map<String, Type> = mapOf(
        "tmdb_key" to Type.STRING,
        "tmdb_logos" to Type.BOOLEAN,
        "mdblist_key" to Type.STRING,
        "anime_skip_client_id" to Type.STRING,
        "mpv_config" to Type.STRING,
        "openrouter_key" to Type.STRING,
        "openrouter_model" to Type.STRING,
    )

    /** Raise when a setting is added above: devices then fetch everything once, to get what they skipped before. */
    const val VERSION = 2L

    /**
     * Settings added after 1.15.0. Versions up to then delete settings they don't know from the
     * server, so a deletion of one of these is never sent or believed (removing a key stores a blank).
     */
    private val kept = setOf("openrouter_key", "openrouter_model", "ai_suggestions", "ai_on_home", "ai_auto_refresh")
    fun isStrayDeletion(r: SyncRecord) = r.deleted && r.kind == SETTING && r.key in kept

    /** Whether this version understands a record. Others must stay out of the snapshot, or they'd look deleted here. */
    fun knows(kind: String, key: String, scope: SyncScope) = when (kind) {
        SETTING -> key in settings(scope)
        else -> scope == SyncScope.PROFILE && kind in setOf(PROGRESS, LOG, WATCHED, WATCHLIST, HIDDEN)
    }

    fun settings(scope: SyncScope) = if (scope == SyncScope.PROFILE) profileSettings else accountSettings

    /** Every preference a scope owns (cleared when switching profile). */
    fun ownedPrefs(scope: SyncScope): Set<String> =
        settings(scope).keys + if (scope == SyncScope.PROFILE) setOf(HISTORY_PREF, LOG_PREF, WATCHED_PREF, WATCHLIST_PREF, HIDDEN_PREF) else emptySet()

    data class Id(val kind: String, val key: String)

    /** The records the current preferences amount to, with each value's JSON. */
    fun records(prefs: Map<String, Any?>, scope: SyncScope, json: Json): Map<Id, JsonElement> = buildMap {
        for ((name, type) in settings(scope)) {
            val v = prefs[name] ?: continue
            put(Id(SETTING, name), encodeSetting(v, type) ?: continue)
        }
        if (scope != SyncScope.PROFILE) return@buildMap
        decodeEntries(prefs[HISTORY_PREF], json).forEach { put(Id(PROGRESS, it.item.id), json.encodeToJsonElement(WatchEntry.serializer(), it)) }
        decodeEntries(prefs[LOG_PREF], json).forEach { put(Id(LOG, "${it.item.id}|${it.videoId}"), json.encodeToJsonElement(WatchEntry.serializer(), it)) }
        (prefs[WATCHED_PREF] as? Set<*>)?.forEach { put(Id(WATCHED, it.toString()), JsonPrimitive(true)) }
        decodeItems(prefs[WATCHLIST_PREF], json).forEach { put(Id(WATCHLIST, it.id), json.encodeToJsonElement(MediaItem.serializer(), it)) }
        (prefs[HIDDEN_PREF] as? Set<*>)?.forEach { put(Id(HIDDEN, it.toString()), JsonPrimitive(true)) }
    }

    /**
     * Applies changes from the server to [prefs]; returns the preferences to write (null = remove).
     * [order] gives each watchlist entry's time, so the list keeps newest-first across devices.
     */
    fun apply(
        prefs: Map<String, Any?>,
        changes: List<SyncRecord>,
        scope: SyncScope,
        json: Json,
        order: (Id) -> Long,
    ): Map<String, Any?> {
        val out = LinkedHashMap<String, Any?>()
        val settings = settings(scope)
        for (c in changes.filter { it.kind == SETTING }) {
            val type = settings[c.key] ?: continue
            out[c.key] = if (c.deleted) null else c.value?.let { decodeSetting(it, type) }
        }
        if (scope != SyncScope.PROFILE) return out

        fun <T> merge(kind: String, current: List<T>, keyOf: (T) -> String, decode: (JsonElement) -> T?): List<T>? {
            val mine = changes.filter { it.kind == kind }
            if (mine.isEmpty()) return null
            val map = LinkedHashMap<String, T>().apply { current.forEach { put(keyOf(it), it) } }
            for (c in mine) {
                if (c.deleted) map.remove(c.key) else c.value?.let(decode)?.let { map[c.key] = it }
            }
            return map.values.toList()
        }

        merge(PROGRESS, decodeEntries(prefs[HISTORY_PREF], json), { it.item.id }) { runCatching { json.decodeFromJsonElement(WatchEntry.serializer(), it) }.getOrNull() }
            ?.let { list -> out[HISTORY_PREF] = json.encodeToString(ListSerializer(WatchEntry.serializer()), list.sortedByDescending { it.updatedAt }.take(MAX_PROGRESS)) }
        merge(LOG, decodeEntries(prefs[LOG_PREF], json), { "${it.item.id}|${it.videoId}" }) { runCatching { json.decodeFromJsonElement(WatchEntry.serializer(), it) }.getOrNull() }
            ?.let { list -> out[LOG_PREF] = json.encodeToString(ListSerializer(WatchEntry.serializer()), list.sortedByDescending { it.updatedAt }.take(MAX_LOG)) }
        merge(WATCHLIST, decodeItems(prefs[WATCHLIST_PREF], json), { it.id }) { runCatching { json.decodeFromJsonElement(MediaItem.serializer(), it) }.getOrNull() }
            ?.let { list -> out[WATCHLIST_PREF] = json.encodeToString(ListSerializer(MediaItem.serializer()), list.sortedByDescending { order(Id(WATCHLIST, it.id)) }) }
        mergeSet(prefs[WATCHED_PREF], changes.filter { it.kind == WATCHED })?.let { out[WATCHED_PREF] = it }
        mergeSet(prefs[HIDDEN_PREF], changes.filter { it.kind == HIDDEN })?.let { out[HIDDEN_PREF] = it }
        return out
    }

    private fun mergeSet(current: Any?, changes: List<SyncRecord>): Set<String>? {
        if (changes.isEmpty()) return null
        val set = (current as? Set<*>)?.map { it.toString() }.orEmpty().toMutableSet()
        for (c in changes) if (c.deleted) set -= c.key else set += c.key
        return set
    }

    private fun encodeSetting(v: Any, type: Type): JsonElement? = when (type) {
        Type.STRING -> (v as? String)?.let(::JsonPrimitive)
        Type.BOOLEAN -> (v as? Boolean)?.let(::JsonPrimitive)
        Type.STRING_SET -> (v as? Set<*>)?.map { JsonPrimitive(it.toString()) }?.sortedBy { it.content }?.let(::JsonArray)
    }

    private fun decodeSetting(v: JsonElement, type: Type): Any? = runCatching {
        when (type) {
            Type.STRING -> v.jsonPrimitive.contentOrNull
            Type.BOOLEAN -> v.jsonPrimitive.booleanOrNull
            Type.STRING_SET -> v.jsonArray.mapNotNull { it.jsonPrimitive.contentOrNull }.toSet()
        }
    }.getOrNull()

    private fun decodeEntries(raw: Any?, json: Json): List<WatchEntry> =
        json.decodeListSafely(WatchEntry.serializer(), raw as? String)

    private fun decodeItems(raw: Any?, json: Json): List<MediaItem> =
        json.decodeListSafely(MediaItem.serializer(), raw as? String)
}
