package app.duetwatch.shared

import java.net.URLEncoder
import java.time.LocalTime
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Both times are in the offset Duet wrote, and are shown as the wall time there. */
data class Leg(val from: String, val to: String, val departs: OffsetDateTime, val arrives: OffsetDateTime, val carrier: String?)

/** The legs of one block. */
data class Route(val legs: List<Leg>) {
    val label get() = (legs.first().carrier?.let { "$it, " } ?: "") + "${legs.first().from} to ${legs.last().to}"
}

/** Dates from the departure's to the arrival's, each at its own place: below 0 across the date line. */
val Leg.daysLater: Long get() = ChronoUnit.DAYS.between(departs.toLocalDate(), arrives.toLocalDate())

/** A leg as TalkBack reads it, one sentence. */
fun Leg.spoken(is24Hour: Boolean): String {
    val later = when (daysLater) {
        0L -> ""
        1L -> " the next day"
        -1L -> " the day before"
        else -> " $daysLater days later"
    }
    return (carrier?.let { "$it, " } ?: "") + "$from to $to, leaves ${departs.toLocalTime().clock(is24Hour)}, " +
        "arrives ${arrives.toLocalTime().clock(is24Hour)}$later."
}

data class Stop(val name: String, val lat: Double, val lon: Double, val time: LocalTime?)

data class StopDay(val title: String, val stops: List<Stop>) {
    val label get() = title + stops.size.let { if (it == 1) ", 1 place" else ", $it places" }
}

private val LEG = Regex("""(.+) (\S+) > (.+) (\S+)""")
private val STOP = Regex("""(.+) @ (-?\d+(?:\.\d+)?), ?(-?\d+(?:\.\d+)?)(?: (\d\d?:\d\d))?""")

/** `[[route carrier: from 2026-12-28T09:30-05:00 > to 2026-12-28T11:45-05:00 | ...]]`, the carrier optional. */
fun route(block: Block): Route? = runCatching {
    Route(
        block.items.map { item ->
            val (from, departs, to, arrives) = requireNotNull(LEG.matchEntire(item)).destructured
            val leg = Leg(from, to, OffsetDateTime.parse(departs), OffsetDateTime.parse(arrives), block.head.ifEmpty { null })
            // As instants: flying west may land at an earlier local time.
            require(!leg.departs.isAfter(leg.arrives))
            require(leg.departs.year in YEARS && leg.arrives.year in YEARS)
            require(" > " !in from) // three places in a row: when the middle one is left again is not said
            leg
        },
    )
}.getOrNull()

/** `[[places title: name @ lat,lon 10:00 | ...]]`, the time optional. */
fun places(block: Block): StopDay? = runCatching {
    require(block.head.isNotEmpty())
    StopDay(
        block.head,
        block.items.map { item ->
            val (name, lat, lon, time) = requireNotNull(STOP.matchEntire(item)).destructured
            val stop = Stop(name, lat.toDouble(), lon.toDouble(), time.ifEmpty { null }?.let { LocalTime.parse(it, WALL_TIME) })
            require(stop.lat in -90.0..90.0 && stop.lon in -180.0..180.0)
            stop
        },
    )
}.getOrNull()

/** The legs of a turn by departure; a repeated one counts once. */
fun mergeLegs(routes: List<Route>): List<Leg> = routes.flatMap { it.legs }.distinct().sortedBy { it.departs.toInstant() }

/** One [StopDay] per title, in the order Duet wrote them; a stop repeated from an earlier line counts once. */
fun mergeStops(days: List<StopDay>): List<StopDay> = days.groupBy { it.title }
    .map { (title, same) -> StopDay(title, same.fold(emptyList()) { all, day -> all + (day.stops - all.toSet()) }) }

/** A search for the name around the place: Duet knows coordinates by heart, and they can be a few streets off. */
val Stop.mapUrl: String get() = "https://www.google.com/maps/search/${URLEncoder.encode(name, "UTF-8").replace("+", "%20")}/" +
    String.format(Locale.US, "@%.6f,%.6f,15z", lat, lon)
