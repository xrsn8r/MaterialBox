package app.materialbox.data

import app.materialbox.data.model.MediaItem
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** What's been watched and saved: progress, history, watched marks and the watchlist. */
class LibraryRepository(private val store: PrefStore, private val json: Json) {
    private val historyKey = stringKey("watch_history")
    private val logKey = stringKey("watch_log")
    private val watchedKey = stringSetKey("watched_videos")
    private val watchlistKey = stringKey("watchlist")
    private val hiddenKey = stringSetKey("continue_hidden")

    private val entries = ListSerializer(WatchEntry.serializer())
    private val items = ListSerializer(MediaItem.serializer())

    private fun decode(raw: String?) = json.decodeListSafely(WatchEntry.serializer(), raw)
    private fun decodeItems(raw: String?) = json.decodeListSafely(MediaItem.serializer(), raw)

    /** Continue watching: one entry per title in progress, most recent first. */
    val history: Flow<List<WatchEntry>> = store.value(historyKey).map(::decode)

    /**
     * Everything watched, newest first: one entry per episode (or film), finished ones included,
     * unlike [history], which only keeps what's in progress. Shown as Library → History.
     */
    val log: Flow<List<WatchEntry>> = store.value(logKey).map(::decode)

    /** Watched videos as "itemId|videoId". */
    val watched: Flow<Set<String>> = store.value(watchedKey).map { it.orEmpty() }

    /** Titles saved for later, newest first. */
    val watchlist: Flow<List<MediaItem>> = store.value(watchlistKey).map(::decodeItems)

    /** Titles removed from Continue watching. */
    val continueHidden: Flow<Set<String>> = store.value(hiddenKey).map { it.orEmpty() }

    /** Everything you've watched or saved for later, as it was then. */
    suspend fun known(): List<MediaItem> = watchlist.first() + history.first().map { it.item } + log.first().map { it.item }

    /**
     * Saves progress. Returns true the first time this video passes [WATCHED_AT] (so the caller
     * can sync it as watched once).
     */
    suspend fun record(entry: WatchEntry): Boolean {
        var newlyWatched = false
        store.edit { prefs ->
            val logged = decode(prefs[logKey]).filterNot { it.item.id == entry.item.id && it.videoId == entry.videoId }
            prefs[logKey] = json.encodeToString(entries, (listOf(entry.copy(item = entry.item.copy(description = null))) + logged).take(MAX_LOG))
            val others = decode(prefs[historyKey]).filterNot { it.item.id == entry.item.id }
            // Finished titles drop out of "continue watching".
            val updated = if (entry.progress > FINISHED_AT) others else listOf(entry) + others
            prefs[historyKey] = json.encodeToString(entries, updated.take(MAX_ENTRIES))
            // Watching it again brings a title back if it was removed from Continue watching.
            val hidden = prefs[hiddenKey].orEmpty()
            if (entry.item.id in hidden) prefs[hiddenKey] = hidden - entry.item.id
            if (entry.progress >= WATCHED_AT) {
                val mark = watchedKey(entry.item.id, entry.videoId)
                val now = prefs[watchedKey].orEmpty()
                if (mark !in now) {
                    prefs[watchedKey] = now + mark
                    newlyWatched = true
                }
            }
        }
        return newlyWatched
    }

    suspend fun resumePosition(itemId: String, videoId: String): Long =
        history.first().firstOrNull { it.item.id == itemId && it.videoId == videoId }?.positionMs ?: 0L

    suspend fun removeFromLog(itemId: String, videoId: String) = store.edit { prefs ->
        prefs[logKey] = json.encodeToString(entries, decode(prefs[logKey]).filterNot { it.item.id == itemId && it.videoId == videoId })
    }

    suspend fun clearLog() = store.edit { it.remove(logKey) }

    /** Marks videos of one title watched or unwatched in a single write. */
    suspend fun setWatched(itemId: String, videoIds: Collection<String>, watched: Boolean) {
        if (videoIds.isEmpty()) return
        store.edit {
            val now = it[watchedKey].orEmpty()
            val marks = videoIds.map { v -> watchedKey(itemId, v) }.toSet()
            it[watchedKey] = if (watched) now + marks else now - marks
        }
    }

    suspend fun setWatched(itemId: String, videoId: String, watched: Boolean) = setWatched(itemId, listOf(videoId), watched)

    suspend fun setWatchlisted(item: MediaItem, on: Boolean) = store.edit { prefs ->
        val others = decodeItems(prefs[watchlistKey]).filterNot { it.id == item.id }
        prefs[watchlistKey] = json.encodeToString(items, if (on) listOf(item.copy(description = null)) + others else others)
    }

    /** Adds or removes; returns true if the item is now on the watchlist. */
    suspend fun toggleWatchlist(item: MediaItem): Boolean {
        var added = false
        store.edit { prefs ->
            val list = decodeItems(prefs[watchlistKey])
            added = list.none { it.id == item.id }
            val updated = if (added) listOf(item.copy(description = null)) + list else list.filterNot { it.id == item.id }
            prefs[watchlistKey] = json.encodeToString(items, updated)
        }
        return added
    }

    suspend fun remove(itemId: String) = store.edit { it.dropProgress(itemId) }

    /** Removes a title from Continue watching until it's watched again. Nothing changes on Simkl. */
    suspend fun removeFromContinue(itemId: String) = store.edit {
        it.dropProgress(itemId)
        it[hiddenKey] = it[hiddenKey].orEmpty() + itemId
    }

    private fun MutableMap<String, Any>.dropProgress(itemId: String) {
        this[historyKey] = json.encodeToString(this@LibraryRepository.entries, decode(this[historyKey]).filterNot { it.item.id == itemId })
    }

    companion object {
        private const val MAX_ENTRIES = 100
        private const val MAX_LOG = 500
        private const val FINISHED_AT = 0.95f
        /** Progress at which a video counts as watched (credits usually start before the end). */
        const val WATCHED_AT = 0.9f
        fun watchedKey(itemId: String, videoId: String) = "$itemId|$videoId"
    }
}
