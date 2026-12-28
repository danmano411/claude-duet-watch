package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import app.duetwatch.wear.complication.countdownsAhead
import app.duetwatch.wear.tile.ScheduleRef
import app.duetwatch.wear.tile.TILE_MAX_CHARS
import app.duetwatch.wear.tile.TileLine
import app.duetwatch.wear.tile.latestDuetText
import app.duetwatch.wear.tile.linesAhead
import app.duetwatch.wear.tile.tileLine
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LatestMessageTest {
    private fun msg(id: String, text: String, fromUser: Boolean) =
        ChatMessage(id, text, fromUser, 0L, if (fromUser) Status.SENT else Status.RECEIVED)

    @Test fun emptyHasNoText() = assertNull(PhoneState().latestDuetText())

    @Test fun userMessagesAreSkipped() {
        val s = PhoneState(messages = listOf(msg("1", "old answer", false), msg("2", "my question", true)))
        assertEquals("old answer", s.latestDuetText())
    }

    @Test fun onlyUserMessagesHasNoText() = assertNull(PhoneState(messages = listOf(msg("1", "hi", true))).latestDuetText())

    @Test fun chipsInAMessageOfTheirOwnDoNotHideTheAnswer() = assertEquals(
        "Which day?", PhoneState(messages = listOf(msg("1", "Which day?", false), msg("2", "[[chips: Tue | Fri]]", false))).latestDuetText(),
    )

    @Test fun chipsAloneDoNotBringBackAnOlderAnswer() = assertEquals(
        "2 reply choices",
        PhoneState(messages = listOf(msg("1", "Old.", false), msg("2", "And now?", true), msg("3", "[[chips: Tue | Fri]]", false))).latestDuetText(),
    )

    @Test fun blankIsNoText() = assertNull(PhoneState(messages = listOf(msg("1", "  \n", false))).latestDuetText())

    @Test fun aBlockIsItsLabelOnTheTile() {
        val s = PhoneState(messages = listOf(msg("1", "Which day? [[chips: Tue | Thu]]", false)))
        assertEquals("Which day?\n2 reply choices", s.latestDuetText())
    }

    @Test fun longTextIsCutWithoutSplittingAnEmoji() {
        val text = "a".repeat(TILE_MAX_CHARS - 1) + "😀😀"
        val out = PhoneState(messages = listOf(msg("1", text, false))).latestDuetText()!!
        assertEquals("a".repeat(TILE_MAX_CHARS - 1) + "…", out)
    }

    private val ready = PhoneState(listenerEnabled = true, duetPackageSet = true)

    @Test fun tileShowsReadFailureFirst() = assertEquals(TileLine("Can't reach phone", true), tileLine(ready, readFailed = true))

    @Test fun tileNeverWrittenIsEmpty() = assertEquals(TileLine("No messages yet", true), tileLine(null, false))

    @Test fun tileAsksForSetupEvenWithOldMessages() {
        val old = listOf(msg("1", "hi", false))
        assertEquals(TileLine("Finish setup on phone", true), tileLine(ready.copy(listenerEnabled = false, messages = old), false))
        assertEquals(TileLine("Finish setup on phone", true), tileLine(ready.copy(duetPackageSet = false, messages = old), false))
    }

    @Test fun tileShowsLatestWhenReady() {
        assertEquals(TileLine("yo", false), tileLine(ready.copy(messages = listOf(msg("1", "yo", false))), false))
        assertEquals(TileLine("No messages yet", true), tileLine(ready, false))
    }

    private val now = Instant.parse("2026-12-28T12:00:00Z")
    private val boarding = "[[countdown Boarding: 2026-12-28T09:30-05:00]]" // 14:30Z
    private val gone = "[[countdown Gym: 2026-12-28T11:00Z]]"
    private fun thread(vararg texts: String) =
        ready.copy(messages = texts.mapIndexed { i, t -> msg("$i", t.removePrefix("me:"), t.startsWith("me:")) })

    @Test fun tileShowsTheNewestTurnsProgressOrCountdown() {
        fun tile(vararg texts: String) = tileLine(thread(*texts), false, now).text
        assertEquals("Reading goal, 40%", tile("Well done.", "[[progress Reading goal: 12 / 30]]", "Keep going."))
        assertEquals("Boarding, 9:30 AM", tile(boarding, "Have a good flight.", "me:thanks"))
        assertEquals("Run, 50%", tile(boarding, "[[progress Run: 1 / 2]]")) // the newest of the two
        assertEquals("Boarding, 9:30 AM", tile(boarding, gone)) // one that has ended does not count
        assertEquals("Anything else?", tile(boarding, "me:no", "Anything else?")) // an older turn's
    }

    @Test fun anEndedCountdownFallsBackToTheText() {
        assertEquals("See you there.", tileLine(thread(gone, "See you there."), false, now).text)
        assertEquals(TileLine("Gym, 11:00 AM", false, Instant.parse("2026-12-29T00:00:00Z")), tileLine(thread(gone), false, now)) // then it needs its day
    }

    @Test fun tileIsDrawnAgainWhenItsCountdownEnds() {
        assertEquals(Instant.parse("2026-12-28T14:30:00Z"), tileLine(thread(boarding), false, now).until)
        assertNull(tileLine(thread("[[progress Run: 1 / 2]]"), false, now).until)
    }

    @Test fun tileReadsACardAsItsSentence() {
        assertEquals("Flight DL123: Gate B12.", tileLine(thread("[[card Flight DL123: Gate = B12]]"), false, now).text)
    }

    @Test fun tileNamesTheDayOfACountdownThatIsNotTodayUntilItIs() {
        val line = tileLine(thread("[[countdown Trip: 2026-12-30T21:30Z]]"), false, now, is24Hour = true)
        assertEquals("Trip, Wed 21:30", line.text)
        assertEquals(Instant.parse("2026-12-29T00:00:00Z"), line.until) // "Wed" is drawn again as the days pass
    }

    // 09:30-10:45 and 14:00-15:00 at -05:00; [now] is 07:00 there.
    private val classes = "[[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]]"
    private fun at(time: String) = Instant.parse("2026-12-28T$time:00-05:00")
    private val today = ScheduleRef("0", 0)

    @Test fun tileShowsTheEventOnNowOrNext() {
        fun tile(time: String) = tileLine(thread(classes), false, at(time))
        assertEquals(TileLine("Next: 9:30 AM CS 2110", false, at("09:30"), "Room 4", today), tile("07:00"))
        assertEquals(TileLine("Now: CS 2110 until 10:45 AM", false, at("10:45"), "Room 4", today), tile("10:00"))
        assertEquals(TileLine("Next: 2:00 PM Review", false, at("14:00"), schedule = today), tile("12:00"))
        assertEquals(TileLine("Mon, 2 events", false), tile("15:00")) // all ended
        assertEquals("Now: Review until 15:00", tileLine(thread(classes), false, at("14:30"), is24Hour = true).text)
        // A long title gives way to the time it ends.
        val long = thread("[[schedule 2026-12-28 -05:00: 09:30-10:45 ${"Standup ".repeat(9)}]]")
        assertEquals("Now: ${"Standup ".repeat(9).take(36)}… until 10:45 AM", tileLine(long, false, at("10:00")).text)
    }

    @Test fun tileShowsTheEventStartedLastOfThoseOnAtOnce() {
        val s = thread("[[schedule 2026-12-28 -05:00: 09:00-12:00 Lab | 10:00-11:00 Call]]")
        assertEquals(TileLine("Now: Lab until 12:00 PM", false, at("10:00"), schedule = today), tileLine(s, false, at("09:00")))
        assertEquals("Now: Call until 11:00 AM", tileLine(s, false, at("10:30")).text)
    }

    @Test fun tileFollowsAnEventOverMidnight() {
        val s = thread("[[schedule 2026-12-27 -05:00: 23:00-01:00 Party]]")
        assertEquals(TileLine("Now: Party until 1:00 AM", false, at("01:00"), schedule = today), tileLine(s, false, at("00:30")))
    }

    @Test fun tileNamesTheDayOfAScheduleThatIsNotToday() {
        val s = thread("[[schedule 2026-12-29 -05:00: 09:00-10:00 Dentist @ Main St | 11:00-12:00 Gym]]")
        val midnight = Instant.parse("2026-12-29T05:00:00Z")
        assertEquals(TileLine("Tue: Dentist", false, midnight, "Main St", today), tileLine(s, false, at("23:00")))
        assertEquals("Next: 9:00 AM Dentist", tileLine(s, false, midnight).text)
    }

    @Test fun tileTellsTodayAndTimeInTheOffsetDuetWrote() {
        val tokyo = thread("[[schedule 2026-12-29 +09:00: 08:00-09:00 Standup]]") // 23:00Z on the 28th
        assertEquals("Next: 8:00 AM Standup", tileLine(tokyo, false, Instant.parse("2026-12-28T16:00:00Z")).text) // already the 29th there
        assertEquals("Tue: Standup", tileLine(tokyo, false, Instant.parse("2026-12-28T14:00:00Z")).text)
    }

    @Test fun tileOpensTheBlockOfTheShownDayInTheNewestTurn() {
        val tomorrow = "[[schedule 2026-12-29 -05:00: 09:00-10:00 Dentist]]"
        val s = thread("$tomorrow $classes", "Anything else?")
        assertEquals(ScheduleRef("0", 1), tileLine(s, false, at("07:00")).schedule)
        assertEquals(ScheduleRef("0", 0), tileLine(s, false, at("16:00")).schedule)
        assertEquals(TileLine("ok", false), tileLine(thread(classes, "me:thanks", "ok"), false, at("07:00"))) // an older turn's
    }

    @Test fun aMeterWinsOverAScheduleUntilItEnds() {
        val s = thread("$classes [[countdown Boarding: 2026-12-28T09:00-05:00]]")
        assertEquals(TileLine("Boarding, 9:00 AM", false, at("09:00")), tileLine(s, false, at("07:00")))
        assertEquals("Next: 9:30 AM CS 2110", tileLine(s, false, at("09:00")).text)
        assertEquals("Run, 50%", tileLine(thread("$classes [[progress Run: 1 / 2]]"), false, at("10:00")).text)
    }

    @Test fun theLinesAheadFollowTheDayWithoutThePhone() {
        fun lines(vararg texts: String) = linesAhead(thread(*texts), at("07:00")).map { it.text }
        assertEquals(
            listOf("Next: 9:30 AM CS 2110", "Now: CS 2110 until 10:45 AM", "Next: 2:00 PM Review", "Now: Review until 3:00 PM", "Mon, 2 events"),
            lines(classes),
        )
        assertEquals(listOf("Boarding, 9:30 AM", "See you there."), lines(boarding, "See you there.").take(2))
        assertEquals(listOf("yo"), lines("yo"))
        assertEquals(listOf(TileLine("No messages yet", true)), linesAhead(null, now))
    }

    @Test fun theLinesAheadOfAFarCountdownHaveAnEnd() {
        val lines = linesAhead(thread("[[countdown Trip: 2027-12-30T21:30Z]]"), now)
        assertEquals(32, lines.size)
        assertEquals(lines.map { it.until }.distinct(), lines.map { it.until }) // each takes over from the one before
    }

    @Test fun theCountdownsStillAheadComeSoonestFirst() {
        val s = thread(
            "[[countdown Later: 2026-12-29T09:00Z]]", gone, "me:[[countdown Mine: 2026-12-28T13:00Z]]",
            "Soon: $boarding", boarding, "[[countdown Same moment: 2026-12-28T14:30Z]]",
        )
        assertEquals(listOf("Boarding", "Later"), s.countdownsAhead(now).map { it.label })
        assertEquals(emptyList<String>(), thread("no countdown").countdownsAhead(now).map { it.label })
    }
}
