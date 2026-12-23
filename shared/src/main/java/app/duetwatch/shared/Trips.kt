package app.duetwatch.shared

import java.time.LocalTime
import java.time.OffsetDateTime
import java.util.Locale

/** Both times are in the offset Duet wrote, and are shown as the wall time there. */
data class Leg(val from: String, val to: String, val departs: OffsetDateTime, val arrives: OffsetDateTime, val carrier: String?)

/** The legs of one block. */
data class Route(val legs: List<Leg>)

data class Stop(val name: String, val lat: Double, val lon: Double, val time: LocalTime?)

data class StopDay(val title: String, val stops: List<Stop>)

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

/** One [StopDay] per title, in the order Duet wrote them; a repeated stop counts once. */
fun mergeStops(days: List<StopDay>): List<StopDay> = days.groupBy { it.title }
    .map { (title, same) -> StopDay(title, same.flatMap { it.stops }.distinct()) }

val Stop.mapUrl: String get() = "https://www.google.com/maps/search/?api=1&query=" + String.format(Locale.US, "%.6f,%.6f", lat, lon)
