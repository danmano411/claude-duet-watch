package app.duetwatch.shared

import java.time.LocalDate
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Both ends are in the offset Duet wrote, and are shown as the wall time there. */
data class Event(val start: OffsetDateTime, val end: OffsetDateTime, val title: String, val place: String?)

/** [events] by start; the last may end on the next day. */
data class Day(val date: LocalDate, val events: List<Event>)

private val ITEM = Regex("""(\d\d?:\d\d)-(\d\d?:\d\d) (.+)""")
private val TIME = DateTimeFormatter.ofPattern("H:mm")
private const val PLACE = " @ "

/** `[[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]]`, one day. */
fun parseSchedule(b: Block): Day? = runCatching {
    val (day, zone) = b.head.split(' ').also { require(it.size == 2) }
    val date = LocalDate.parse(day)
    val offset = ZoneOffset.of(zone)
    Day(date, b.items.map { event(it, date, offset) }.sorted())
}.getOrNull()

private fun event(item: String, date: LocalDate, offset: ZoneOffset): Event {
    val (from, to, what) = requireNotNull(ITEM.matchEntire(item)).destructured
    val start = date.atTime(LocalTime.parse(from, TIME))
    val end = date.atTime(LocalTime.parse(to, TIME))
    return Event(
        start.atOffset(offset),
        (if (end < start) end.plusDays(1) else end).atOffset(offset),
        title = what.substringBeforeLast(PLACE),
        place = what.substringAfterLast(PLACE, "").ifEmpty { null },
    )
}

private fun List<Event>.sorted() = sortedBy { it.start.toLocalDateTime() }

/** One [Day] per date, in order: a long day comes as several blocks, and a repeated one counts once. */
fun mergeDays(days: List<Day>): List<Day> = days.groupBy { it.date }.toSortedMap()
    .map { (date, same) -> Day(date, same.flatMap { it.events }.distinct().sorted()) }
