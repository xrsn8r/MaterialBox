package app.materialbox.player

import app.materialbox.data.LibraryRepository
import app.materialbox.data.SimklRepository
import app.materialbox.data.SkipMode
import app.materialbox.data.SkipSegment
import app.materialbox.data.SkipTimesRepository
import app.materialbox.data.StreamFacts
import app.materialbox.data.StreamPrefs
import app.materialbox.data.StreamRanking
import app.materialbox.data.WatchEntry
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import app.materialbox.data.model.StreamOption
import kotlin.coroutines.cancellation.CancellationException

// The decisions every player makes the same way (phone, TV and Windows). Each player only decides
// how they look: change a rule here and all three follow.

/** Episode names and order. */
object Episodes {
    fun label(details: Details, episode: EpisodeItem): String = when {
        details.movie != null -> "Movie"
        // Single-season shows (typical for Kitsu-style anime IDs) don't need a season number.
        details.seasons.count { it.number > 0 } <= 1 && episode.season > 0 -> "Episode ${episode.number}"
        episode.season == 0 -> "Special ${episode.number}"
        else -> "S${episode.season} · E${episode.number}"
    }

    /** The following episode: next in the season, else the first of the next season. Specials stay among specials. */
    fun next(details: Details, episode: EpisodeItem): EpisodeItem? = neighbour(details, episode, +1)

    fun previous(details: Details, episode: EpisodeItem): EpisodeItem? = neighbour(details, episode, -1)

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

/** When to offer (or make) a skip past an opening, ending, recap or preview. */
object SkipRules {
    /** A skip isn't worth offering for the last moment of a segment. */
    private const val TAIL_MS = 1_000L

    /** Skip times exist for anime episodes only. */
    fun applies(mode: SkipMode, kind: MediaKind, episode: EpisodeItem?, isMovie: Boolean): Boolean =
        mode != SkipMode.OFF && kind == MediaKind.ANIME && episode != null && !isMovie

    /** The segment playing now, leaving out [ignored] ones (dismissed with the X, or already skipped). */
    fun active(segments: List<SkipSegment>, positionMs: Long, ignored: Collection<SkipSegment> = emptyList()): SkipSegment? =
        segments.firstOrNull { positionMs >= it.startMs && positionMs < it.endMs - TAIL_MS && it !in ignored }

    /** "Skipped opening", shown after an automatic skip. */
    fun skippedMessage(segment: SkipSegment): String = segment.kind.label.replace("Skip ", "Skipped ")
}

/** This episode's skip times, or none when skipping is off, doesn't apply, or can't be looked up. */
suspend fun SkipTimesRepository.forPlayback(mode: SkipMode, item: MediaItem, episode: EpisodeItem?, isMovie: Boolean): List<SkipSegment> {
    if (episode == null || !SkipRules.applies(mode, item.kind, episode, isMovie)) return emptyList()
    return try {
        segments(item.id, item.title, episode.season, episode.number)
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        emptyList()
    }
}

/** When the next episode is offered. */
object UpNextRules {
    /** Seconds the phone counts down before playing the next episode by itself. */
    const val COUNTDOWN_S = 10
    private const val LEAD_MS = 30_000L
    private const val MIN_DURATION_MS = 3 * 60_000L

    /** Very short videos are usually a debrid "still downloading" clip: don't run on to the next episode after one. */
    fun longEnough(durationMs: Long): Boolean = durationMs > MIN_DURATION_MS

    /** Where the credits start: the known ending, or the last 30 seconds. */
    fun creditsAt(segments: List<SkipSegment>, durationMs: Long): Long =
        segments.firstOrNull { it.kind == SkipSegment.Kind.ENDING && it.startMs > durationMs / 2 }?.startMs ?: (durationMs - LEAD_MS)

    fun due(segments: List<SkipSegment>, positionMs: Long, durationMs: Long, ended: Boolean): Boolean =
        longEnough(durationMs) && (ended || positionMs >= creditsAt(segments, durationMs))
}

/** Picks the stream for another episode that best resembles the one being watched. */
object StreamMatcher {
    /** Stays within the stream filters, unless nothing passes them. */
    fun forEpisode(previous: StreamOption?, options: List<StreamOption>, prefs: StreamPrefs): StreamOption? {
        val filtered = StreamRanking.apply(options, prefs).filter { it.playable }
        return best(previous, filtered.ifEmpty { options })
    }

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
        // A lookalike that isn't cached would have to download first.
        if (StreamFacts.of(b).cached == false) s -= 150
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

/** Saves where a video was left, and tells Simkl the first time it passes the watched mark. */
class ProgressRecorder(private val library: LibraryRepository, private val simkl: SimklRepository) {
    suspend fun save(
        item: MediaItem,
        videoId: String,
        label: String,
        episode: EpisodeItem?,
        isMovie: Boolean,
        positionMs: Long,
        durationMs: Long,
        ended: Boolean,
    ) {
        if (durationMs <= 0) return
        val entry = WatchEntry(item, videoId, label, if (ended) durationMs else positionMs, durationMs, System.currentTimeMillis())
        // No-op when not signed in to Simkl.
        if (library.record(entry)) simkl.markWatched(item, episode?.season ?: 0, episode?.number ?: 0, isMovie)
    }

    /** Marks episodes of [item] watched or unwatched by hand, here and (when signed in) on Simkl. */
    suspend fun setWatched(item: MediaItem, episodes: List<EpisodeItem>, watched: Boolean) {
        if (episodes.isEmpty()) return
        library.setWatched(item.id, episodes.map { it.videoId }, watched)
        simkl.setEpisodesWatched(item, episodes.map { it.season to it.number }, watched)
    }
}
