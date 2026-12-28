package app.duetwatch.shared

import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScheduleTest {
    private fun parse(line: String) = (parts(line).single() as? Part.Drawn)?.value as Day?

    private fun event(start: String, end: String, title: String, place: String? = null) =
        Event(OffsetDateTime.parse(start), OffsetDateTime.parse(end), title, place)

    /** At -05:00 on the 28th; the end may be on the 29th. */
    private fun at(start: String, end: String, title: String = "$start-$end") =
        event("2026-12-28T$start-05:00", "2026-12-28T$end-05:00", title)

    @Test fun aDayOfEventsInItsOwnOffset() {
        assertEquals(
            Day(
                LocalDate.parse("2026-12-28"),
                listOf(
                    event("2026-12-28T09:30-05:00", "2026-12-28T10:45-05:00", "CS 2110", "Room 4"),
                    event("2026-12-28T14:00-05:00", "2026-12-28T15:00-05:00", "Review"),
                ),
            ),
            parse("[[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]]"),
        )
    }

    @Test fun eventsAreSortedByStart() {
        assertEquals(listOf("a", "b", "c"), parse("[[schedule 2026-12-28 Z: 14:00-15:00 c | 8:05-9:00 a | 09:00-09:15 b]]")!!.events.map { it.title })
    }

    @Test fun anEndBeforeItsStartIsTheNextDay() {
        assertEquals(
            listOf(
                event("2026-12-31T22:00+05:30", "2027-01-01T01:30+05:30", "Party"),
                event("2026-12-31T23:00+05:30", "2027-01-01T00:00+05:30", "Call"),
            ),
            parse("[[schedule 2026-12-31 +05:30: 22:00-01:30 Party | 23:00-24:00 Call]]")!!.events,
        )
    }

    @Test fun theLastAtSplitsOffThePlace() {
        val events = parse("[[schedule 2026-12-28 -05:00: 09:00-10:00 Lunch @ Sam's @ Midtown | 10:00-11:00 Mail sam@example.com]]")!!.events
        assertEquals(listOf("Lunch @ Sam's" to "Midtown", "Mail sam@example.com" to null), events.map { it.title to it.place })
    }

    @Test fun aDashMayBeLongOrHaveSpaces() {
        val events = parse("[[schedule 2026-12-28 -05:00: 09:00 - 10:00 a | 10:00\u201311:00 b]]")!!.events
        assertEquals(listOf("a", "b"), events.map { it.title })
    }

    @Test fun aMalformedScheduleStaysText() {
        for (body in listOf(
            ": 09:00-10:00 a", // no day
            " 2026-12-28: 09:00-10:00 a", // no offset
            " 2026-02-30 -05:00: 09:00-10:00 a",
            " 2026-12-28 -25:00: 09:00-10:00 a",
            " +300000000-12-31 -05:00: 09:00-10:00 a",
            " 2026-12-28 -05:00: 09:00 a", // no end
            " 2026-12-28 -05:00: 09:00-10:00", // no title
            " 2026-12-28 -05:00: 09:00-10:60 a",
            " 2026-12-28 -05:00: 09:00-10:00 a | nothing else", // one bad item: better read than half drawn
        )) assertEquals(listOf(Part.Prose("[[schedule$body]]")), parts("[[schedule$body]]"))
    }

    @Test fun blocksOfOneDayAreOneDay() {
        val a = at("09:00", "10:00")
        val b = at("08:00", "09:00")
        val other = event("2026-12-27T09:00-05:00", "2026-12-27T10:00-05:00", "x")
        val day = LocalDate.parse("2026-12-28")
        assertEquals(
            listOf(Day(LocalDate.parse("2026-12-27"), listOf(other)), Day(day, listOf(b, a))),
            mergeDays(listOf(Day(day, listOf(a)), Day(LocalDate.parse("2026-12-27"), listOf(other)), Day(day, listOf(b, a)))),
        )
    }

    private fun upcomingAt(time: String, vararg events: Event) =
        upcoming(listOf(Day(LocalDate.parse("2026-12-28"), events.toList())), Instant.parse("2026-12-28T$time:00-05:00"))

    private fun instant(time: String) = Instant.parse("2026-12-28T$time:00-05:00")

    @Test fun theEventOnNowOrNextTodayIsUpcoming() {
        val a = at("09:00", "10:00")
        val b = at("11:00", "12:00")
        assertEquals(Upcoming(a, Due.NEXT, instant("09:00")), upcomingAt("08:00", a, b))
        assertEquals(Upcoming(a, Due.NOW, instant("10:00")), upcomingAt("09:00", a, b))
        assertEquals(Upcoming(b, Due.NEXT, instant("11:00")), upcomingAt("10:00", a, b))
        assertNull(upcomingAt("12:00", a, b))
    }

    @Test fun ofEventsOnAtOnceTheLastStartedIsShownUntilTheNextBegins() {
        val long = at("09:00", "12:00")
        val short = at("10:00", "10:30")
        assertEquals(Upcoming(long, Due.NOW, instant("10:00")), upcomingAt("09:30", long, short))
        assertEquals(Upcoming(short, Due.NOW, instant("10:30")), upcomingAt("10:15", long, short))
        assertEquals(Upcoming(long, Due.NOW, instant("12:00")), upcomingAt("11:00", long, short))
    }

    // On a trip the days have different offsets: it is a new day in one of them before the other.
    @Test fun aLaterDayIsLookedAtAgainAtTheFirstMidnightOfAnyOffset() {
        fun day(date: String, offset: String, times: String) = parts("[[schedule $date $offset: $times]]").single().let { (it as Part.Drawn).value as Day }
        val here = day("2026-12-29", "-05:00", "09:00-10:00 Pack")
        val there = day("2026-12-30", "+09:00", "08:00-09:00 Breakfast")
        assertEquals(
            Upcoming(here.events[0], Due.LATER, Instant.parse("2026-12-28T15:00:00Z")),
            upcoming(listOf(there, here), Instant.parse("2026-12-28T14:00:00Z")),
        )
    }

    private fun lanesOf(vararg events: Event) = lanes(events.toList()).map { it.lane to it.lanes }

    @Test fun overlappingEventsShareTheWidth() {
        assertEquals(listOf(0 to 2, 1 to 2, 0 to 1), lanesOf(at("09:00", "10:00"), at("09:30", "10:30"), at("11:00", "12:00")))
    }

    @Test fun backToBackEventsHaveTheWholeWidth() {
        assertEquals(listOf(0 to 1, 0 to 1), lanesOf(at("09:00", "09:15"), at("09:15", "09:30")))
    }

    @Test fun aFreeLaneIsUsedAgain() {
        assertEquals(listOf(0 to 2, 1 to 2, 1 to 2), lanesOf(at("09:00", "12:00"), at("09:00", "10:00"), at("10:00", "11:00")))
    }

    // Drawn as a quarter of an hour, so that it can be read and tapped.
    @Test fun aVeryShortEventDoesNotLieOverTheNext() {
        assertEquals(listOf(0 to 2, 1 to 2), lanesOf(at("09:00", "09:05"), at("09:05", "09:30")))
    }
}
