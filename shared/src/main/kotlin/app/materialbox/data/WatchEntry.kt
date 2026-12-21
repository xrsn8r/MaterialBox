package app.materialbox.data

import app.materialbox.data.model.MediaItem
import kotlinx.serialization.Serializable

@Serializable
data class WatchEntry(
    val item: MediaItem,
    val videoId: String,
    val episodeLabel: String,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
) {
    val progress: Float get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}
