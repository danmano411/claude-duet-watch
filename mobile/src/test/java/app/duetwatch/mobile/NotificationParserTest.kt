package app.duetwatch.mobile

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Parcel
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import android.graphics.drawable.Icon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
class NotificationParserTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val me = Person.Builder().setName("Me").setKey("me").build()
    private val duet = Person.Builder().setName("Duet").setKey("duet").build()

    private fun builder() = Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email)

    private fun replyAction(freeForm: Boolean = true): Notification.Action {
        val pi = PendingIntent.getBroadcast(context, 0, Intent("x").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)
        return Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", pi)
            .addRemoteInput(RemoteInput.Builder("r").setAllowFreeFormInput(freeForm).build())
            .build()
    }

    private fun chat(vararg lines: Triple<String, Long, Person?>): Notification.Builder {
        val style = Notification.MessagingStyle(me)
        lines.forEach { (t, time, p) -> style.addMessage(t, time, p) }
        return builder().setStyle(style)
    }

    @Test fun messagingStyleMessagesAndSenders() {
        val n = chat(Triple("hello", 1L, duet), Triple("mine", 2L, me), Triple("bare", 3L, null)).build()
        val p = NotificationParser.parse("k", n)
        assertEquals(listOf("hello", "mine", "bare"), p.messages.map { it.text })
        assertEquals(listOf(false, true, true), p.messages.map { it.fromUser })
    }

    @Test fun theWatchSignIsTakenOffTheUsersMessagesOnly() {
        val n = chat(
            Triple("hi \u231A", 1L, me), Triple("hi \u231A\uFE0F", 2L, null), Triple("\u231A", 3L, me),
            Triple("wear a \u231A", 4L, duet), Triple("a \u231A in the middle", 5L, me),
        ).build()
        assertEquals(
            listOf("hi", "hi", "\u231A", "wear a \u231A", "a \u231A in the middle"),
            NotificationParser.parse("k", n).messages.map { it.text },
        )
    }

    @Test fun theEchoOfAMarkedSendIsTheSameMessage() {
        val sent = PhoneState(messages = listOf(ChatMessage("w1", "hello", true, 1_000L, Status.SENT)))
        val echo = NotificationParser.parse("k", chat(Triple("hello \u231A", 1_050L, me)).build()).messages
        assertEquals(sent, sent.withIncoming(echo))
    }

    @Test fun duetsJoinedLinesAreSplitAgainInClaudesMessagesOnly() {
        val flat = "PROBEA \u00b7 Heading \u00b7 First bullet \u00b7 1. Step one"
        val p = NotificationParser.parse("k", chat(Triple(flat, 1L, duet), Triple(flat, 2L, me)).build())
        assertEquals(listOf("PROBEA\nHeading\nFirst bullet\n1. Step one", flat), p.messages.map { it.text })
    }

    @Test fun plainTextPrefersBigText() {
        val n = builder().setContentText("short").setStyle(Notification.BigTextStyle().bigText("long text")).build()
        assertEquals(listOf("long text"), NotificationParser.parse("k", n).messages.map { it.text })
        val plain = builder().setContentText("short").build()
        assertEquals(listOf("short"), NotificationParser.parse("k", plain).messages.map { it.text })
    }

    @Test fun groupSummaryIsSkipped() {
        val n = builder().setContentText("x").setGroup("g").setGroupSummary(true).addAction(replyAction()).build()
        val p = NotificationParser.parse("k", n)
        assertTrue(p.messages.isEmpty())
        assertNull(p.replyAction)
    }

    @Test fun replyActionFoundOnlyWithFreeFormInput() {
        val with = chat(Triple("a", 1L, duet)).addAction(replyAction()).build()
        assertNotNull(NotificationParser.parse("k", with).replyAction)
        val without = chat(Triple("a", 1L, duet)).addAction(replyAction(freeForm = false)).build()
        assertNull(NotificationParser.parse("k", without).replyAction)
        assertNull(NotificationParser.parse("k", chat(Triple("a", 1L, duet)).build()).replyAction)
    }

    @Test fun idsAreStableAcrossRepostsAndHistoryReplay() {
        val first = NotificationParser.parse("k", chat(Triple("a", 1L, duet)).build())
        val repost = NotificationParser.parse("k", chat(Triple("a", 1L, duet), Triple("b", 2L, duet)).build())
        assertEquals(first.messages[0].id, repost.messages[0].id)
        assertFalse(repost.messages[0].id == repost.messages[1].id)
    }

    @Test fun idStaysShortForHugeMessages() {
        val big = "x".repeat(4000)
        val id = NotificationParser.parse("a-long-key|".repeat(20), chat(Triple(big, 1L, duet)).build()).messages.single().id
        assertEquals(16, id.length)
    }

    @Test fun messageUpdatedInPlaceKeepsItsId() {
        val a = NotificationParser.parse("k", chat(Triple("Thinking", 5L, duet)).build()).messages.single()
        val b = NotificationParser.parse("k", chat(Triple("The full answer", 5L, duet)).build()).messages.single()
        assertEquals(a.id, b.id)
    }

    @Test fun plainNotificationIdFollowsText() {
        val a = NotificationParser.parse("k", builder().setContentText("one").build()).messages.single()
        val again = NotificationParser.parse("k", builder().setContentText("one").build()).messages.single()
        val b = NotificationParser.parse("k", builder().setContentText("two").build()).messages.single()
        assertEquals(a.id, again.id)
        assertFalse(a.id == b.id)
    }

    @Test fun ongoingAndForegroundServiceNotificationsAreSkipped() {
        val ongoing = chat(Triple("a", 1L, duet)).setOngoing(true).build()
        assertTrue(NotificationParser.parse("k", ongoing).messages.isEmpty())
        val fgs = chat(Triple("a", 1L, duet)).setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE).build()
            .also { it.flags = it.flags or Notification.FLAG_FOREGROUND_SERVICE }
        assertTrue(NotificationParser.parse("k", fgs).messages.isEmpty())
    }

    @Test fun aMessageAtAndroidsLimitIsMarkedCut() {
        val n = chat(Triple("x".repeat(1023), 1L, duet), Triple("x".repeat(1024), 2L, duet)).build()
        assertEquals(listOf(false, true), NotificationParser.parse("k", n).messages.map { it.cut })
    }

    @Test fun aNotificationWithoutAPreviewIsMarkedCut() {
        val n = chat(Triple("New message", 1L, duet), Triple("New message", 2L, me)).build()
        assertEquals(listOf(true, false), NotificationParser.parse("k", n).messages.map { it.cut })
    }

    @Test fun ownMessagesStillRecognisedAfterParcellingWithBitmapAvatar() {
        val bitmap = android.graphics.Bitmap.createBitmap(4, 4, android.graphics.Bitmap.Config.ARGB_8888)
        val self = Person.Builder().setName("Me").setKey("me").setIcon(Icon.createWithBitmap(bitmap)).build()
        val style = Notification.MessagingStyle(self).addMessage("mine", 1L, self).addMessage("hello", 2L, duet)
        val built = builder().setStyle(style).build()
        val parcel = Parcel.obtain()
        built.writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        val copy = Notification.CREATOR.createFromParcel(parcel)
        assertEquals(listOf(true, false), NotificationParser.parse("k", copy).messages.map { it.fromUser })
    }
}
