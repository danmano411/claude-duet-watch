package app.duetwatch.mobile

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.NO_PREVIEW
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

    @Test fun theEchoOfAMessageThatEndsWithAWatchSignIsNotASecondMessage() {
        val sent = msg("w1", "I love my \u231A", true, time = 1_000L, status = Status.SENT)
        for (echo in listOf("I love my", "I love my \u231A")) { // the setting off, and on
            val heard = msg("n1", echo, true, time = 1_200L)
            assertEquals(listOf(sent), PhoneState(messages = listOf(sent)).withIncoming(listOf(heard)).messages)
            assertEquals(listOf(sent), PhoneState(messages = listOf(heard)).withSent(sent).messages)
        }
    }

    @Test fun duetsNotSentNoticeFailsOnlyTheSendJustBeforeIt() {
        val old = msg("w1", "first", true, time = 1_000L, status = Status.SENT)
        val recent = msg("w2", "second", true, time = 500_000L, status = Status.SENT)
        val later = msg("w3", "third", true, time = 600_000L, status = Status.SENT)
        val s = PhoneState(messages = listOf(old, recent, msg("a", "hi", false, time = 500_100L), later)).withSendFailed(noticeTime = 500_250L)
        assertEquals(listOf(Status.SENT, Status.FAILED, Status.RECEIVED, Status.SENT), s.messages.map { it.status })
        // A notice older than every send, or much newer than the last one, marks nothing.
        assertEquals(Status.SENT, PhoneState(messages = listOf(recent)).withSendFailed(noticeTime = 499_000L).messages.single().status)
        assertEquals(Status.SENT, PhoneState(messages = listOf(recent)).withSendFailed(noticeTime = 520_000L).messages.single().status)
    }

    @Test fun screenLinesMergeIntoTheThreadInOrderWithoutDuplicates() {
        val hello = "Hello there, how can I help you today?"
        val base = PhoneState(messages = listOf(
            msg("n1", "**Hello** there, how can I help you today?", false, time = 100L),
            msg("w1", "what time is it", true, time = 200L, status = Status.SENT),
        ))
        // Already known lines keep their ids; the new answer is added at the end.
        val s1 = base.withScreen(listOf(ScreenLine(hello, false), ScreenLine("what time is it", true), ScreenLine("It is three", false)), now = 900L)
        assertEquals(listOf("n1", "w1"), s1.messages.take(2).map { it.id })
        assertEquals(3, s1.messages.size)
        assertEquals(listOf(false, 900L), s1.messages[2].let { listOf(it.fromUser, it.timeMillis) })
        // The answer grows while it is written: same id, longer text, nothing added.
        val s2 = s1.withScreen(listOf(ScreenLine("what time is it", true), ScreenLine("It is three o'clock in the afternoon.", false)), now = 950L)
        assertEquals(s1.messages.map { it.id }, s2.messages.map { it.id })
        assertEquals("It is three o'clock in the afternoon.", s2.messages[2].text)
        // Scrolling up shows an older line: it goes in front of the first known one.
        val s3 = s2.withScreen(listOf(ScreenLine("an earlier question", true), ScreenLine(hello, false)), now = 999L)
        assertEquals(listOf("an earlier question", "**Hello** there, how can I help you today?"), s3.messages.take(2).map { it.text })
        assertEquals(4, s3.messages.size)
        // The same short text twice gets two ids, and reading the same screen again changes nothing.
        val twice = PhoneState().withScreen(listOf(ScreenLine("ok", true), ScreenLine("ok", true)), now = 1L)
        assertEquals(2, twice.messages.map { it.id }.toSet().size)
        assertEquals(twice, twice.withScreen(listOf(ScreenLine("ok", true), ScreenLine("ok", true)), now = 2L))
    }

    @Test fun oldMessagesSeenWhileScrolledUpNeverBecomeTheNewest() {
        val thread = PhoneState(messages = listOf(
            msg("n1", "Latest answer", false, time = 100L),
            msg("w1", "newest question", true, time = 200L, status = Status.SENT),
        ))
        val old = listOf(ScreenLine("a question from last week", true), ScreenLine("An old answer from last week.", false))
        assertEquals(thread, thread.withScreen(old, atEnd = false, now = 900L))
        // Old lines above a known one still go in, in front of it.
        val s = thread.withScreen(old + ScreenLine("Latest answer", false), atEnd = false, now = 900L)
        assertEquals(listOf("a question from last week", "An old answer from last week.", "Latest answer", "newest question"), s.messages.map { it.text })
    }

    @Test fun aNewAnswerWithTheWordsOfAnOlderScreenLineIsStillNew() {
        val read = PhoneState(messages = listOf(msg("w0", "remind me at 5", true, time = 100L, status = Status.SENT)))
            .withScreen(listOf(ScreenLine("remind me at 5", true), ScreenLine("Done.", false)), now = 150L)
        val asked = read.withSent(msg("w1", "and a timer", true, time = 200L, status = Status.SENT))
        val s = asked.withIncoming(listOf(msg("n2", "Done.", false, time = 300L)))
        assertEquals(listOf("w0", "w1", "n2"), s.messages.map { it.id }.filterNot { it.startsWith("s") })
        assertEquals("n2", s.messages.last().id)
        assertEquals(4, s.messages.size)
    }

    @Test fun anAnswerCaughtHalfWrittenOnScreenBecomesTheWholeOneFromTheNotification() {
        val read = PhoneState(messages = listOf(msg("w1", "tell me", true, time = 100L, status = Status.SENT)))
            .withScreen(listOf(ScreenLine("tell me", true), ScreenLine("Here is", false)), now = 150L)
        val s = read.withIncoming(listOf(msg("n1", "Here is the whole answer.", false, time = 160L)))
        assertEquals(listOf("w1" to "tell me", "n1" to "Here is the whole answer."), s.messages.map { it.id to it.text })
    }

    @Test fun anAnswerThatOutgrowsTheScreenStaysOneMessage() {
        val asked = PhoneState(messages = listOf(msg("w1", "tell me a lot", true, time = 100L, status = Status.SENT)))
        // Read whole while it still fits, then only its lower paragraphs as it grows and scrolls.
        val s1 = asked.withScreen(listOf(ScreenLine("tell me a lot", true), ScreenLine("One.\nTwo.\nThr", false)), now = 200L)
        val s2 = s1.withScreen(listOf(ScreenLine("Two.\nThree.\nFour.", false, cutTop = true)), now = 300L)
        val s3 = s2.withScreen(listOf(ScreenLine("Three.\nFour.\nFive.", false, cutTop = true)), now = 400L)
        assertEquals(listOf("tell me a lot", "One.\nTwo.\nThree.\nFour.\nFive."), s3.messages.map { it.text })
        assertEquals(s1.messages.last().id, s3.messages.last().id)
        assertEquals(s3, s3.withScreen(listOf(ScreenLine("Three.\nFour.\nFive.", false, cutTop = true)), now = 500L))
        // The end of a message that was never read from its start makes no message of its own.
        assertEquals(asked, asked.withScreen(listOf(ScreenLine("Three.\nFour.", false, cutTop = true)), now = 600L))
        assertEquals(s3, s3.withScreen(listOf(ScreenLine("Something else entirely.", false, cutTop = true)), now = 700L))
    }

    @Test fun aNoticeAboutSomethingElseDoesNotReachBackToAnEarlierSend() {
        val thread = PhoneState(messages = listOf(
            msg("m1", "sent fine", true, time = 1000L, status = Status.SENT),
            msg("m2", "kept for the unlock", true, time = 2000L, status = Status.HELD),
        ))
        assertEquals(thread, thread.withSendFailed(noticeTime = 2300L))
    }

    @Test fun aRepeatedNotSentNoticeFailsOneMessageOnly() {
        val thread = PhoneState(messages = listOf(
            msg("m1", "first", true, time = 1000L, status = Status.SENT),
            msg("a1", "answer", false, time = 2000L),
            msg("m2", "second", true, time = 4000L, status = Status.SENT),
        ))
        val once = thread.withSendFailed(noticeTime = 4300L)
        assertEquals(listOf(Status.SENT, Status.RECEIVED, Status.FAILED), once.messages.map { it.status })
        assertEquals(once, once.withSendFailed(noticeTime = 4300L))
    }

    @Test fun aRepeatedShortAnswerOnScreenIsNewNotTheOldOne() {
        val thread = PhoneState(messages = listOf(
            msg("n1", "Done.", false, time = 100L),
            msg("w1", "and the second one", true, time = 200L, status = Status.SENT),
        ))
        val s = thread.withScreen(listOf(ScreenLine("Done.", false), ScreenLine("and the second one", true), ScreenLine("Done.", false)), now = 900L)
        assertEquals(listOf("n1", "w1"), s.messages.take(2).map { it.id })
        assertEquals(3, s.messages.size)
        assertEquals(listOf("Done.", false, 900L), s.messages[2].let { listOf(it.text, it.fromUser, it.timeMillis) })
    }

    @Test fun aNewAnswerThatStartsLikeAnOlderOneDoesNotOverwriteIt() {
        val start = "Here is what I found when I looked at the files in the project. "
        val thread = PhoneState(messages = listOf(
            msg("n1", start + "The first answer.", false, time = 100L),
            msg("w1", "a question that has scrolled off", true, time = 200L, status = Status.SENT),
        ))
        val s = thread.withScreen(listOf(ScreenLine(start + "A different, second answer.", false)), now = 900L)
        assertEquals(listOf(start + "The first answer.", "a question that has scrolled off", start + "A different, second answer."), s.messages.map { it.text })
    }

    @Test fun aLineReadOffTheScreenIsNotAddedAgainWhenTheNotificationBringsIt() {
        val read = PhoneState().withScreen(listOf(ScreenLine("typed on the phone", true), ScreenLine("The **first** answer.".replace("*", ""), false)), now = 100L)
        val asked = read.withSent(msg("w1", "next question", true, time = 200L, status = Status.SENT))
        val s = asked.withIncoming(listOf(
            msg("n0", "typed on the phone", true, time = 90L),
            msg("n1", "The **first** answer.", false, time = 95L),
            msg("n2", "The second answer.", false, time = 300L),
        ))
        // Same places as before, now under the notification's ids, and only the new answer after the question.
        assertEquals(listOf("n0", "n1", "w1", "n2"), s.messages.map { it.id })
    }

    // 3,091 characters, and the 1,024 of them that a notification keeps.
    private val longReply = "All work and no play. ".repeat(141).take(3091)
    private val longCut = msg("n1", longReply.take(1024), false, time = 100L).copy(cut = true)

    @Test fun screenTextCompletesACutNotification() {
        val s = PhoneState().withIncoming(listOf(longCut)).withScreen(listOf(ScreenLine(longReply, false)), now = 900L)
        assertEquals(listOf(longCut.copy(text = longReply, cut = false)), s.messages)
    }

    @Test fun aReplyTooLongToSyncStaysCut() {
        val huge = longReply + longReply
        val screen = listOf(ScreenLine(huge, false))
        val s = PhoneState().withIncoming(listOf(longCut)).withScreen(screen, now = 900L)
        assertEquals(listOf(true, '…'), s.messages.single().let { listOf(it.cut, it.text.last()) })
        assertEquals(s, s.withScreen(screen, now = 950L))
        assertEquals(true, PhoneState().withScreen(screen, now = 900L).messages.single().cut)
    }

    // Opening Duet can show the reply only as far as it has been written or laid out.
    @Test fun aRepairedReplyStillFollowsALongerScreenText() {
        val s = PhoneState().withIncoming(listOf(longCut))
            .withScreen(listOf(ScreenLine(longReply.take(2000), false)), now = 900L)
            .withScreen(listOf(ScreenLine(longReply, false)), now = 950L)
        assertEquals(listOf(longReply), s.messages.map { it.text })
    }

    @Test fun aCutNotificationKeepsTheFullerText() {
        var s = PhoneState().withScreen(listOf(ScreenLine(longReply, false)), now = 50L)
        repeat(2) { // Android posts the history again with every new message
            s = s.withIncoming(listOf(longCut))
            assertEquals(listOf(longCut.copy(text = longReply, cut = false)), s.messages)
        }
    }

    @Test fun aRepostedCutNotificationKeepsATruncatedReplyAsItIs() {
        val full = PhoneState().withScreen(listOf(ScreenLine(longReply + longReply, false)), now = 50L)
        val once = full.withIncoming(listOf(longCut))
        assertEquals(full.messages.single().text, once.messages.single().text)
        assertEquals(true, once.messages.single().cut)
        assertEquals(once, once.withIncoming(listOf(longCut)))
    }

    @Test fun anEditedShorterMessageStillReplacesTheOldOne() {
        val s = PhoneState(messages = listOf(msg("n1", longReply, false, time = 100L)))
        // The user's own message, not cut, is taken as it now stands.
        val mine = msg("w1", longReply, true, time = 100L)
        val shorter = mine.copy(text = longReply.take(500))
        assertEquals(listOf(shorter), PhoneState(messages = listOf(mine)).withIncoming(listOf(shorter)).messages)
        // Cut, but it starts differently: a rewritten message, not the start of the old one.
        val rewritten = longCut.copy(text = "Changed. " + longCut.text.drop(9))
        assertEquals(listOf(rewritten), s.withIncoming(listOf(rewritten)).messages)
    }

    // Duet's notification holds only the first sentences of a longer reply, and does not say so.
    private val answer = longReply.take(1200)

    @Test fun screenTextCompletesAPreview() {
        val preview = msg("n1", answer.take(141), false, time = 100L)
        val s = PhoneState().withIncoming(listOf(preview)).withScreen(listOf(ScreenLine(answer, false)), now = 900L)
        assertEquals(listOf(preview.copy(text = answer)), s.messages)
        assertEquals(s, s.withIncoming(listOf(preview)))
    }

    @Test fun aShortPreviewMatchesTheScreenTextInEitherOrder() {
        val preview = msg("n1", answer.take(65), false, time = 100L) // under 80 letters
        val asked = msg("w2", "and then?", true, time = 200L, status = Status.SENT)
        val line = listOf(ScreenLine(answer, false))
        // Not the newest message, so it cannot pass for an answer still being written.
        val first = PhoneState(messages = listOf(preview, asked)).withScreen(line, now = 900L)
        assertEquals(listOf(preview.copy(text = answer), asked), first.messages)
        val second = PhoneState().withScreen(line, now = 50L).withIncoming(listOf(preview))
        assertEquals(listOf(preview.copy(text = answer)), second.messages)
    }

    @Test fun aShortAnswerIsNotMergedWithALongerOneThatStartsTheSame() {
        val thread = PhoneState(messages = listOf(msg("n1", "Sure.", false, time = 100L), msg("w1", "go on", true, time = 200L)))
        val other = "Sure, but first tell me which of the two calendars you meant."
        assertEquals(listOf("Sure.", "go on", other), thread.withScreen(listOf(ScreenLine(other, false)), now = 900L).messages.map { it.text })
        val read = PhoneState().withScreen(listOf(ScreenLine(other, false)), now = 50L).withIncoming(listOf(msg("n2", "Sure.", false, time = 300L)))
        assertEquals(listOf(other, "Sure."), read.messages.map { it.text })
    }

    private fun screen(vararg lines: String) = lines.map { ScreenLine(it.removePrefix(">"), fromUser = it.startsWith(">")) }

    private fun PhoneState.texts() = messages.map { it.text }

    @Test fun duetOpenOnWhatItShowedBeforeGivesTheNewReplyNoOldText() {
        val old = "The design review is at 2:30 in room 4B."
        for (first in listOf(old, "The design review.")) { // known whole, or by a short preview
            val thread = PhoneState(messages = listOf(
                msg("w1", "when is the review", true), msg("n1", first, false), msg("w2", "plan my week", true), noPreview("n2"),
            ))
            val stale = thread.withScreen(screen(">when is the review", old), now = 900L)
            assertEquals(listOf("when is the review", old, "plan my week", NO_PREVIEW), stale.texts())
            val drawn = stale.withScreen(screen(">when is the review", old, ">plan my week", answer), now = 950L)
            assertEquals(listOf("when is the review", old, "plan my week", answer), drawn.texts())
            assertEquals(false, drawn.messages.last().cut)
        }
    }

    @Test fun aShortNewestReplyNeverTakesTheTextOfAnOlderOneThatStartsTheSame() {
        val thread = PhoneState(messages = listOf(
            msg("w1", "move the review", true), msg("n1", "Done. The review is at 3 now.", false), msg("w2", "and tell Sam", true), msg("n2", "Done.", false),
        ))
        val above = screen(">move the review", "Done. The review is at 3 now.")
        assertEquals(thread, thread.withScreen(above, atEnd = false, now = 900L))
        assertEquals(thread, thread.withScreen(above, atEnd = true, now = 900L))
    }

    @Test fun aLineThatCanBeTwoMessagesWaitsForAnotherLook() {
        val old = "Here are your meetings tomorrow.\n\u2022 9:30 design review"
        val thread = PhoneState(messages = listOf(
            msg("w1", "my meetings", true), msg("n1", "Here are your meetings tomorrow.", false), msg("w2", "plan my week", true), noPreview("n2"),
        ))
        val stale = thread.withScreen(screen(old), now = 900L)
        assertEquals(thread, stale)
        assertEquals(thread.texts().dropLast(1) + answer, stale.withScreen(screen(">plan my week", answer), now = 950L).texts())
    }

    @Test fun ofTwoMessagesThatStartTheSameTheEqualOneOrTheOneBesideItsQuestionIsTaken() {
        val same = "The design review is at 2:30 in room 4B, and Priya asked for the screenshots."
        fun thread(first: String) = PhoneState(messages = listOf(
            msg("w1", "when is it", true), msg("n1", first, false), msg("w2", "say that again", true), msg("n2", same, false),
        ))
        val longer = "$same Shall I add them?"
        val up = screen(">when is it", longer)
        assertEquals(thread(longer), thread(longer).withScreen(up, atEnd = false, now = 900L))
        assertEquals(listOf("when is it", longer, "say that again", same), thread(same).withScreen(up, atEnd = false, now = 900L).texts())
    }

    @Test fun theAnswerToAQuestionAskedTwiceFollowsTheSecondOne() {
        val again = "Done. The review is at 3 now."
        for (first in listOf(msg("n1", "Done.", false), noPreview("n1"))) {
            val thread = PhoneState(messages = listOf(msg("w1", "yes", true), first, msg("w2", "yes", true)))
            assertEquals(thread.texts() + again, thread.withScreen(screen(">yes", again), now = 900L).texts())
        }
    }

    @Test fun aPreviewOfOneShortSentenceIsFoundByTheMessagesAroundIt() {
        val reply = "Here are your meetings tomorrow.\n\u2022 9:30 design review"
        val thread = PhoneState(messages = listOf(
            msg("w1", "my meetings", true), msg("n1", "Here are your meetings tomorrow.", false), msg("w2", "thanks", true), msg("n2", "Any time.", false),
        ))
        assertEquals(listOf("my meetings", reply, "thanks", "Any time."), thread.withScreen(screen(">my meetings", reply, ">thanks", "Any time."), now = 900L).texts())
    }

    @Test fun oneSharedLineCarriesALongReplyOnIfItTellsEnough() {
        assertEquals("List\nMilk\nEggs", stitched("List\nMilk", "Milk\nEggs")) // equal, however short
        assertEquals("List\nMilk and butter", stitched("List\nMilk and butt", "Milk and butter"))
        assertEquals(null, stitched("List\nMi", "Mint tea\nEggs"))
        assertEquals(null, stitched("List\n", "Mint tea"))
    }

    @Test fun aReplyTallerThanTheScreenStaysMarkedCutUntilItsEndIsSeen() {
        val thread = PhoneState(messages = listOf(msg("w1", "plan my week", true), noPreview("n1")))
        val top = thread.withScreen(screen(">plan my week", "Here is the week.\nMonday is full."), atEnd = false, now = 900L)
        assertEquals("Here is the week.\nMonday is full." to true, top.messages.last().let { it.text to it.cut })
        val more = top.withScreen(screen(">plan my week", "Here is the week.\nMonday is full.", ">thanks"), now = 950L)
        assertEquals(false, more.messages[1].cut) // the same text with something under it: that was all
        assertEquals(top, top.withScreen(listOf(ScreenLine("Nothing like it.", false, cutTop = true)), now = 950L))
        val end = top.withScreen(listOf(ScreenLine("Monday is full.\nTuesday is free.", false, cutTop = true)), now = 950L)
        assertEquals("Here is the week.\nMonday is full.\nTuesday is free." to false, end.messages.last().let { it.text to it.cut })
    }

    private fun noPreview(id: String, time: Long = 100L) = msg(id, NO_PREVIEW, false, time).copy(cut = true)

    @Test fun newMessageTakesTheTextOfTheLineAtItsPlace() {
        val thread = PhoneState(messages = listOf(
            msg("w1", "plan my week", true, time = 50L, status = Status.SENT),
            noPreview("n1"),
            msg("w2", "thanks", true, time = 200L, status = Status.SENT),
        ))
        val screen = listOf(ScreenLine("plan my week", true), ScreenLine(answer, false), ScreenLine("thanks", true))
        val s = thread.withScreen(screen, now = 900L)
        assertEquals(listOf("w1" to "plan my week", "n1" to answer, "w2" to "thanks"), s.messages.map { it.id to it.text })
        assertEquals(false, s.messages[1].cut)
        // The notification is posted again: it never replaces what the screen showed.
        assertEquals(s, s.withIncoming(listOf(noPreview("n1"))))
    }

    @Test fun twoNewMessagesInARowEachTakeTheirOwnLine() {
        val thread = PhoneState(messages = listOf(msg("w1", "plan my week", true), noPreview("n1"), noPreview("n2")))
        val s = thread.withScreen(listOf(ScreenLine("plan my week", true), ScreenLine("Monday.", false), ScreenLine("Tuesday.", false)), now = 900L)
        assertEquals(listOf("plan my week", "Monday.", "Tuesday."), s.messages.map { it.text })
        // With nothing before it, the newest one is still the line at the bottom of the screen.
        val alone = PhoneState(messages = listOf(noPreview("n1"))).withScreen(listOf(ScreenLine(answer, false)), now = 900L)
        assertEquals(listOf("n1" to answer), alone.messages.map { it.id to it.text })
    }

    @Test fun newMessageTakesNoLineFromElsewhereInTheThread() {
        val thread = PhoneState(messages = listOf(msg("w1", "plan my week", true), noPreview("n1")))
        // Scrolled up: old lines with no neighbour in common.
        val old = listOf(ScreenLine("a question from last week", true), ScreenLine("An old answer.", false))
        assertEquals(thread, thread.withScreen(old, atEnd = false, now = 900L))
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

    private fun richLine(vararg rows: String) = ScreenLine(rows.joinToString("\n"), false, rows = rows.toList())

    private val firstRows = arrayOf("Monday plan for the whole team", "\u2022 design review in room four at half past two")
    private val secondRows = arrayOf("Tuesday plan for the whole team", "\u2022 call with Sam about the contract renewal at four")
    private val thirdRows = arrayOf("Wednesday plan for the whole team", "\u2022 nothing at all, so the whole day stays free")

    // As the notification words a message: no bullets.
    private fun notified(rows: Array<String>) = rows.joinToString("\n").replace("\u2022 ", "")

    private fun full(rows: Array<String>) = rows.joinToString("\n")

    @Test fun theSecondOfTwoRepliesInOneBubbleIsNotAddedToTheFirstWhenItGoesOnBelowTheScreen() {
        val thread = PhoneState(messages = listOf(msg("w1", "plan", true), msg("n1", notified(firstRows), false), msg("n2", notified(secondRows), false)))
        val s = thread.withScreen(listOf(ScreenLine("plan", true), richLine(*firstRows, secondRows[0])), atEnd = false, now = 900L)
        assertEquals(listOf("plan", full(firstRows), notified(secondRows)), s.messages.map { it.text })
        val down = s.withScreen(listOf(ScreenLine("plan", true), richLine(*firstRows, *secondRows)), now = 950L)
        assertEquals(listOf("plan", full(firstRows), full(secondRows)), down.messages.map { it.text })
    }

    @Test fun aNotificationWithTheSameWordsKeepsTheFullerTextAndAStreamingAnswerStillGrows() {
        val screen = "Run this:\n\u2022 first\n\u2063Code:\n\u2063ls"
        val read = PhoneState().withScreen(listOf(ScreenLine(screen, false)), now = 90L)
        val s = read.withIncoming(listOf(msg("n1", "Run this:\nfirst", false, time = 100L)))
        assertEquals(listOf("n1" to screen), s.messages.map { it.id to it.text })
        assertEquals(s, s.withIncoming(listOf(msg("n1", "Run this:\nfirst", false, time = 100L))))
        // Updated in place: more words, or only the full stop, come through.
        val start = PhoneState().withIncoming(listOf(msg("n2", "It is three", false)))
        assertEquals("It is three.", start.withIncoming(listOf(msg("n2", "It is three.", false))).messages.single().text)
        assertEquals("It is three o'clock", start.withIncoming(listOf(msg("n2", "It is three o'clock", false))).messages.single().text)
    }

    @Test fun screenAndNotificationInAnyOrderEndWithTheFullestText() {
        val screen = "Colors to pick from\n\u2022 red\n\u2063Code:\n\u2063ls"
        val line = listOf(ScreenLine(screen, false))
        val note = listOf(msg("n1", "Colors to pick from\nred", false, time = 100L))
        val a = PhoneState().withScreen(line, now = 90L).withIncoming(note).withScreen(line, now = 110L).withIncoming(note)
        val b = PhoneState().withIncoming(note).withScreen(line, now = 110L).withIncoming(note).withScreen(line, now = 120L)
        for (s in listOf(a, b)) assertEquals(listOf("n1" to screen), s.messages.map { it.id to it.text })
    }

    @Test fun twoRichMessagesDrawnAsOneBubbleStayTwo() {
        val thread = PhoneState().withIncoming(listOf(
            msg("n1", notified(firstRows), false, time = 100L), msg("n2", notified(secondRows), false, time = 101L),
        ))
        val s = thread.withScreen(listOf(richLine(*firstRows, *secondRows)), now = 200L)
        assertEquals(listOf("n1" to full(firstRows), "n2" to full(secondRows)), s.messages.map { it.id to it.text })
        assertEquals(s, s.withScreen(listOf(richLine(*firstRows, *secondRows)), now = 300L))
    }

    @Test fun twoKnownOnlyByTheirPreviewsAreEachCompleted() {
        val thread = PhoneState().withIncoming(listOf(
            msg("n1", "Monday plan for the whole team\ndesign review in room", false, time = 100L),
            msg("n2", "Tuesday plan for the whole team\ncall with Sam about", false, time = 101L),
        ))
        val s = thread.withScreen(listOf(richLine(*firstRows, *secondRows)), now = 200L)
        assertEquals(listOf("n1" to full(firstRows), "n2" to full(secondRows)), s.messages.map { it.id to it.text })
    }

    @Test fun threeRichMessagesDrawnAsOneBubbleStayThree() {
        val thread = PhoneState().withIncoming(listOf(firstRows, secondRows, thirdRows).mapIndexed { i, r -> msg("n$i", notified(r), false, time = 100L + i) })
        val s = thread.withScreen(listOf(richLine(*firstRows, *secondRows, *thirdRows)), now = 200L)
        assertEquals(listOf(full(firstRows), full(secondRows), full(thirdRows)), s.messages.map { it.text })
    }

    @Test fun codeAtTheEndOfAMessageStaysWithIt() {
        val code = "\u2063Code:\n\u2063ls"
        val thread = PhoneState().withIncoming(listOf(
            msg("n1", notified(firstRows), false, time = 100L), msg("n2", notified(secondRows), false, time = 101L),
        ))
        val s = thread.withScreen(listOf(richLine(*firstRows, code, *secondRows)), now = 200L)
        assertEquals(listOf(full(firstRows) + "\n" + code, full(secondRows)), s.messages.map { it.text })
    }

    @Test fun aKnownMessageWithANewOneBehindItStaysOneLineAndLosesNothing() {
        val thread = PhoneState().withIncoming(listOf(msg("n1", notified(firstRows), false, time = 100L)))
        val s = thread.withScreen(listOf(richLine(*firstRows, *secondRows)), now = 200L)
        assertEquals(listOf("n1" to full(firstRows) + "\n" + full(secondRows)), s.messages.map { it.id to it.text })
    }

    @Test fun aListItemThatEqualsAnUnrelatedLaterMessageDoesNotSplitTheList() {
        val rows = arrayOf("Count along with me, starting from the very bottom", "one", "two")
        val thread = PhoneState(messages = listOf(
            msg("n1", full(rows), false, time = 100L), msg("w1", "say a number", true, time = 200L), msg("n2", "one", false, time = 300L),
        ))
        assertEquals(thread, thread.withScreen(listOf(richLine(*rows)), atEnd = false, now = 400L))
    }

    @Test fun theSameWordsAgainAreANewAnswerWhenTheUserSpokeInBetween() {
        val read = PhoneState().withScreen(screen(">start it", "Done.", ">and the other one"), now = 200L)
        assertEquals(listOf("start it", "Done.", "and the other one", "Done."), read.withIncoming(listOf(msg("n2", "Done.", false, time = 210L))).texts())
        // The notification of the first answer, read late, adds nothing.
        assertEquals(read.texts(), read.withIncoming(listOf(msg("n1", "Done.", false, time = 150L))).texts())
    }

    @Test fun twoAnswersInTheSameWordsReadOffTheScreenAreNotAddedAgainByTheNotificationWithBoth() {
        val first = msg("n1", "Done.", false, time = 150L)
        val second = msg("n2", "Done.", false, time = 250L)
        val asked = PhoneState(messages = listOf(msg("w1", "start it", true, time = 100L, status = Status.SENT)))
            .withScreen(screen(">start it", "Done."), now = 160L)
            .withSent(msg("w2", "and the other one", true, time = 200L, status = Status.SENT))
            .withScreen(screen(">start it", "Done.", ">and the other one", "Done."), now = 260L)
        val s = asked.withIncoming(listOf(first, second))
        assertEquals(listOf("w1", "n1", "w2", "n2"), s.messages.map { it.id })
        assertEquals(s, s.withIncoming(listOf(first, second)))
        // With nothing said in between.
        val row = PhoneState().withScreen(screen(">start both", "Done.", "Done."), now = 260L).withIncoming(listOf(first, second))
        assertEquals(listOf("start both", "Done.", "Done."), row.texts())
        assertEquals(listOf("n1", "n2"), row.messages.drop(1).map { it.id })
        assertEquals(row, row.withIncoming(listOf(first, second)))
    }

    @Test fun ofTwoNewAnswersThatFitTheOneLineOnScreenTheOlderTakesIt() {
        val read = PhoneState().withScreen(screen(">start both", "Done."), now = 160L)
        val s = read.withIncoming(listOf(msg("n1", "Done.", false, time = 150L), msg("n2", "Done.", false, time = 250L)))
        assertEquals(listOf("n1", "n2"), s.messages.drop(1).map { it.id })
    }

    @Test fun answersThatCameAfterTheScreenWasReadAreNotTakenForTheOnesOnIt() {
        // Four in the same words: two read off the screen, and a notification that holds only the last two.
        val read = PhoneState().withScreen(screen("Done.", "Done."), now = 160L)
        val s = read.withIncoming(listOf(msg("n3", "Done.", false, time = 250L), msg("n4", "Done.", false, time = 350L)))
        assertEquals(listOf(read.messages[0].id, "n3", "n4"), s.messages.map { it.id }) // one short, never two
    }

    // The two halves of the time rule, one each: the test above fails only when both are gone.
    @Test fun anAnswerFromAfterTheScreenWasReadLeavesTheNewestLineToTheOneBeforeIt() {
        // The newer message came after both lines were read, so it is on neither and the older one keeps the newest.
        val read = PhoneState().withScreen(screen("Done.", "Done."), now = 160L)
        val s = read.withIncoming(listOf(msg("n2", "Done.", false, time = 150L), msg("n3", "Done.", false, time = 250L)))
        assertEquals(listOf(read.messages[0].id, "n2", "n3"), s.messages.map { it.id })
    }

    @Test fun aLineReadBeforeAnAnswerCameIsNotThatAnswer() {
        // The first "Done." was read before either message came. Both could be the second line, read after them.
        val early = PhoneState().withScreen(screen("Done.", "Anything else?"), now = 100L)
        val read = early.withScreen(screen("Done.", "Anything else?", "Done."), now = 300L)
        val s = read.withIncoming(listOf(msg("n1", "Done.", false, time = 200L), msg("n2", "Done.", false, time = 250L)))
        assertEquals(listOf(early.messages[0].id, early.messages[1].id, "n1", "n2"), s.messages.map { it.id })
    }
}
