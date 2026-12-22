package app.materialbox.player

import app.materialbox.AppContainer
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import kotlinx.coroutines.flow.first
import android.net.Uri

/** Builds player requests, for the details page and for Up Next. */
object PlaybackPlanner {
    /** Engine from settings for this kind, resume point from the library. */
    suspend fun request(container: AppContainer, details: Details, episode: EpisodeItem, option: StreamOption): PlaybackRequest {
        val engine = container.settings.engines.first()[details.item.kind]
            ?: container.settings.defaultEngine(details.item.kind)
        return PlaybackRequest(
            item = details.item,
            videoId = episode.videoId,
            episodeLabel = Episodes.label(details, episode),
            title = details.item.title,
            url = option.url!!,
            headers = option.headers,
            subtitles = option.subtitles,
            engine = engine,
            startPositionMs = container.library.resumePosition(details.item.id, episode.videoId),
            details = details,
            episode = episode,
            source = option,
        )
    }

    /** Request for the episode after [current], keeping its engine; null if there is none or no stream was found. */
    suspend fun next(container: AppContainer, current: PlaybackRequest): PlaybackRequest? {
        val details = current.details ?: return null
        val episode = current.episode ?: return null
        val next = Episodes.next(details, episode) ?: return null
        return forEpisode(container, current, details, next)?.copy(startPositionMs = 0)
    }

    suspend fun previous(container: AppContainer, current: PlaybackRequest): PlaybackRequest? {
        val details = current.details ?: return null
        val episode = current.episode ?: return null
        val prev = Episodes.previous(details, episode) ?: return null
        return forEpisode(container, current, details, prev)?.copy(startPositionMs = 0)
    }

    /**
     * Request for any [episode] of [details], keeping [current]'s engine and preferring a stream like
     * its source. A downloaded copy plays from the phone. Resumes where that episode was left.
     */
    suspend fun forEpisode(container: AppContainer, current: PlaybackRequest, details: Details, episode: EpisodeItem): PlaybackRequest? {
        container.downloads.completedFile(container.downloads.records.first(), details.item.id, episode.videoId)?.let { (record, file) ->
            val local = StreamOption("Downloaded", "Play offline", record.fileName, Uri.fromFile(file).toString(), null, emptyMap(), record.subtitles, null)
            return request(container, details, episode, local).copy(engine = current.engine)
        }
        val addons = container.addons.addons.first()
        if (addons.isEmpty()) return null
        val options = runCatching { container.streams.streams(addons, details, episode).options }.getOrNull() ?: return null
        val pick = StreamMatcher.forEpisode(current.source, options, container.settings.streamPrefs.first()) ?: return null
        return request(container, details, episode, pick).copy(engine = current.engine)
    }
}
