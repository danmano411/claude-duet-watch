package app.duetwatch.mobile

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StateLogicTest {
    private fun msg(id: String, text: String, fromUser: Boolean, time: Long = 1L, status: Status = Status.RECEIVED) =
        ChatMessage(id, text, fromUser, time, status)

    @Test fun repostedHistoryDoesNotDuplicate() {
        val history = listOf(msg("a", "hi", false), msg("b", "yo", false))
        val s = PhoneState().withIncoming(history).withIncoming(history + msg("c", "new", false))
        assertEquals(listOf("a", "b", "c"), s.messages.map { it.id })
    }

    @Test fun duetsNotSentNoticeFailsOnlyTheNewestRecentSend() {
        val old = msg("w1", "first", true, time = 1_000L, status = Status.SENT)
        val recent = msg("w2", "second", true, time = 500_000L, status = Status.SENT)
        val s = PhoneState(messages = listOf(old, recent, msg("a", "hi", false, time = 500_500L))).withLastSendFailed(now = 501_000L)
        assertEquals(listOf(Status.SENT, Status.FAILED, Status.RECEIVED), s.messages.map { it.status })
        val stale = PhoneState(messages = listOf(old)).withLastSendFailed(now = 501_000L)
        assertEquals(Status.SENT, stale.messages.single().status)
    }

    @Test fun echoOfWatchMessageAfterSendIsDropped() {
        val s = PhoneState(messages = listOf(msg("w1", "hello", true, status = Status.SENT)))
            .withIncoming(listOf(msg("echo", "hello", true)))
        assertEquals(listOf("w1"), s.messages.map { it.id })
    }

    @Test fun echoThatArrivesBeforeSendResultIsReplaced() {
        val s = PhoneState().withIncoming(listOf(msg("echo", "hello", true, time = 100L)))
            .withSent(msg("w1", "hello", true, time = 90L, status = Status.SENT))
        assertEquals(listOf("w1"), s.messages.map { it.id })
    }

    @Test fun echoStampedJustBeforeTheSendIsStillReplaced() {
        // Duet's clock (or its message time) can run a little behind the phone's send time.
        val s = PhoneState().withIncoming(listOf(msg("echo", "hello", true, time = 95_000L)))
            .withSent(msg("w1", "hello", true, time = 100_000L, status = Status.SENT))
        assertEquals(listOf("w1"), s.messages.map { it.id })
    }

    @Test fun olderSameTextUserMessageIsKept() {
        val s = PhoneState(messages = listOf(msg("old", "hello", true, time = 10L)))
            .withSent(msg("w1", "hello", true, time = 3 * 60_000L, status = Status.SENT))
        assertEquals(listOf("old", "w1"), s.messages.map { it.id })
    }

    @Test fun earlierWatchSendWithTheSameTextIsNotAnEcho() {
        val s = PhoneState(messages = listOf(msg("w1", "yes", true, time = 1_000L, status = Status.SENT)))
            .withSent(msg("w2", "yes", true, time = 30_000L, status = Status.SENT))
        assertEquals(listOf("w1", "w2"), s.messages.map { it.id })
    }

    @Test fun aRepeatedRequestIdReachesDuetOnlyOnce() = runBlocking {
        var state = PhoneState()
        val toDuet = mutableListOf<String>()
        val req = SendRequest("id0", "send the contract to Sam")
        suspend fun handle() = PhoneMessageService.sendOnce(req, { state }, { toDuet += it; Status.SENT }) { state = state.withSent(it) }
        assertEquals(Status.SENT, handle())
        assertNull(handle()) // the watch retried with the same id
        assertEquals(listOf("send the contract to Sam"), toDuet)
        assertEquals(listOf("id0"), state.messages.map { it.id })
    }

    @Test fun duetMessageWithSameTextAsSentIsNotAnEcho() {
        val s = PhoneState(messages = listOf(msg("w1", "ok", true, status = Status.SENT)))
            .withIncoming(listOf(msg("d1", "ok", false)))
        assertEquals(2, s.messages.size)
    }

    @Test fun sameTextFromUserLongAfterSendIsNotAnEcho() {
        val s = PhoneState(messages = listOf(msg("w1", "yes", true, time = 0L, status = Status.SENT)))
            .withIncoming(listOf(msg("typed", "yes", true, time = 3_000_000L)))
        assertEquals(listOf("w1", "typed"), s.messages.map { it.id })
    }

    @Test fun replayedHistoryLongAfterSendStillDedupsTheEcho() {
        // The echo keeps its own timestamp across re-posts, so a later replay must still match the SENT message.
        val echo = msg("echo", "hello", true, time = 1_050L)
        var s = PhoneState(messages = listOf(msg("w1", "hello", true, time = 1_000L, status = Status.SENT)))
        repeat(3) { s = s.withIncoming(listOf(echo, msg("d1", "answer", false, time = 5_000_000L))) }
        assertEquals(listOf("w1", "d1"), s.messages.map { it.id })
    }
}
