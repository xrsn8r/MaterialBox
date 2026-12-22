package app.materialbox.data

import app.materialbox.data.model.HomeRow

/** How a catalog row is drawn on Home. */
enum class RowStyle { POSTERS, SPOTLIGHT, RANKED, WIDE }

/**
 * Gives Home some rhythm instead of a stack of identical rows: one ranked top 10 (for a catalog that
 * is a chart), one large spotlight row, and every third row after that as wide cards. Rows whose
 * titles mostly have no wide artwork stay as posters.
 */
object HomeLayout {
    const val TOP = 10
    private val chart = Regex("""\b(top|popular|trending|most watched|charts?)\b""", RegexOption.IGNORE_CASE)

    fun isChart(row: HomeRow) = chart.containsMatchIn(row.title) && row.items.size >= TOP

    fun styles(rows: List<HomeRow>): Map<String, RowStyle> {
        val ranked = rows.firstOrNull(::isChart)?.key
        val spotlight = rows.firstOrNull { it.key != ranked && it.hasWideArt() }?.key
        var plain = 0
        return rows.associate { row ->
            row.key to when {
                row.key == ranked -> RowStyle.RANKED
                row.key == spotlight -> RowStyle.SPOTLIGHT
                ++plain % 3 == 0 && row.hasWideArt() -> RowStyle.WIDE
                else -> RowStyle.POSTERS
            }
        }
    }

    private fun HomeRow.hasWideArt(): Boolean {
        val first = items.take(8)
        return first.size >= 3 && first.count { it.background != null } * 4 >= first.size * 3
    }
}
