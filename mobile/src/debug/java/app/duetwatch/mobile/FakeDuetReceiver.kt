package app.duetwatch.mobile

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.toBytes
import java.util.UUID
import kotlinx.coroutines.launch

/**
 * Debug-only stand-in for Duet. Posts a MessagingStyle notification that keeps its history across posts
 * (like a real chat app) and has a reply action that answers 1.5 s later.
 *
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_DUET --es text "'hi'"
 *   (with --es channel ai-news it comes from that channel instead of the main one)
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.SELECT_FAKE
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_SEND --es text "'hi'"
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_FORGET --es contains "'test text'"
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.FAKE_SHAPE
 *   am broadcast -n app.duetwatch/app.duetwatch.mobile.FakeDuetReceiver -a app.duetwatch.CHECK_UPDATE
 */
class FakeDuetReceiver : BroadcastReceiver() {

    private class Line(val text: String, val time: Long, val fromUser: Boolean, val channel: String)

    override fun onReceive(context: Context, intent: Intent) {
        val channel = intent.getStringExtra("channel") ?: MAIN
        when (intent.action) {
            ACTION_FAKE -> {
                history += Line(intent.getStringExtra("text") ?: "Hello from the fake Duet", System.currentTimeMillis(), false, channel)
                post(context, channel)
            }
            ACTION_SEND -> {
                // Same entry point as a /duet/send message from the watch.
                val id = UUID.randomUUID().toString()
                android.util.Log.i("FakeDuet", "FAKE_SEND id=$id")
                val bytes = SendRequest(id, intent.getStringExtra("text") ?: "").toBytes()
                val pending = goAsync()
                StateRepository.scope.launch {
                    try { PhoneMessageService.handleSend(context, bytes) } finally { pending.finish() }
                }
            }
            ACTION_FORGET -> {
                // Removes test messages from the stored thread, so a test on a real phone leaves no trace.
                val part = intent.getStringExtra("contains")?.takeIf { it.isNotBlank() } ?: return
                val pending = goAsync()
                StateRepository.scope.launch {
                    try {
                        StateRepository.get(context).update { s -> s.copy(messages = s.messages.filterNot { part in it.text }) }
                    } finally { pending.finish() }
                }
            }
            ACTION_SHAPE -> {
                // The stored thread without its text: side, status and length of each message, and how many files, links and tasks.
                val pending = goAsync()
                StateRepository.scope.launch {
                    try {
                        val shape = StateRepository.get(context).current().messages
                            .joinToString(" ") { "${if (it.fromUser) "U" else "C"}:${it.status.name.take(4)}:${it.text.length}" + "+${it.attachments.size}".takeIf { _ -> it.attachments.isNotEmpty() }.orEmpty() }
                        android.util.Log.i("FakeDuet", "thread: $shape")
                    } finally { pending.finish() }
                }
            }
            ACTION_UPDATE -> {
                // The same check the watchdog runs a few times a day. Not held as a broadcast: with a
                // watch to update it takes minutes.
                StateRepository.scope.launch {
                    Updater.check(context.applicationContext)
                    android.util.Log.i("FakeDuet", "update: ${Updater.status.value}")
                }
            }
            ACTION_SELECT -> {
                Settings(context).duetPackage = context.packageName
                DuetNotificationListener.packageChanged(context)
            }
            ACTION_REPLY -> {
                val said = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(KEY_REPLY)?.toString() ?: return
                history += Line(said, System.currentTimeMillis(), true, channel)
                post(context, channel)
                val pending = goAsync()
                Handler(Looper.getMainLooper()).postDelayed({
                    history += Line("Canned answer from the fake Duet.", System.currentTimeMillis(), false, channel)
                    post(context, channel)
                    pending.finish()
                }, 1500)
            }
        }
    }

    private fun post(context: Context, channel: String) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Fake Duet", NotificationManager.IMPORTANCE_DEFAULT))
        val me = Person.Builder().setName("You").setKey("me").build()
        val duet = Person.Builder().setName("Duet").setKey("duet").build()
        val style = Notification.MessagingStyle(me)
        if (channel != MAIN) style.conversationTitle = channel
        history.filter { it.channel == channel }.forEach { style.addMessage(it.text, it.time, if (it.fromUser) me else duet) }
        val reply = PendingIntent.getBroadcast(
            context, channel.hashCode(),
            Intent(ACTION_REPLY).setComponent(ComponentName(context, FakeDuetReceiver::class.java)).putExtra("channel", channel),
            PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val action = Notification.Action.Builder(Icon.createWithResource(context, android.R.drawable.ic_menu_send), "Reply", reply)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel("Reply").build())
            .build()
        nm.notify(channel.hashCode(), Notification.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setStyle(style)
            .addAction(action)
            .setOnlyAlertOnce(true)
            .addExtras(Bundle().apply { putString(NotificationParser.EXTRA_CHANNEL, "chan_fake$channel") })
            .build())
    }

    private companion object {
        const val ACTION_FAKE = "app.duetwatch.FAKE_DUET"
        const val ACTION_SEND = "app.duetwatch.FAKE_SEND"
        const val ACTION_FORGET = "app.duetwatch.FAKE_FORGET"
        const val ACTION_SHAPE = "app.duetwatch.FAKE_SHAPE"
        const val ACTION_SELECT = "app.duetwatch.SELECT_FAKE"
        const val ACTION_UPDATE = "app.duetwatch.CHECK_UPDATE"
        const val ACTION_REPLY = "app.duetwatch.FAKE_REPLY"
        const val CHANNEL = "fake_duet"
        const val KEY_REPLY = "reply"
        val history = mutableListOf<Line>()
    }
}
