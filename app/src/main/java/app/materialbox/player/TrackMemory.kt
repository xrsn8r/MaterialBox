package app.materialbox.player

import kotlinx.serialization.Serializable

/** A remembered audio or subtitle pick for one show: matched by language first, then by label. */
@Serializable
data class TrackChoice(val language: String? = null, val label: String? = null, val off: Boolean = false)

@Serializable
data class ShowTracks(val audio: TrackChoice? = null, val subtitle: TrackChoice? = null) {
    fun of(type: TrackType) = if (type == TrackType.AUDIO) audio else subtitle
    fun with(type: TrackType, choice: TrackChoice) = if (type == TrackType.AUDIO) copy(audio = choice) else copy(subtitle = choice)
}

object TrackMatcher {
    sealed interface Pick {
        data class Track(val id: String) : Pick
        data object Off : Pick
        /** Nothing matches (yet): leave the engine's own choice alone. */
        data object None : Pick
    }

    fun choiceFor(track: TrackInfo?): TrackChoice =
        if (track == null) TrackChoice(off = true) else TrackChoice(language = track.language, label = track.label)

    fun pick(tracks: List<TrackInfo>, choice: TrackChoice): Pick {
        if (choice.off) return Pick.Off
        val lang = choice.language?.lowercase()
        val label = choice.label?.lowercase()
        val match = tracks.firstOrNull { lang != null && it.language?.lowercase() == lang && it.label.lowercase() == label }
            ?: tracks.firstOrNull { lang != null && it.language?.lowercase() == lang }
            ?: tracks.firstOrNull { label != null && it.label.lowercase() == label }
        return match?.let { Pick.Track(it.id) } ?: Pick.None
    }
}

/** Sleep timer: a fixed number of minutes, or pause when the current episode ends. */
sealed interface SleepTimer {
    data class At(val endsAtMs: Long) : SleepTimer
    data object EndOfEpisode : SleepTimer
}
