package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import app.duetwatch.wear.tile.TILE_MAX_CHARS
import app.duetwatch.wear.tile.latestDuetText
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

    @Test fun blankIsNoText() = assertNull(PhoneState(messages = listOf(msg("1", "  \n", false))).latestDuetText())

    @Test fun longTextIsCutWithoutSplittingAnEmoji() {
        val text = "a".repeat(TILE_MAX_CHARS - 1) + "😀😀"
        val out = PhoneState(messages = listOf(msg("1", text, false))).latestDuetText()!!
        assertEquals("a".repeat(TILE_MAX_CHARS - 1) + "…", out)
    }
}
