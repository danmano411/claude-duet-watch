package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import app.duetwatch.wear.tile.TILE_MAX_CHARS
import app.duetwatch.wear.tile.TileLine
import app.duetwatch.wear.tile.latestDuetText
import app.duetwatch.wear.tile.tileLine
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
}
