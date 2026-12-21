package app.materialbox.data

import app.materialbox.data.model.StreamOption
import kotlinx.serialization.Serializable

/** How the stream list is ordered. */
@Serializable
enum class StreamSort(val label: String) {
    ADDON("Addon order"),
    QUALITY("Best quality"),
    SMALLEST("Smallest file"),
    LARGEST("Largest file"),
}

/** Stream list filters and one-tap play, chosen in Settings → Playback → Streams. */
@Serializable
data class StreamPrefs(
    /** Hide files larger than this (GB); null for no limit. */
    val maxSizeGb: Float? = null,
    /** Hide streams below this resolution (480, 720, 1080, 2160); null for no limit. */
    val minQuality: Int? = null,
    /** Hide streams above this resolution; null for no limit. */
    val maxQuality: Int? = null,
    /** Video codecs to hide, as shown in the stream list ("AV1", "HEVC", "AVC", "VP9"). */
    val hiddenCodecs: Set<String> = emptySet(),
    /** Hide streams the addon marks as not cached on the debrid service. */
    val cachedOnly: Boolean = false,
    val sort: StreamSort = StreamSort.ADDON,
    /** Tapping an episode plays the best match straight away instead of opening the stream list. */
    val oneTap: Boolean = false,
    /** One-tap target resolution; null means the best the filters allow. */
    val preferredQuality: Int? = null,
)

/** What was picked by hand last time, so one-tap play leans towards the same kind of stream. */
@Serializable
data class StreamHabit(val addonName: String, val quality: Int?, val source: String? = null)

/** Facts about a stream used for filtering and ranking. */
data class StreamFacts(
    val quality: Int?,
    val sizeGb: Double?,
    val codec: String?,
    val source: String?,
    /** True or false when the addon says whether it's cached on the debrid service; null if unknown. */
    val cached: Boolean?,
) {
    companion object {
        fun of(o: StreamOption): StreamFacts {
            val all = "${o.label}\n${o.detail.orEmpty()}"
            val lower = all.lowercase()
            val quality = o.quality ?: when {
                Regex("(?i)\\b(2160p|4k|uhd)\\b").containsMatchIn(all) -> 2160
                Regex("(?i)\\b1440p\\b").containsMatchIn(all) -> 1440
                Regex("(?i)\\b1080p\\b").containsMatchIn(all) -> 1080
                Regex("(?i)\\b720p\\b").containsMatchIn(all) -> 720
                Regex("(?i)\\b(576p|480p|sd)\\b").containsMatchIn(all) -> 480
                else -> null
            }
            val size = Regex("(?i)(\\d+(?:\\.\\d+)?)\\s?(TB|GB|MB)\\b").findAll(all).lastOrNull()?.let {
                val n = it.groupValues[1].toDouble()
                when (it.groupValues[2].uppercase()) { "TB" -> n * 1024; "MB" -> n / 1024; else -> n }
            }
            val codec = when {
                Regex("(?i)\\b(hevc|x265|h\\.?265)\\b").containsMatchIn(all) -> "HEVC"
                Regex("(?i)\\bav1\\b").containsMatchIn(all) -> "AV1"
                Regex("(?i)\\b(avc|x264|h\\.?264)\\b").containsMatchIn(all) -> "AVC"
                Regex("(?i)\\bvp9\\b").containsMatchIn(all) -> "VP9"
                else -> null
            }
            val source = when {
                "remux" in lower -> "Remux"
                Regex("(?i)blu-?ray|bdrip").containsMatchIn(all) -> "BluRay"
                Regex("(?i)web-?dl").containsMatchIn(all) -> "WEB-DL"
                "webrip" in lower -> "WEBRip"
                else -> null
            }
            // AIOStreams marks cached results with ⚡ and uncached with ⏳; Torrentio-style labels say
            // [RD+] (cached) or [RD download] (not cached).
            val cached = when {
                "⚡" in all || Regex("\\[[A-Z]{2,3}\\+]").containsMatchIn(all) -> true
                "⏳" in all || Regex("(?i)\\[[a-z]{2,3} download]").containsMatchIn(all) -> false
                else -> null
            }
            return StreamFacts(quality, size, codec, source, cached)
        }
    }
}

object StreamRanking {
    /** Streams that pass the filters, in the chosen order. Downloaded copies always stay, first. */
    fun apply(options: List<StreamOption>, prefs: StreamPrefs): List<StreamOption> {
        val (local, online) = options.partition { it.addonName == "Downloaded" }
        val kept = online.withIndex().filter { (_, o) -> passes(StreamFacts.of(o), prefs) }
        val sorted = when (prefs.sort) {
            StreamSort.ADDON -> kept
            StreamSort.QUALITY -> kept.sortedWith(compareByDescending<IndexedValue<StreamOption>> { StreamFacts.of(it.value).quality ?: 0 }.thenBy { it.index })
            StreamSort.SMALLEST -> kept.sortedWith(compareBy<IndexedValue<StreamOption>> { StreamFacts.of(it.value).sizeGb ?: Double.MAX_VALUE }.thenBy { it.index })
            StreamSort.LARGEST -> kept.sortedWith(compareByDescending<IndexedValue<StreamOption>> { StreamFacts.of(it.value).sizeGb ?: -1.0 }.thenBy { it.index })
        }
        return local + sorted.map { it.value }
    }

    /** How many streams the filters hid. */
    fun hiddenCount(options: List<StreamOption>, prefs: StreamPrefs): Int =
        options.count { it.addonName != "Downloaded" } - apply(options, prefs).count { it.addonName != "Downloaded" }

    fun passes(f: StreamFacts, prefs: StreamPrefs): Boolean {
        if (prefs.maxSizeGb != null && f.sizeGb != null && f.sizeGb > prefs.maxSizeGb) return false
        if (prefs.minQuality != null && f.quality != null && f.quality < prefs.minQuality) return false
        if (prefs.maxQuality != null && f.quality != null && f.quality > prefs.maxQuality) return false
        if (f.codec != null && f.codec in prefs.hiddenCodecs) return false
        if (prefs.cachedOnly && f.cached == false) return false
        return true
    }

    /**
     * The stream one-tap play starts: a downloaded copy if there is one, else among the streams the
     * filters allow, the one closest to the preferred resolution, leaning towards known-cached
     * links and the addon and resolution picked by hand last time, then the addon's own order.
     */
    fun pick(options: List<StreamOption>, prefs: StreamPrefs, habit: StreamHabit?): StreamOption? {
        options.firstOrNull { it.addonName == "Downloaded" && it.playable }?.let { return it }
        val candidates = apply(options, prefs.copy(sort = StreamSort.ADDON)).filter { it.playable }
        if (candidates.isEmpty()) return null
        val target = prefs.preferredQuality ?: habit?.quality
        val best = candidates.maxOfOrNull { StreamFacts.of(it).quality ?: 0 } ?: 0
        return candidates.withIndex().maxBy { (index, o) ->
            val f = StreamFacts.of(o)
            val q = f.quality ?: 0
            var score = 0
            score += when {
                target == null -> if (q == best) 400 else q / 10
                q == target -> 400
                q < target -> 300 - (target - q) / 10 // the next step down beats going over
                else -> 200 - (q - target) / 10
            }
            if (f.cached == true) score += 150 else if (f.cached == false) score -= 150
            if (habit != null && o.addonName == habit.addonName) score += 60
            if (habit?.source != null && f.source == habit.source) score += 20
            score * 1000 - index
        }.value
    }
}
