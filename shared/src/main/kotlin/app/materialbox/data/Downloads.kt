package app.materialbox.data

import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
import app.materialbox.data.model.SubtitleTrack
import kotlinx.serialization.Serializable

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

data class DownloadStatus(val state: State, val bytes: Long, val total: Long, /** Why it failed, when known. */ val reason: String? = null) {
    enum class State { QUEUED, RUNNING, PAUSED, DONE, FAILED, MISSING }
    val progress: Float get() = if (total > 0) (bytes.toFloat() / total).coerceIn(0f, 1f) else 0f
    /** Still being downloaded, or about to be. */
    val active: Boolean get() = state == State.QUEUED || state == State.RUNNING || state == State.PAUSED

    /** One line for the downloads list. */
    val text: String get() = when (state) {
        State.QUEUED -> "Waiting…"
        State.RUNNING -> if (total > 0) "${size(bytes)} of ${size(total)}" else "${size(bytes)}…"
        State.PAUSED -> "Paused (waiting for a connection)"
        State.DONE -> "Downloaded · ${size(total)}"
        State.FAILED -> reason ?: "Failed. The link may have expired; delete and download again."
        State.MISSING -> "File missing"
    }

    companion object {
        fun size(b: Long) = if (b >= 1L shl 30) "%.1f GB".format(b / (1L shl 30).toDouble()) else "${b / (1L shl 20)} MB"
    }
}

/** What can be downloaded, and what the file is called; the downloading itself differs per platform. */
object Downloads {
    /** [StreamOption.addonName] of a finished download offered as a stream. */
    const val SOURCE = "Downloaded"

    fun canDownload(option: StreamOption): Boolean {
        val url = option.url ?: return false
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return url.startsWith("http") && !path.endsWith(".m3u8") && !path.endsWith(".mpd")
    }

    /** "Title - S1 · E2.mkv", with characters unsafe in file names replaced. */
    fun fileName(title: String, episodeLabel: String, url: String): String {
        val ext = Regex("\\.(mkv|mp4|webm|avi|mov|m4v|ts)$", RegexOption.IGNORE_CASE)
            .find(url.substringBefore('?').substringBefore('#'))?.groupValues?.get(1)?.lowercase() ?: "mkv"
        val base = "$title - $episodeLabel".replace(Regex("[\\\\/:*?\"<>|·]+"), " ").replace(Regex("\\s+"), " ").trim().take(120)
        return "$base.$ext"
    }

    /** A finished download as a stream, played from [url] (a file). */
    fun asStream(record: DownloadRecord, url: String) =
        StreamOption(SOURCE, "Play offline", record.fileName, url, null, emptyMap(), record.subtitles, null)
}
