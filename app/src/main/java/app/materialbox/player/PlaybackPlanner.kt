package app.materialbox.player

import app.materialbox.AppContainer
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.StreamOption
import kotlinx.coroutines.flow.first
import android.net.Uri
import app.materialbox.data.StreamRanking

/** Builds player requests, for the details page and for Up Next. */
object PlaybackPlanner {
    /** Engine from settings for this kind, resume point from the library. */
    suspend fun request(container: AppContainer, details: Details, episode: EpisodeItem, option: StreamOption): PlaybackRequest {
        val engine = container.settings.engines.first()[details.item.kind]
            ?: container.settings.defaultEngine(details.item.kind)
        return PlaybackRequest(
            item = details.item,
            videoId = episode.videoId,
            episodeLabel = episodeLabel(details, episode),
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
        val next = nextEpisode(details, episode) ?: return null
        return forEpisode(container, current, details, next)?.copy(startPositionMs = 0)
    }

    suspend fun previous(container: AppContainer, current: PlaybackRequest): PlaybackRequest? {
        val details = current.details ?: return null
        val episode = current.episode ?: return null
        val prev = previousEpisode(details, episode) ?: return null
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
        // Stay within the stream filters when switching episodes, unless nothing passes them.
        val filtered = StreamRanking.apply(options, container.settings.streamPrefs.first()).ifEmpty { options }
        val pick = StreamMatcher.best(current.source, filtered) ?: return null
        return request(container, details, episode, pick).copy(engine = current.engine)
    }

    fun episodeLabel(details: Details, episode: EpisodeItem): String = when {
        details.movie != null -> "Movie"
        // Single-season shows (typical for Kitsu-style anime IDs) don't need a season number.
        details.seasons.count { it.number > 0 } <= 1 && episode.season > 0 -> "Episode ${episode.number}"
        episode.season == 0 -> "Special ${episode.number}"
        else -> "S${episode.season} · E${episode.number}"
    }

    /** The following episode: next in the season, else the first of the next season. Specials stay among specials. */
    fun nextEpisode(details: Details, episode: EpisodeItem): EpisodeItem? = neighbour(details, episode, +1)

    fun previousEpisode(details: Details, episode: EpisodeItem): EpisodeItem? = neighbour(details, episode, -1)

    private fun neighbour(details: Details, episode: EpisodeItem, step: Int): EpisodeItem? {
        if (details.movie != null) return null
        val ordered = details.seasons
            .filter { (it.number == 0) == (episode.season == 0) }
            .sortedBy { it.number }
            .flatMap { s -> s.episodes.sortedBy { it.number } }
        val i = ordered.indexOfFirst { it.videoId == episode.videoId }
        return if (i >= 0) ordered.getOrNull(i + step) else null
    }
}

/** Picks the stream for the next episode that best resembles the one being watched. */
object StreamMatcher {
    fun best(previous: StreamOption?, options: List<StreamOption>): StreamOption? {
        val playable = options.filter { it.playable }
        if (playable.isEmpty()) return null
        if (previous == null) return playable.first()
        return playable.withIndex().maxBy { (index, o) -> score(previous, o) * 1000 - index }.value
    }

    /** Higher is more similar: same addon, same quality, then shared words (codec, source, release group). */
    fun score(a: StreamOption, b: StreamOption): Int {
        var s = 0
        if (a.addonName == b.addonName) s += 100
        if (a.quality != null && a.quality == b.quality) s += 50
        val ta = tokens(a)
        val tb = tokens(b)
        if (ta.isNotEmpty()) s += 40 * ta.intersect(tb).size / ta.size
        return s
    }

    private fun tokens(o: StreamOption): Set<String> =
        ("${o.label} ${o.detail.orEmpty()}").lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 2 && it.any(Char::isLetter) && it !in noise }
            .toSet()

    // Words that change every episode or say nothing about the release.
    private val noise = setOf("episode", "ep", "season", "gb", "mb", "the", "and")
}
