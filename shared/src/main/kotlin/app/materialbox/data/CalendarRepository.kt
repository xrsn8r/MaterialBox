package app.materialbox.data

import app.materialbox.common.attempt
import app.materialbox.player.Episodes
import app.materialbox.data.model.Details
import app.materialbox.data.model.EpisodeItem
import app.materialbox.data.model.MediaItem
import app.materialbox.data.model.MediaKind
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class CalendarEntry(val item: MediaItem, val episode: EpisodeItem, val label: String, val date: LocalDate)

/**
 * Upcoming (and just-aired) episodes of the shows you follow: Continue watching, your watchlist and
 * Simkl's Watching/Plan to Watch. Air dates come from the addon's episode list.
 */
class CalendarRepository(
    private val content: ContentRepository,
    private val library: LibraryRepository,
) {
    private var cache: Pair<Long, List<CalendarEntry>>? = null

    suspend fun upcoming(force: Boolean = false): List<CalendarEntry> {
        cache?.let { (at, list) -> if (!force && System.currentTimeMillis() - at < TTL_MS) return list }
        val shows = followedShows()
        val gate = Semaphore(4)
        val details = coroutineScope {
            shows.map { item -> async { gate.withPermit { attempt { content.details(item, maxAge = DETAILS_AGE) }.getOrNull() } } }.awaitAll()
        }.filterNotNull()
        val result = select(details, LocalDate.now(), ZoneId.systemDefault())
        cache = System.currentTimeMillis() to result
        return result
    }

    private suspend fun followedShows(): List<MediaItem> {
        return (library.history.first().map { it.item } + library.watchlist.first())
            .filter { it.kind != MediaKind.MOVIE }
            .distinctBy { it.id }
            .take(MAX_SHOWS)
    }

    companion object {
        /** Air dates rarely change, and this can ask for 40 titles. */
        private const val DETAILS_AGE = 24 * 3_600_000L
        private const val TTL_MS = 30 * 60_000L
        private const val MAX_SHOWS = 40
        const val DAYS_BACK = 7L
        const val DAYS_AHEAD = 60L

        /** Episodes airing from a week ago to two months ahead, by date. Specials are left out. */
        fun select(details: List<Details>, today: LocalDate, zone: ZoneId): List<CalendarEntry> =
            details.flatMap { d ->
                d.seasons.filter { it.number > 0 }.flatMap { it.episodes }.mapNotNull { ep ->
                    val date = parseDate(ep.released, zone) ?: return@mapNotNull null
                    if (date < today.minusDays(DAYS_BACK) || date > today.plusDays(DAYS_AHEAD)) return@mapNotNull null
                    CalendarEntry(d.item, ep, Episodes.label(d, ep), date)
                }
            }.sortedWith(compareBy({ it.date }, { it.item.title }, { it.episode.season }, { it.episode.number }))

        fun parseDate(released: String?, zone: ZoneId): LocalDate? {
            if (released.isNullOrBlank()) return null
            return runCatching { Instant.parse(released).atZone(zone).toLocalDate() }.getOrNull()
                ?: runCatching { OffsetDateTime.parse(released).atZoneSameInstant(zone).toLocalDate() }.getOrNull()
                ?: runCatching { LocalDate.parse(released.take(10)) }.getOrNull()
        }
    }
}

private val dayFormat = DateTimeFormatter.ofPattern("EEE d MMM")

/** "Today", "Tomorrow", "Yesterday" or "Wed 24 Dec". */
fun calendarDay(date: LocalDate, today: LocalDate = LocalDate.now()): String = when (date) {
    today -> "Today"
    today.plusDays(1) -> "Tomorrow"
    today.minusDays(1) -> "Yesterday"
    else -> date.format(dayFormat)
}
