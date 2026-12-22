package app.materialbox.data

import app.materialbox.data.model.HomeRow
import app.materialbox.data.model.MediaItem

/** Up to 8 titles for Home's banner, mixed across rows, preferring ones with a backdrop. */
fun featuredItems(rows: List<HomeRow>): List<MediaItem> {
    val candidates = rows.flatMap { it.items.take(3) }.distinctBy { it.id }
    return (candidates.filter { it.background != null } + candidates.filter { it.background == null })
        .take(8)
}
