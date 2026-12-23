package app.duetwatch.mobile

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import app.duetwatch.shared.Status
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class DuetSenderTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val sender = DuetSender(context)
    private val pkg = "com.example.duet"

    @Before fun clean() { ReplyCache.clear(); Settings(context).duetPackage = pkg }
    @After fun cleanAfter() = ReplyCache.clear()

    private fun action(pi: PendingIntent) =
        Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", pi)
            .addRemoteInput(RemoteInput.Builder("r").build()).build()

    private fun pending() =
        PendingIntent.getBroadcast(context, 0, Intent("reply").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)

    private fun replies() = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.filter { it.action == "reply" }

    @Test fun lockedPhoneKeepsTheMessageAndFiresNothing() = runBlocking {
        ReplyCache.set(pkg, action(pending()))
        val keyguard = shadowOf(context.getSystemService(android.app.KeyguardManager::class.java))
        keyguard.setIsDeviceLocked(true)
        assertEquals(Status.HELD, sender.send("hello"))
        assertEquals(0, replies().size)
        keyguard.setIsDeviceLocked(false)
        assertEquals(Status.SENT, sender.send("hello"))
        assertEquals(1, replies().size)
    }

    @Test fun cachedActionFiresAndReturnsSent() = runBlocking {
        ReplyCache.set(pkg, action(pending()))
        assertEquals(Status.SENT, sender.send("hi"))
        assertEquals("hi", RemoteInput.getResultsFromIntent(replies().single())?.getCharSequence("r")?.toString())
    }

    @Test fun theWatchSignGoesToDuetOnlyWhenTheSettingIsOn() = runBlocking {
        ReplyCache.set(pkg, action(pending()))
        sender.send("off")
        Settings(context).watchReplies = true
        sender.send("on")
        assertEquals(listOf("off", "on \u231A"), replies().map { RemoteInput.getResultsFromIntent(it)?.getCharSequence("r")?.toString() })
    }

    @Test fun cancelledActionIsDroppedAndNeedsPhone() = runBlocking {
        val pi = pending()
        ReplyCache.set(pkg, action(pi))
        pi.cancel()
        assertEquals(Status.NEEDS_PHONE, sender.send("hi"))
        assertNull(ReplyCache.actionFor(pkg))
    }

    @Test fun noActionNeedsPhoneAndStartsNoActivity() = runBlocking {
        assertEquals(Status.NEEDS_PHONE, sender.send("hi"))
        assertNull(shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity)
    }

    @Test fun actionFromAnotherPackageIsNeverFired() = runBlocking {
        ReplyCache.set("com.other.app", action(pending()))
        assertEquals(Status.NEEDS_PHONE, sender.send("hi"))
        assertFalse(replies().isNotEmpty())
    }

    @Test fun noPackageChosenFails() = runBlocking {
        Settings(context).duetPackage = null
        assertEquals(Status.FAILED, sender.send("hi"))
    }
}
