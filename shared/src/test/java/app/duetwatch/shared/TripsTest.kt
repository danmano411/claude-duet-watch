package app.duetwatch.shared

import java.time.LocalTime
import java.time.OffsetDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripsTest {
    private val out = "ATL 2026-12-28T09:30-05:00 > JFK 2026-12-28T11:45-05:00"
    private val on = "JFK 2026-12-28T13:00-05:00 > London Heathrow 2026-12-29T01:00Z"

    private fun routeOf(vararg items: String, head: String = "DL123") = route(Block("route", head, items.toList()))
    private fun day(vararg items: String, title: String = "Day 1") = places(Block("places", title, items.toList()))
    private fun at(time: String) = OffsetDateTime.parse(time)

    @Test fun aLegHasTwoPlacesAndTwoTimes() {
        assertEquals(
            Route(listOf(Leg("ATL", "JFK", at("2026-12-28T09:30-05:00"), at("2026-12-28T11:45-05:00"), "DL123"))),
            routeOf(out),
        )
        assertEquals("London Heathrow", routeOf(out, on)!!.legs[1].to)
        assertNull(routeOf(out, head = "")!!.legs.single().carrier)
    }

    @Test fun landingAtAnEarlierLocalTimeIsFineButArrivingBeforeLeavingIsNot() {
        assertEquals(1, routeOf("JFK 2026-12-28T12:00-05:00 > ORD 2026-12-28T11:30-06:00")!!.legs.size)
        assertNull(routeOf("ATL 2026-12-28T09:30-05:00 > JFK 2026-12-28T09:29-05:00"))
    }

    @Test fun oneBadLegSpoilsTheLine() {
        for (bad in listOf("ATL > JFK", "ATL 09:30 > JFK 11:45", "ATL 2026-12-28T09:30 > JFK 2026-12-28T11:45", "ATL 2026-12-28T09:30Z",
            "ATL 2026-12-28T09:30-05:00 > ORD 2026-12-28T11:45-06:00 > JFK 2026-12-28T15:45-05:00", // when does ORD to JFK leave?
            "A +999999999-12-31T23:59Z > B +999999999-12-31T23:59Z"))
            assertNull(bad, routeOf(out, bad))
    }

    @Test fun aStopHasCoordinatesAndMayHaveATime() {
        assertEquals(
            StopDay("Day 1", listOf(Stop("High Museum", 33.7901, -84.3856, LocalTime.of(10, 0)), Stop("Ponce City Market", 33.7726, -84.3655, null))),
            day("High Museum @ 33.7901,-84.3856 10:00", "Ponce City Market @ 33.7726, -84.3655"),
        )
        assertEquals("Cafe @ Five", day("Cafe @ Five @ 0,0 9:05")!!.stops.single().name)
    }

    @Test fun oneBadStopSpoilsTheLine() {
        for (bad in listOf("A @ 90.1,0", "A @ 0,180.5", "A @ -91,0", "A @ 1", "A @ x,y", "A", "@ 1,2", "A @ 1,2 25:00", "A @ 1,2 soon"))
            assertNull(bad, day("B @ 1,2", bad))
        assertNull(day("B @ 1,2", title = ""))
    }

    @Test fun aRouteIsLabelledByItsFirstAndLastPlace() {
        assertEquals("DL123, ATL to London Heathrow", routeOf(out, on)!!.label)
        assertEquals("ATL to JFK", routeOf(out, head = "")!!.label)
        assertEquals("DL123, ATL to JFK", (parts("[[route DL123: $out]]").single() as Part.Drawn).let { blockLabel(it) })
    }

    @Test fun aLegIsOneSentenceThatNamesALaterDay() {
        assertEquals("DL123, ATL to JFK, leaves 9:30 AM, arrives 11:45 AM.", routeOf(out)!!.legs.single().spoken(is24Hour = false))
        assertEquals("JFK to London Heathrow, leaves 13:00, arrives 01:00 the next day.", routeOf(on, head = "")!!.legs.single().spoken(is24Hour = true))
        assertEquals(-1, routeOf("HND 2026-12-29T01:00+09:00 > HNL 2026-12-28T13:00-10:00")!!.legs.single().daysLater)
    }

    @Test fun aDayOfPlacesIsLabelledByItsTitleAndCount() {
        fun label(text: String) = blockLabel(parts(text).single() as Part.Drawn)
        assertEquals("Day 1, 1 place", label("[[places Day 1: A @ 1,2]]"))
        assertEquals("Day 1, 3 places", label("[[places Day 1: A @ 1,2 | B @ 3,4 10:00 | C @ 5,6]]"))
    }

    @Test fun legsOfOneTurnAreJoinedByDeparture() {
        val legs = mergeLegs(listOf(routeOf(on)!!, routeOf(out)!!, routeOf(out)!!))
        assertEquals(listOf("ATL", "JFK"), legs.map { it.from })
    }

    @Test fun daysOfOneTurnAreJoinedInTheOrderWritten() {
        val days = mergeStops(listOf(day("A @ 1,2", title = "Sat")!!, day("B @ 1,2", title = "Fri")!!, day("A @ 1,2", "C @ 1,2", title = "Sat")!!))
        assertEquals(listOf("Sat" to listOf("A", "C"), "Fri" to listOf("B")), days.map { d -> d.title to d.stops.map { it.name } })
        assertEquals(3, mergeStops(listOf(day("Hotel @ 1,2", "Museum @ 3,4", "Hotel @ 1,2")!!)).single().stops.size) // there and back
    }

    @Test fun theMapUrlHasDotsInAnyLocale() {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals(
                "https://www.google.com/maps/search/High%20Museum%20%26%20Caf%C3%A9/@33.790100,-84.385600,15z",
                Stop("High Museum & Café", 33.7901, -84.3856, null).mapUrl,
            )
        } finally {
            Locale.setDefault(before)
        }
    }
}
