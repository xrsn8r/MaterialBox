package app.materialbox.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import app.materialbox.data.model.SubtitleTrack
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class DownloadRecord(
    val id: Long,
    val item: MediaItem,
    val videoId: String,
    val episodeLabel: String,
    val episodeTitle: String?,
    val fileName: String,
    val subtitles: List<SubtitleTrack> = emptyList(),
    val addedAt: Long,
)

data class DownloadStatus(val state: State, val bytes: Long, val total: Long) {
    enum class State { QUEUED, RUNNING, PAUSED, DONE, FAILED, MISSING }
    val progress: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
}

/**
 * Episode/movie downloads through Android's DownloadManager: progress in a notification, survives
 * leaving the app, saved in the app's own folder (removed if the app is uninstalled). Direct file
 * links only; HLS playlists (.m3u8) can't be saved this way.
 */
class DownloadRepository(private val context: Context) {
    private val dm = context.getSystemService(DownloadManager::class.java)
    private val key = stringPreferencesKey("downloads")
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }
    private val serializer = ListSerializer(DownloadRecord.serializer())

    val records: Flow<List<DownloadRecord>> = context.dataStore.data.map { it[key] }.distinctUntilChanged().map(::decode)

    private fun decode(raw: String?): List<DownloadRecord> =
        json.decodeListSafely(DownloadRecord.serializer(), raw)

    private val folder: File get() = File(context.getExternalFilesDir(Environment.DIRECTORY_MOVIES), "MaterialBox")

    fun fileOf(record: DownloadRecord) = File(folder, record.fileName)

    suspend fun enqueue(item: MediaItem, videoId: String, episodeLabel: String, episodeTitle: String?, option: StreamOption): DownloadRecord {
        val url = option.url ?: error("This stream can't be downloaded")
        require(canDownload(option)) { "Streaming playlists (HLS) can't be downloaded. Pick another stream." }
        folder.mkdirs()
        val fileName = fileName(item.title, episodeLabel, url)
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(item.title)
            .setDescription(episodeLabel)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationUri(Uri.fromFile(File(folder, fileName)))
        option.headers.forEach { (k, v) -> request.addRequestHeader(k, v) }
        val id = dm.enqueue(request)
        val record = DownloadRecord(id, item.copy(description = null), videoId, episodeLabel, episodeTitle, fileName, option.subtitles, System.currentTimeMillis())
        context.dataStore.edit { prefs ->
            val list = decode(prefs[key]).filterNot { it.item.id == item.id && it.videoId == videoId }
            prefs[key] = json.encodeToString(serializer, listOf(record) + list)
        }
        return record
    }

    /** Current state of each download, by DownloadManager ID. */
    fun statuses(records: List<DownloadRecord>): Map<Long, DownloadStatus> {
        if (records.isEmpty()) return emptyMap()
        val found = HashMap<Long, DownloadStatus>()
        runCatching {
            dm.query(DownloadManager.Query().setFilterById(*records.map { it.id }.toLongArray()))?.use { c ->
                val idCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_ID)
                val statusCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
                val bytesCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalCol = c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                while (c.moveToNext()) {
                    val state = when (c.getInt(statusCol)) {
                        DownloadManager.STATUS_PENDING -> DownloadStatus.State.QUEUED
                        DownloadManager.STATUS_RUNNING -> DownloadStatus.State.RUNNING
                        DownloadManager.STATUS_PAUSED -> DownloadStatus.State.PAUSED
                        DownloadManager.STATUS_SUCCESSFUL -> DownloadStatus.State.DONE
                        else -> DownloadStatus.State.FAILED
                    }
                    found[c.getLong(idCol)] = DownloadStatus(state, c.getLong(bytesCol), c.getLong(totalCol))
                }
            }
        }
        // Finished downloads cleared from the system list still count if the file is there.
        return records.associate { r ->
            r.id to (found[r.id] ?: if (fileOf(r).exists()) {
                val size = fileOf(r).length(); DownloadStatus(DownloadStatus.State.DONE, size, size)
            } else DownloadStatus(DownloadStatus.State.MISSING, 0, 0))
        }
    }

    /** Finished download for an episode, if any. */
    fun completedFile(records: List<DownloadRecord>, itemId: String, videoId: String): Pair<DownloadRecord, File>? {
        val r = records.firstOrNull { it.item.id == itemId && it.videoId == videoId } ?: return null
        return statuses(listOf(r))[r.id]?.takeIf { it.state == DownloadStatus.State.DONE }?.let { r to fileOf(r) }
    }

    suspend fun delete(record: DownloadRecord) {
        runCatching { dm.remove(record.id) }
        runCatching { fileOf(record).delete() }
        context.dataStore.edit { prefs -> prefs[key] = json.encodeToString(serializer, decode(prefs[key]).filterNot { it.id == record.id }) }
    }

    companion object {
        fun canDownload(option: StreamOption): Boolean {
            val url = option.url ?: return false
            val path = Uri.parse(url).path.orEmpty().lowercase()
            return !path.endsWith(".m3u8") && !path.endsWith(".mpd") && url.startsWith("http")
        }

        /** "Title - S1 · E2.mkv", with characters unsafe in file names replaced. */
        fun fileName(title: String, episodeLabel: String, url: String): String {
            val ext = Regex("\\.(mkv|mp4|webm|avi|mov|m4v|ts)$", RegexOption.IGNORE_CASE)
                .find(url.substringBefore('?').substringBefore('#'))?.groupValues?.get(1)?.lowercase() ?: "mkv"
            val base = "$title - $episodeLabel".replace(Regex("[\\\\/:*?\"<>|·]+"), " ").replace(Regex("\\s+"), " ").trim().take(120)
            return "$base.$ext"
        }
    }
}
