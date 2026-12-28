package app.duetwatch.mobile

import android.app.Notification
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Process
import android.service.notification.StatusBarNotification
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf

/** Notifications built the way Claude Duet 1.261225 builds them, for its main channel and for one called ai-news. */
@RunWith(RobolectricTestRunner::class)
class ChannelTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val settings = Settings(context)
    private val pkg = "com.example.duet"
    private val news = Channel("chan_news", "ai-news")
    private val listener = Robolectric.buildService(DuetNotificationListener::class.java).get()

    @Before fun clean() { ReplyCache.clear(); settings.duetPackage = pkg; settings.forgetChannels() }
    @After fun cleanAfter() = ReplyCache.clear()

    private fun notification(id: String?, name: String?, reply: String, thread: String? = null): Notification {
        val me = Person.Builder().setName("Me").build()
        val style = Notification.MessagingStyle(me).setConversationTitle(name).addMessage("hello", 1L, Person.Builder().setName("Claude").build())
        val pi = PendingIntent.getBroadcast(context, reply.hashCode(), Intent(reply).setPackage(context.packageName), PendingIntent.FLAG_MUTABLE)
        val action = Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", pi)
            .addRemoteInput(RemoteInput.Builder("r").build()).build()
        return Notification.Builder(context, "c").setSmallIcon(android.R.drawable.ic_dialog_email).setStyle(style).addAction(action).build().apply {
            if (id != null) extras.putString(NotificationParser.EXTRA_CHANNEL, id)
            if (thread != null) extras.putString(NotificationParser.EXTRA_THREAD, thread)
        }
    }

    private fun main(thread: String? = null) = notification("chan_main", null, "to main", thread)
    private fun news() = notification("chan_news", "ai-news", "to news")

    private fun post(n: Notification) = listener.onNotificationPosted(
        StatusBarNotification(pkg, pkg, 1, null, Process.myUid(), 0, 0, n, Process.myUserHandle(), 1L),
    )

    private fun sentTo(): List<String?> = runBlocking {
        val before = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.size
        val status = DuetSender(context).send("hi")
        val fired = shadowOf(RuntimeEnvironment.getApplication()).broadcastIntents.drop(before).map { it.action }
        assertEquals(if (fired.isEmpty()) Status.NEEDS_PHONE else Status.SENT, status)
        fired
    }

    @Test fun aNotificationSaysWhichChannelItIsFrom() {
        assertEquals(Channel("chan_main", MAIN), NotificationParser.channel(main()))
        assertEquals(news, NotificationParser.channel(news()))
        assertNull(NotificationParser.channel(notification(null, null, "x")))
        assertNull(NotificationParser.channel(notification("proj_1", null, "x")))
    }

    @Test fun aMessageGoesToTheMainChannelWhicheverChannelWroteLast() {
        post(main()); post(news())
        assertEquals(listOf("to main"), sentTo())
        post(main())
        assertEquals(listOf("to main"), sentTo())
    }

    @Test fun aMessageNeverGoesToAnotherChannelForWantOfTheRightOne() {
        post(news())
        assertEquals(emptyList<String>(), sentTo())
        post(notification(null, null, "to who knows"))
        assertEquals(emptyList<String>(), sentTo())
    }

    @Test fun aThreadsReplyIsNotAReplyToItsChannel() {
        assertNull(NotificationParser.parse("k", main(thread = "cmsg_1")).replyAction)
        assertNotNull(NotificationParser.parse("k", main()).replyAction)
        assertEquals(1, NotificationParser.parse("k", main(thread = "cmsg_1")).messages.size)
    }

    @Test fun aPickedChannelTakesThePlaceOfTheMainOne() {
        post(news())
        assertEquals(listOf(news), settings.channels)
        settings.channel = news
        post(news()); post(main())
        assertEquals(listOf("to news"), sentTo())
        assertTrue(!settings.isWatched(null))
    }

    @Test fun aRenamedChannelIsStillTheSameOne() {
        settings.remember(news)
        settings.channel = news
        settings.remember(Channel(news.id, "News of the day"))
        assertEquals(Channel(news.id, "News of the day"), settings.channel)
        assertEquals(listOf(settings.channel), settings.channels)
        settings.channel = news // the picker still showed the old name
        settings.remember(Channel(news.id, "News of the day"))
        assertEquals("News of the day", settings.channel.name)
        settings.forgetChannels()
        assertEquals(Channel("", MAIN), settings.channel)
        assertEquals(emptyList<Channel>(), settings.channels)
    }

    @Test fun aPickedChannelDropsTheOldOnesReply() {
        post(main())
        settings.channel = news
        DuetNotificationListener.channelChanged(context)
        assertEquals(emptyList<String>(), sentTo())
    }

    @Test fun aHeldMessageWaitsForItsOwnChannel() {
        val keyguard = shadowOf(context.getSystemService(android.app.KeyguardManager::class.java))
        post(main())
        keyguard.setIsDeviceLocked(true)
        assertEquals(Status.HELD, runBlocking { DuetSender(context).send("hi") })
        post(news())
        keyguard.setIsDeviceLocked(false)
        assertEquals(listOf("to main"), sentTo())
    }

    @Test fun onlyTheWatchedChannelIsReadOffTheScreen() {
        fun texts(channel: String?) = PhoneState().withScreen(Screen(listOf(ScreenLine("hello", false)), atEnd = true, channel), settings.channel).messages.map { it.text }
        assertEquals(listOf("hello"), texts(MAIN))
        assertEquals(emptyList<String>(), texts("ai-news"))
        assertEquals(emptyList<String>(), texts(null))
        settings.channel = news
        assertEquals(listOf("hello"), texts("ai-news"))
        assertEquals(emptyList<String>(), texts(MAIN))
    }

    @Test fun aDuetThatNamesNoChannelIsPointedOut() {
        post(notification(null, null, "x"))
        assertEquals(true, DuetNotificationListener.unnamed.value)
        post(news())
        assertEquals(false, DuetNotificationListener.unnamed.value)
        post(notification("proj_1", null, "x")) // it does say, and it is no channel
        assertEquals(false, DuetNotificationListener.unnamed.value)
    }

    @Test fun aHeldMessageIsNeitherLostNorSentToTheNextChannel() {
        fun message(id: String, status: Status, fromUser: Boolean = true) = ChatMessage(id, id, fromUser, 1L, status)
        val thread = listOf(message("held", Status.HELD), message("sent", Status.SENT), message("answer", Status.RECEIVED, false), message("open", Status.NEEDS_PHONE))
        assertEquals(listOf("held" to Status.NEEDS_PHONE, "open" to Status.NEEDS_PHONE), DuetNotificationListener.unsent(thread).map { it.id to it.status })
    }

    @Test fun duetOpensInTheWatchsChannelBeforeAShare() {
        fun opened(): List<String?> {
            context.shareToDuet(pkg, "hi")
            val app = shadowOf(RuntimeEnvironment.getApplication())
            return generateSequence { app.nextStartedActivity }.map { it.dataString ?: it.action }.toList().reversed() // the newest comes first
        }
        assertEquals(listOf("https://claude.ai/messages", Intent.ACTION_SEND), opened())
        settings.channel = news
        assertEquals(listOf("https://claude.ai/messages/chan_news", Intent.ACTION_SEND), opened())
    }
}
