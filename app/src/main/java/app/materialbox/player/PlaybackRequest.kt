package app.materialbox.player

import app.materialbox.data.PlayerEngine
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.StreamOption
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
    /** Kept so the player can find and play the next episode, and sync what was watched. */
    val details: Details? = null,
    val episode: EpisodeItem? = null,
    /** The stream picked; Up Next prefers a similar one (same addon and quality) for the next episode. */
    val source: StreamOption? = null,
    /** Started by another device (Watch Together), so it shouldn't pull the room along. */
    val fromRemote: Boolean = false,
)

object PlaybackHandoff {
    @Volatile
    var current: PlaybackRequest? = null
}
