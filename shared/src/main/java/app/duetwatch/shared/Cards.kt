package app.duetwatch.shared

import java.time.Instant
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** A title over 1 to 4 label and value rows. */
data class Card(val title: String, val rows: List<Pair<String, String>>)

/** [value] is between 0 and [max], which is above 0. */
data class Progress(val label: String, val value: Double, val max: Double) {
    /** Rounded down, so 100 means done; 2.3 of 10 is 22.999... to a computer, but not here. */
    val percent get() = (value / max * 100 + 1e-9).toInt()
}

data class Countdown(val label: String, val target: OffsetDateTime)

/** `[[card title: label = value | ...]]` */
fun card(block: Block): Card? {
    val rows = block.items.map { it.split(" = ") }
    if (block.head.isEmpty() || rows.size > 4 || rows.any { it.size != 2 }) return null
    return Card(block.head, rows.map { (label, value) -> label.trim() to value.trim() })
}

/** `[[progress label: value / max]]` */
fun progress(block: Block): Progress? {
    val numbers = block.items.singleOrNull()?.split('/')?.map { it.trim().toDoubleOrNull()?.takeIf(Double::isFinite) }
    if (block.head.isEmpty() || numbers?.size != 2) return null
    val value = numbers[0] ?: return null
    val max = numbers[1]?.takeIf { it > 0 } ?: return null
    return Progress(block.head, value.coerceIn(0.0, max), max)
}

/** Later ones break the clock's arithmetic. */
internal val YEARS = 1..9999

/** `[[countdown label: 2026-12-28T09:30-05:00]]`; the offset is required. */
fun countdown(block: Block): Countdown? {
    val time = block.items.singleOrNull() ?: return null
    if (block.head.isEmpty()) return null
    return runCatching { Countdown(block.head, OffsetDateTime.parse(time)) }.getOrNull()?.takeIf { it.target.year in YEARS }
}

private val CLOCK_12 = DateTimeFormatter.ofPattern("h:mm a", Locale.US)
private val CLOCK_24 = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val WEEKDAY = DateTimeFormatter.ofPattern("EEE ", Locale.US)
private val DATE = DateTimeFormatter.ofPattern("MMM d ", Locale.US)
private val DATE_AND_YEAR = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.US)

fun LocalTime.clock(is24Hour: Boolean): String = format(if (is24Hour) CLOCK_24 else CLOCK_12)

/** Days from today to the target's date, both told in the offset it was written in. */
fun Countdown.daysFrom(now: Instant): Long = ChronoUnit.DAYS.between(now.atOffset(target.offset).toLocalDate(), target.toLocalDate())

/** The time as it was written: with the weekday once it is not today, the date a week or more away. Half a year away it is the date with its year alone. */
fun Countdown.whenText(now: Instant, is24Hour: Boolean): String {
    val day = when (daysFrom(now)) {
        0L -> ""
        in 1L..6L -> target.format(WEEKDAY)
        in -180L..180L -> target.format(DATE)
        else -> return target.format(DATE_AND_YEAR)
    }
    return day + target.toLocalTime().clock(is24Hour)
}

/** Time left until [target]: "2 d 3 h", "1 h 05 min", "4:59", "Ended". Part of a second counts as one. */
fun remaining(target: Instant, now: Instant): String {
    val s = (target.toEpochMilli() - now.toEpochMilli() + 999).floorDiv(1000L)
    return when {
        s <= 0 -> "Ended"
        s >= 86_400 -> "${s / 86_400} d ${s % 86_400 / 3600} h"
        s >= 3600 -> "${s / 3600} h ${(s % 3600 / 60).toString().padStart(2, '0')} min"
        else -> "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
    }
}
