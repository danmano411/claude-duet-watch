package app.duetwatch.shared

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** Both ends are in the offset Duet wrote, and are shown as the wall time there. */
data class Event(val start: OffsetDateTime, val end: OffsetDateTime, val title: String, val place: String?)

/** [events] by start; the last may end on the next day. */
data class Day(val date: LocalDate, val events: List<Event>)

private val ITEM = Regex("""(\d\d?:\d\d) ?[-–] ?(\d\d?:\d\d) (.+)""")
internal val WALL_TIME = DateTimeFormatter.ofPattern("H:mm")
private const val PLACE = " @ "

/** `[[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]]`, one day. */
fun parseSchedule(b: Block): Day? = runCatching {
    val (day, zone) = b.head.split(' ').also { require(it.size == 2) }
    val date = LocalDate.parse(day).also { require(it.year in YEARS) }
    val offset = ZoneOffset.of(zone)
    Day(date, b.items.map { event(it, date, offset) }.sorted())
}.getOrNull()

private fun event(item: String, date: LocalDate, offset: ZoneOffset): Event {
    val (from, to, what) = requireNotNull(ITEM.matchEntire(item)).destructured
    val start = date.atTime(LocalTime.parse(from, WALL_TIME))
    val end = date.atTime(LocalTime.parse(to, WALL_TIME))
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

enum class Due { NOW, NEXT, LATER }

/** The one event to show: on [due] now, next today, or first of a later day. [until]: when that stops being so. */
data class Upcoming(val event: Event, val due: Due, val until: Instant)

/** Null once every event has ended. Today is told in each event's own offset. */
fun upcoming(days: List<Day>, now: Instant): Upcoming? {
    val events = mergeDays(days).flatMap { it.events }
    fun today(e: Event) = now.atOffset(e.start.offset).toLocalDate()
    val ahead = events.filter { it.start.toInstant() > now }
    val running = events.filter { it.start.toInstant() <= now && now < it.end.toInstant() }.maxByOrNull { it.start.toInstant() }
    if (running != null) {
        // One that begins before this one ends takes its place.
        val end = running.end.toInstant()
        return Upcoming(running, Due.NOW, ahead.minOfOrNull { it.start.toInstant() }?.let { minOf(it, end) } ?: end)
    }
    val next = ahead.filter { it.start.toLocalDate() == today(it) }.minByOrNull { it.start.toInstant() }
    if (next != null) return Upcoming(next, Due.NEXT, next.start.toInstant())
    // A new day in any of the offsets can bring one of the events to today.
    return ahead.minByOrNull { it.start.toInstant() }
        ?.let { first -> Upcoming(first, Due.LATER, ahead.minOf { today(it).plusDays(1).atStartOfDay().toInstant(it.start.offset) }) }
}

/** [event] is drawn in column [lane] of [lanes]. */
data class Lane(val event: Event, val lane: Int, val lanes: Int)

/** An event is drawn at least this long: one line of text, and enough to tap. */
const val SHORTEST_MINUTES = 15L

val Event.drawnEnd: LocalDateTime
    get() = maxOf(end.toLocalDateTime(), start.toLocalDateTime().plusMinutes(SHORTEST_MINUTES))

/** Events that overlap, directly or through others, share the width; each takes the first free lane. [events] are sorted. */
fun lanes(events: List<Event>): List<Lane> = buildList {
    val group = mutableListOf<Event>()
    val ends = mutableListOf<LocalDateTime>() // of the last event in each lane of the group
    val taken = mutableListOf<Int>()
    fun close() {
        group.forEachIndexed { i, e -> add(Lane(e, taken[i], ends.size)) }
        listOf(group, ends, taken).forEach { it.clear() }
    }
    for (e in events) {
        val start = e.start.toLocalDateTime()
        if (ends.all { it <= start }) close()
        val free = ends.indexOfFirst { it <= start }
        if (free < 0) ends += e.drawnEnd else ends[free] = e.drawnEnd
        taken += if (free < 0) ends.lastIndex else free
        group += e
    }
    close()
}
