package app.materialbox.player

import app.materialbox.data.PlayerEngine
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.SubtitleTrack

/** Everything a player screen needs. Too large for navigation arguments, so it is handed over in memory. */
data class PlaybackRequest(
    val item: MediaItem,
    val videoId: String,
    val episodeLabel: String,
    val title: String,
    val url: String,
    val headers: Map<String, String>,
    val subtitles: List<SubtitleTrack>,
    val engine: PlayerEngine,
    val startPositionMs: Long,
)

object PlaybackHandoff {
    @Volatile
    var current: PlaybackRequest? = null
}
