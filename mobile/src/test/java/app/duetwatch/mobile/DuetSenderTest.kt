package app.duetwatch.mobile

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.drawable.Icon
import app.duetwatch.shared.Status
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

    @Before fun clean() { ReplyCache.action = null; Settings(context).duetPackage = null }
    @After fun cleanAfter() { ReplyCache.action = null }

    private fun action(pi: PendingIntent) =
        Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", pi)
            .addRemoteInput(RemoteInput.Builder("r").build()).build()

    private fun pending() =
        PendingIntent.getBroadcast(context, 0, Intent("reply").setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)

    private fun duetResolvesShare(pkg: String) {
        Settings(context).duetPackage = pkg
        val info = ActivityInfo().apply { packageName = pkg; name = "Share"; exported = true }
        shadowOf(context.packageManager).addOrUpdateActivity(info)
        shadowOf(context.packageManager).addIntentFilterForActivity(
            android.content.ComponentName(pkg, "Share"),
            android.content.IntentFilter(Intent.ACTION_SEND).apply {
                addCategory(Intent.CATEGORY_DEFAULT); addDataType("text/plain")
            },
        )
    }

    @Test fun cachedActionFiresAndReturnsSent() = runBlocking {
        ReplyCache.action = action(pending())
        assertEquals(Status.SENT, sender.send("hi"))
        val sent = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.single { it.action == "reply" }
        assertEquals("hi", RemoteInput.getResultsFromIntent(sent)?.getCharSequence("r")?.toString())
    }

    @Test fun cancelledActionIsDroppedAndFallsBackToShare() = runBlocking {
        val pi = pending()
        ReplyCache.action = action(pi)
        pi.cancel()
        duetResolvesShare("com.example.duet")
        assertEquals(Status.NEEDS_PHONE, sender.send("hi"))
        assertNull(ReplyCache.action)
    }

    @Test fun noActionShareesWhenDuetResolves() = runBlocking {
        duetResolvesShare("com.example.duet")
        assertEquals(Status.NEEDS_PHONE, sender.send("hi"))
    }

    @Test fun noActionAndNothingResolvesFails() = runBlocking {
        Settings(context).duetPackage = "com.example.missing"
        assertEquals(Status.FAILED, sender.send("hi"))
    }

    @Test fun noPackageChosenFails() = runBlocking {
        assertEquals(Status.FAILED, sender.send("hi"))
    }
}
