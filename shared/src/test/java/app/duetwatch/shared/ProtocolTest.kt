package app.duetwatch.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ProtocolTest {
    private fun msg(id: String, text: String = id, status: Status = Status.RECEIVED) =
        ChatMessage(id, text, fromUser = false, timeMillis = 1L, status = status)

    @Test fun appendedAddsInOrder() {
        assertEquals(listOf("a", "b"), listOf(msg("a")).appended(msg("b")).map { it.id })
    }

    @Test fun appendedReplacesSameIdInPlace() {
        val out = listOf(msg("a"), msg("b")).appended(msg("a", "new", Status.SENT))
        assertEquals(listOf("a", "b"), out.map { it.id })
        assertEquals("new", out[0].text)
        assertEquals(Status.SENT, out[0].status)
    }

    @Test fun appendedKeepsNewest20() {
        val out = (1..25).fold(emptyList<ChatMessage>()) { l, i -> l.appended(msg("m$i")) }
        assertEquals(Protocol.MAX_MESSAGES, out.size)
        assertEquals("m6", out.first().id)
        assertEquals("m25", out.last().id)
    }

    @Test fun appendedTruncatesLongTextWithEllipsis() {
        val out = emptyList<ChatMessage>().appended(msg("a", "x".repeat(5000)))
        assertEquals(Protocol.MAX_TEXT_CHARS, out[0].text.length)
        assertEquals('…', out[0].text.last())
    }

    @Test fun appendedLeavesTextAtLimitAlone() {
        val text = "x".repeat(Protocol.MAX_TEXT_CHARS)
        assertEquals(text, emptyList<ChatMessage>().appended(msg("a", text))[0].text)
    }

    @Test fun phoneStateRoundTrip() {
        val s = PhoneState(
            messages = listOf(
                ChatMessage("1", "hello", false, 100L, Status.RECEIVED),
                ChatMessage("2", "hi there", true, 200L, Status.NEEDS_PHONE),
            ),
            listenerEnabled = true,
            duetPackageSet = true,
            canReply = true,
        )
        assertEquals(s, s.toDataMap().toPhoneState())
    }

    @Test fun emptyPhoneStateRoundTrip() {
        assertEquals(PhoneState(), PhoneState().toDataMap().toPhoneState())
    }

    @Test fun sendRequestRoundTrip() {
        val r = SendRequest("id-1", "what's up")
        assertEquals(r, r.toBytes().toSendRequest())
    }

    @Test fun garbageBytesGiveNull() {
        assertNull(byteArrayOf(1, 2, 3, 4, 5).toSendRequest())
        assertNull(ByteArray(0).toSendRequest())
        assertNull("not a datamap at all".toByteArray().toSendRequest())
    }

    @Test fun validBytesNotNull() {
        assertNotNull(SendRequest("a", "b").toBytes().toSendRequest())
    }

    @Test fun twentyMaxLengthMessagesStayUnder100KB() {
        val msgs = (1..20).fold(emptyList<ChatMessage>()) { l, i -> l.appended(msg("m$i", "x".repeat(6000))) }
        assertEquals(true, PhoneState(messages = msgs).toDataMap().toByteArray().size < 100_000)
    }
}
