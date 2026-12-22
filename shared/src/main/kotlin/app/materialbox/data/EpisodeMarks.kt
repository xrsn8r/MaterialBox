package app.materialbox.data

import app.materialbox.data.model.EpisodeItem

/** What an episode's menu can mark, as the episodes affected and watched or not. */
data class EpisodeMark(val kind: Kind, val episodes: List<EpisodeItem>) {
    enum class Kind(val label: String, val watched: Boolean) {
        WATCHED("Mark as watched", true),
        UNWATCHED("Mark as unwatched", false),
        UP_TO_HERE("Mark watched up to here", true),
        SEASON_WATCHED("Mark season watched", true),
        SEASON_UNWATCHED("Mark season unwatched", false),
    }
    val label: String get() = kind.label
    val watched: Boolean get() = kind.watched
}

/** The marking options for [episode] in [season] (its episodes), given which are [watched] (video IDs). */
fun episodeMarks(episode: EpisodeItem, season: List<EpisodeItem>, watched: Set<String>): List<EpisodeMark> {
    val isWatched = episode.videoId in watched
    val upTo = season.filter { it.number <= episode.number }
    val marks = mutableListOf(EpisodeMark(if (isWatched) EpisodeMark.Kind.UNWATCHED else EpisodeMark.Kind.WATCHED, listOf(episode)))
    if (upTo.size > 1 && upTo.any { it.videoId !in watched }) marks += EpisodeMark(EpisodeMark.Kind.UP_TO_HERE, upTo)
    if (season.size > 1 && season.any { it.videoId !in watched }) marks += EpisodeMark(EpisodeMark.Kind.SEASON_WATCHED, season)
    if (season.size > 1 && season.count { it.videoId in watched } > if (isWatched) 1 else 0) {
        marks += EpisodeMark(EpisodeMark.Kind.SEASON_UNWATCHED, season)
    }
    return marks
}
