package app.duetwatch.mobile

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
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
}
