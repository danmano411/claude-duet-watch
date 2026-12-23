package app.duetwatch.shared

import java.time.Instant
import java.time.OffsetDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class CardsTest {
    private fun value(text: String) = (parts(text).singleOrNull() as? Part.Drawn)?.value
    private val morning = Instant.parse("2026-12-28T12:00:00Z")
    private fun label(text: String) = blockLabel(parts(text).single() as Part.Drawn, now = morning)
    private fun allText(vararg texts: String) = texts.forEach { assertEquals(it, listOf(Part.Prose(it)), parts(it)) }

    @Test fun aCardHasATitleAndUpToFourRows() {
        assertEquals(Card("Flight DL123", listOf("Gate" to "B12", "Seat" to "14C")), value("[[card Flight DL123: Gate = B12 | Seat = 14C]]"))
        assertEquals(4, (value("[[card T: a = 1 | b = 2 | c = 3 | d = 4]]") as Card).rows.size)
        allText(
            "[[card T: a = 1 | b = 2 | c = 3 | d = 4 | e = 5]]",
            "[[card: Gate = B12]]", // no title
            "[[card T: Gate B12]]", // no =
            "[[card T: Gate = B12 | Seat]]",
            "[[card T: = B12]]",
            "[[card T: Gate = ]]",
            "[[card T: a = b = c]]",
        )
    }

    @Test fun progressIsAValueOfAMaximumAboveZeroAndIsClamped() {
        assertEquals(Progress("Reading goal", 12.0, 30.0), value("[[progress Reading goal: 12 / 30]]"))
        assertEquals(Progress("Run", 2.5, 5.0), value("[[progress Run: 2.5 / 5]]"))
        assertEquals(Progress("Over", 30.0, 30.0), value("[[progress Over: 45 / 30]]"))
        assertEquals(Progress("Under", 0.0, 30.0), value("[[progress Under: -2 / 30]]"))
        allText(
            "[[progress Zero: 1 / 0]]",
            "[[progress Minus: 1 / -3]]",
            "[[progress: 1 / 3]]",
            "[[progress Words: one / 3]]",
            "[[progress Alone: 12]]",
            "[[progress Three: 1 / 2 / 3]]",
            "[[progress Two: 1 / 2 | 2 / 3]]",
            "[[progress Odd: NaN / 3]]",
            "[[progress Odd: 1 / Infinity]]",
        )
    }

    @Test fun aCountdownNeedsATimeWithItsOffset() {
        assertEquals(Countdown("Boarding", OffsetDateTime.parse("2026-12-28T09:30-05:00")), value("[[countdown Boarding: 2026-12-28T09:30-05:00]]"))
        allText(
            "[[countdown Boarding: 2026-12-28T09:30]]",
            "[[countdown Boarding: 09:30]]",
            "[[countdown Trip: +300000000-01-01T00:00Z]]",
            "[[countdown: 2026-12-28T09:30-05:00]]",
            "[[countdown Two: 2026-12-28T09:30Z | 2026-12-29T09:30Z]]",
        )
    }

    @Test fun eachHasALabelForWhereItCannotBeDrawn() {
        assertEquals("Flight DL123", label("[[card Flight DL123: Gate = B12]]"))
        assertEquals("Reading goal, 40%", label("[[progress Reading goal: 12 / 30]]"))
        assertEquals("Almost, 99%", label("[[progress Almost: 299 / 300]]")) // never 100 before it is
        assertEquals("Met, 100%", label("[[progress Met: 5.19 / 5.19]]"))
        assertEquals("Run, 23%", label("[[progress Run: 2.3 / 10]]"))
        assertEquals("Huge, 10%", label("[[progress Huge: 1e307 / 1e308]]"))
        assertEquals("Boarding, 9:30 AM", label("[[countdown Boarding: 2026-12-28T09:30-05:00]]")) // the time as written
        assertEquals("Gym, 6:05 PM", label("[[countdown Gym: 2026-12-28T18:05+02:00]]"))
    }

    @Test fun aCountdownThatIsNotTodayNamesItsDay() {
        fun at(time: String, now: String = "2026-12-28T12:00:00Z", is24Hour: Boolean = false) =
            (value("[[countdown x: $time]]") as Countdown).whenText(Instant.parse(now), is24Hour)
        assertEquals("9:30 AM", at("2026-12-28T09:30-05:00"))
        assertEquals("21:30", at("2026-12-28T21:30-05:00", is24Hour = true))
        assertEquals("Tue 9:30 AM", at("2026-12-29T09:30-05:00"))
        assertEquals("Sun 09:30", at("2027-01-03T09:30-05:00", is24Hour = true)) // six days on
        assertEquals("Jan 4 9:30 AM", at("2027-01-04T09:30-05:00")) // a week on, a weekday would mislead
        assertEquals("Dec 27 9:30 AM", at("2026-12-27T09:30-05:00")) // as it would for a day gone by
        assertEquals("Dec 25, 2028 9:30 AM", at("2028-12-25T09:30-05:00"))
        // Today is the date where the time was written: 02:00Z is still the 27th at -05:00.
        assertEquals("Mon 9:30 AM", at("2026-12-28T09:30-05:00", now = "2026-12-28T02:00:00Z"))
    }

    @Test fun aCardIsSpokenAsDuetsOwnSentence() {
        fun spoken(text: String) = ChatMessage("a", text, false, 0L, Status.RECEIVED).proseText(morning)
        assertEquals("Flight DL123: Gate B12, Seat 14C.", spoken("[[card Flight DL123: Gate = B12 | Seat = 14C]]"))
        assertEquals("Here.\nT: Note Done.\nRun, 50%", spoken("Here. [[card T: Note = Done.]] [[progress Run: 1 / 2]]"))
        assertEquals("x, Tue 21:30", ChatMessage("a", "[[countdown x: 2026-12-29T21:30Z]]", false, 0L, Status.RECEIVED).proseText(morning, is24Hour = true))
    }

    @Test fun remainingTimeGetsFinerAsItRunsOut() {
        val now = Instant.parse("2026-12-28T00:00:00Z")
        fun left(millis: Long) = remaining(now.plusMillis(millis), now)
        fun s(seconds: Long) = left(seconds * 1000)
        assertEquals("2 d 3 h", s(2 * 86400 + 3 * 3600 + 59 * 60))
        assertEquals("1 d 0 h", s(86400))
        assertEquals("23 h 59 min", s(86400 - 1))
        assertEquals("1 h 05 min", s(3900))
        assertEquals("1 h 00 min", s(3600))
        assertEquals("59:59", s(3599))
        assertEquals("4:59", s(299))
        assertEquals("0:01", s(1))
        assertEquals("0:01", left(1)) // part of a second is still to go
        assertEquals("Ended", s(0))
        assertEquals("Ended", s(-5))
    }
}
