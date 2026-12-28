package app.materialbox.data

import app.materialbox.data.model.StreamOption

/** One step of the quality dial, and the file it would play. */
data class DialStep(val name: String, val word: String, val pick: StreamOption, val count: Int)

/** Turns a long list of files into a few qualities to choose from, lowest first. */
object QualityDial {
    fun of(options: List<StreamOption>): List<DialStep> {
        val groups = options.filter { it.playable }.groupBy(::step)
        return groups.toSortedMap().map { (step, files) ->
            // Links that start right away first, then the list's own order.
            DialStep(step.label, step.word, StreamRanking.pick(files, StreamPrefs(), null) ?: files.first(), files.size)
        }
    }

    /** The step that holds [option], or the best there is. */
    fun indexOf(steps: List<DialStep>, option: StreamOption?): Int {
        val label = option?.let { step(it).let { s -> s.label to s.word } }
        return steps.indexOfFirst { (it.name to it.word) == label }.takeIf { it >= 0 } ?: steps.lastIndex
    }

    private enum class Step(val label: String, val word: String) {
        SAVED("Saved", "Offline"), OTHER("Other", "Unknown"), LOW("480p", "Tiny"), HD("720p", "Data"), FULL("1080p", "Good"),
        QUAD("1440p", "Sharp"), BEST("4K", "Best"), REMUX("4K", "Remux"),
    }

    private fun step(o: StreamOption): Step {
        if (o.addonName == "Downloaded") return Step.SAVED
        val f = StreamFacts.of(o)
        val q = f.quality ?: return Step.OTHER
        return when {
            q >= 2160 -> if (f.source == "Remux") Step.REMUX else Step.BEST
            q >= 1440 -> Step.QUAD
            q >= 1080 -> Step.FULL
            q >= 720 -> Step.HD
            else -> Step.LOW
        }
    }
}
