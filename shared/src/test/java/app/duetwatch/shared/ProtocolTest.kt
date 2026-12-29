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

    @Test fun appendedKeepsNewest60() {
        val out = (1..65).fold(emptyList<ChatMessage>()) { l, i -> l.appended(msg("m$i")) }
        assertEquals(Protocol.MAX_MESSAGES, out.size)
        assertEquals("m6", out.first().id)
        assertEquals("m65", out.last().id)
    }

    @Test fun longMessagesPushTheOldestOutBeforeTheDataItemIsFull() {
        val out = (1..60).fold(emptyList<ChatMessage>()) { l, i -> l.appended(msg("m$i", "x".repeat(Protocol.MAX_TEXT_BYTES))) }
        assertEquals((40..60).map { "m$it" }, out.map { it.id }.takeLast(21))
        assertEquals(21, out.size) // 21 of 4,200 bytes fit in 90,000
        assertEquals(true, PhoneState(messages = out).toDataMap().toByteArray().size < 100_000)
    }

    @Test fun appendedTruncatesLongTextWithEllipsis() {
        val out = emptyList<ChatMessage>().appended(msg("a", "x".repeat(5000)))
        assertEquals(Protocol.MAX_TEXT_BYTES, out[0].text.toByteArray().size)
        assertEquals('…', out[0].text.last())
    }

    @Test fun appendedTruncatesByUtf8BytesWithoutSplittingEmoji() {
        val text = emptyList<ChatMessage>().appended(msg("a", "x" + "😀".repeat(2000)))[0].text
        assertEquals(true, text.toByteArray().size <= Protocol.MAX_TEXT_BYTES)
        assertEquals(text, String(text.toByteArray())) // a split surrogate pair would not survive UTF-8
        assertEquals("😀…", text.takeLast(3))
    }

    @Test fun appendedLeavesTextAtLimitAlone() {
        val text = "x".repeat(Protocol.MAX_TEXT_BYTES)
        assertEquals(text, emptyList<ChatMessage>().appended(msg("a", text))[0].text)
    }

    @Test fun phoneStateRoundTrip() {
        val s = PhoneState(
            messages = listOf(
                ChatMessage("1", "hello", false, 100L, Status.RECEIVED),
                ChatMessage("2", "hi there", true, 200L, Status.NEEDS_PHONE),
                ChatMessage("3", "both", false, 300L, Status.RECEIVED, attachments = listOf(Attachment("Plan.pdf", "PDF"), Attachment("Notes", ""))),
            ),
            listenerEnabled = true,
            duetPackageSet = true,
            canReply = true,
            canLock = true,
            pauseEnds = true,
        )
        assertEquals(s, s.toDataMap().toPhoneState())
    }

    @Test fun cutSurvivesARoundTripAndIsFalseWhenAbsent() {
        val s = PhoneState(messages = listOf(msg("a").copy(cut = true)))
        val map = s.toDataMap()
        assertEquals(s, map.toPhoneState())
        map.getDataMapArrayList("messages")!![0].remove("cut") // as an older phone app writes it
        assertEquals(false, map.toPhoneState().messages[0].cut)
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

    @Test fun blankIdOrTextGivesNull() {
        assertNull(SendRequest("", "hi").toBytes().toSendRequest())
        assertNull(SendRequest("id", "  \n").toBytes().toSendRequest())
    }

    @Test fun unknownStatusFallsBackToReceived() {
        val map = PhoneState(messages = listOf(msg("a"))).toDataMap()
        map.getDataMapArrayList("messages")!![0].putString("status", "SOMETHING_NEW")
        assertEquals(Status.RECEIVED, map.toPhoneState().messages[0].status)
    }

    @Test fun maxLengthMessagesStayUnder100KB() {
        for (ch in listOf("x", "é", "漢", "😀")) {
            val msgs = (1..60).fold(emptyList<ChatMessage>()) { l, i -> l.appended(msg("m$i", ch.repeat(6000))) }
            assertEquals(ch, true, PhoneState(messages = msgs).toDataMap().toByteArray().size < 100_000)
        }
    }
}
