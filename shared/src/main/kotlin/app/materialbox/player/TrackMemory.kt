package app.materialbox.player

import kotlinx.serialization.Serializable
import java.util.Locale

enum class TrackType { AUDIO, SUBTITLE }

/** An audio or subtitle track as a player reports it. */
data class TrackInfo(val id: String, val label: String, val language: String?, val selected: Boolean)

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
        val sameLanguage = tracks.filter { lang != null && it.language?.lowercase() == lang }
        val match = sameLanguage.firstOrNull { it.label.lowercase() == label }
            // By language alone, prefer full subtitles over "Signs & Songs" / forced tracks.
            ?: sameLanguage.firstOrNull { t -> PARTIAL.none { it in t.label.lowercase() } }
            ?: sameLanguage.firstOrNull()
            ?: tracks.firstOrNull { label != null && it.label.lowercase() == label }
        return match?.let { Pick.Track(it.id) } ?: Pick.None
    }

    /** [language]'s tracks first (full ones before "Signs & Songs"), then the rest as the file has them. */
    fun arrange(tracks: List<TrackInfo>, language: String?): List<TrackInfo> = tracks.sortedBy { t ->
        when {
            language == null || !t.language.equals(language, ignoreCase = true) -> 2
            PARTIAL.any { it in t.label.lowercase() } -> 1
            else -> 0
        }
    }

    /** A track in two parts: its language, and what else the file says about it ("Signs & Songs"). */
    fun describe(track: TrackInfo): Pair<String, String?> {
        val language = track.language ?: return track.label to null
        val rest = track.label.split(" · ").filterNot { it.equals(language, ignoreCase = true) }.joinToString(" · ")
        return language to rest.ifBlank { null }
    }

    private val PARTIAL = listOf("sign", "song", "forced")
}

/**
 * Default audio and subtitle languages, one pair for anime and one for shows and movies.
 * Values are language codes, [LanguageOptions.OFF] (subtitles only), or null for the player's own choice.
 * A pick remembered for a particular show always wins over these.
 */
@Serializable
data class DefaultLanguages(
    val animeAudio: String? = "ja",
    val animeSubs: String? = "en",
    val otherAudio: String? = "en",
    val otherSubs: String? = LanguageOptions.OFF,
) {
    fun audio(anime: Boolean) = if (anime) animeAudio else otherAudio
    fun subs(anime: Boolean) = if (anime) animeSubs else otherSubs
}

object LanguageOptions {
    const val OFF = "off"
    private val common = listOf("ja", "en", "es", "fr", "de", "it", "pt", "ko", "zh", "hi", "ar", "ru")
    val audio: List<String?> = listOf(null) + common
    val subtitles: List<String?> = listOf(null, OFF) + common

    fun name(code: String?): String = when (code) {
        null -> "Player default"
        OFF -> "Off"
        else -> Locale.forLanguageTag(code).getDisplayLanguage(Locale.ENGLISH).ifBlank { code }
    }

    /** The players name tracks with the device's display language, so match on that. */
    fun choice(code: String?): TrackChoice? = when (code) {
        null -> null
        OFF -> TrackChoice(off = true)
        else -> TrackChoice(language = Locale.forLanguageTag(code).displayLanguage)
    }
}

/** This show's remembered picks, with the default languages filling any gap. */
fun ShowTracks?.withDefaults(defaults: DefaultLanguages, anime: Boolean) = ShowTracks(
    audio = this?.audio ?: LanguageOptions.choice(defaults.audio(anime)),
    subtitle = this?.subtitle ?: LanguageOptions.choice(defaults.subs(anime)),
)

/** Sleep timer: a fixed number of minutes, or pause when the current episode ends. */
sealed interface SleepTimer {
    data class At(val endsAtMs: Long) : SleepTimer
    data object EndOfEpisode : SleepTimer
}
