package app.materialbox.data

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Library → History: entries under the day they were watched, in the order given (newest first). */
fun historyDays(entries: List<WatchEntry>, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): List<Pair<String, List<WatchEntry>>> =
    entries.groupBy { Instant.ofEpochMilli(it.updatedAt).atZone(zone).toLocalDate() }.map { (day, list) ->
        when (day) {
            today -> "Today"
            today.minusDays(1) -> "Yesterday"
            else -> day.format(DateTimeFormatter.ofPattern(if (day.year == today.year) "EEEE, d MMMM" else "d MMMM yyyy"))
        } to list
    }

/** "S1 · E3 · Finished · 21:40". */
fun historyLine(e: WatchEntry, zone: ZoneId = ZoneId.systemDefault()): String = listOfNotNull(
    e.episodeLabel.takeIf { it.isNotBlank() && it != "Movie" },
    if (e.progress >= LibraryRepository.WATCHED_AT) "Finished" else "${(e.progress * 100).toInt()}%",
    Instant.ofEpochMilli(e.updatedAt).atZone(zone).format(DateTimeFormatter.ofPattern("HH:mm")),
).joinToString(" · ")
