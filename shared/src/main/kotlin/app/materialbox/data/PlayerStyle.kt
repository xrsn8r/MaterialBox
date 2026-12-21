package app.materialbox.data

import kotlinx.serialization.Serializable

/** How subtitles look, in both players on every device (synced as "subtitle_style"). */
@Serializable
data class SubtitleStyle(
    /** Percent of the default size. */
    val sizePercent: Int = 100,
    val color: SubColor = SubColor.WHITE,
    val edge: SubEdge = SubEdge.OUTLINE,
    /** Lift from the bottom, percent of the screen height. */
    val bottomPercent: Int = 6,
)

enum class SubColor(val label: String, val argb: Long) {
    WHITE("White", 0xFFFFFFFF), YELLOW("Yellow", 0xFFFFEB3B), CYAN("Cyan", 0xFF80DEEA), GREEN("Green", 0xFFA5D6A7)
}

enum class SubEdge(val label: String) { OUTLINE("Outline"), SHADOW("Shadow"), BOX("Box"), NONE("None") }

/** Anime openings/endings: don't show, offer a Skip button, or skip automatically. */
enum class SkipMode(val label: String) { OFF("Off"), BUTTON("Button"), AUTO("Automatic") }

/** Sorts [items] by their position in [order] (by [key]); ones not in it keep their order, after the rest. */
fun <T> arrangeByOrder(items: List<T>, order: List<String>, key: (T) -> String): List<T> {
    if (order.isEmpty()) return items
    val index = order.withIndex().associate { it.value to it.index }
    return items.withIndex().sortedWith(compareBy({ index[key(it.value)] ?: Int.MAX_VALUE }, { it.index })).map { it.value }
}

/**
 * mpv options for this style. Plain-text subtitles only: with sub-ass-override=no, styled anime
 * subtitles keep their own look. mpv's sub-margin-y counts in units of a 720-tall screen.
 */
fun SubtitleStyle.mpvOptions(): List<Pair<String, String>> = buildList {
    fun hex(argb: Long) = "#%08X".format(argb)
    add("sub-ass-override" to "no")
    add("sub-scale" to "${sizePercent / 100.0}")
    add("sub-color" to hex(color.argb))
    add("sub-margin-y" to "${(bottomPercent * 7.2).toInt()}")
    when (edge) {
        SubEdge.OUTLINE -> { add("sub-border-size" to "3"); add("sub-shadow-offset" to "0") }
        SubEdge.SHADOW -> { add("sub-border-size" to "0"); add("sub-shadow-offset" to "2") }
        SubEdge.NONE -> { add("sub-border-size" to "0"); add("sub-shadow-offset" to "0") }
        SubEdge.BOX -> {
            add("sub-border-style" to "opaque-box")
            add("sub-border-size" to "2")
            add("sub-border-color" to "#B3000000")
            add("sub-back-color" to "#B3000000")
        }
    }
}
