package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import app.duetwatch.wear.complication.countdownsAhead
import app.duetwatch.wear.tile.TILE_MAX_CHARS
import app.duetwatch.wear.tile.TileLine
import app.duetwatch.wear.tile.latestDuetText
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

    @Test fun theCountdownsStillAheadComeSoonestFirst() {
        val s = thread(
            "[[countdown Later: 2026-12-29T09:00Z]]", gone, "me:[[countdown Mine: 2026-12-28T13:00Z]]",
            "Soon: $boarding", boarding, "[[countdown Same moment: 2026-12-28T14:30Z]]",
        )
        assertEquals(listOf("Boarding", "Later"), s.countdownsAhead(now).map { it.label })
        assertEquals(emptyList<String>(), thread("no countdown").countdownsAhead(now).map { it.label })
    }
}
