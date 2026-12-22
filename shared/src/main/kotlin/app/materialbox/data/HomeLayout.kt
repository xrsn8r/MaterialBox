package app.materialbox.data

import app.materialbox.data.model.HomeRow

/** Catalog rows are all poster rows; the first one that is a chart is numbered as a top 10. */
object HomeLayout {
    const val TOP = 10
    private val chart = Regex("""\b(top|popular|trending|most watched|charts?)\b""", RegexOption.IGNORE_CASE)

    fun isChart(row: HomeRow) = chart.containsMatchIn(row.title) && row.items.size >= TOP

    fun rankedKey(rows: List<HomeRow>): String? = rows.firstOrNull(::isChart)?.key
}
