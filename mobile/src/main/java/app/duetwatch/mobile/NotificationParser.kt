package app.duetwatch.mobile

import android.app.Notification
import android.app.Person
import android.app.RemoteInput
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Status
import java.security.MessageDigest

object NotificationParser {
    data class Parsed(val messages: List<ChatMessage>, val replyAction: Notification.Action?)

    private val EMPTY = Parsed(emptyList(), null)

    /** Call only after the package check has passed: this reads the notification's content. */
    fun parse(sbn: StatusBarNotification): Parsed = parse(sbn.key, sbn.notification)

    internal fun parse(key: String, n: Notification): Parsed {
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return EMPTY
        val extras = n.extras
        val styled = BundleCompat.getParcelableArray(extras, Notification.EXTRA_MESSAGES, Bundle::class.java)
        val messages = if (styled != null) {
            val self = BundleCompat.getParcelable(extras, Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(styled).mapNotNull { m ->
                val text = m.text?.toString()
                if (text.isNullOrBlank()) null
                else chat(key, m.timestamp, text, fromUser = m.senderPerson.let { it == null || it == self })
            }
        } else {
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            if (text.isNullOrBlank()) emptyList() else listOf(chat(key, n.`when`, text, fromUser = false))
        }
        return Parsed(messages, replyAction(n))
    }

    // Stable across re-posts: the same message in a re-sent history gets the same id.
    private fun chat(key: String, time: Long, text: String, fromUser: Boolean) = ChatMessage(
        id = MessageDigest.getInstance("SHA-256").digest("$key|$time|$text".toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }, // 16 hex chars: ids must stay short
        text = text,
        fromUser = fromUser,
        timeMillis = time,
        status = Status.RECEIVED,
    )

    @Suppress("DEPRECATION")
    private fun replyAction(n: Notification): Notification.Action? =
        (n.actions.orEmpty().asList() + Notification.WearableExtender(n).actions)
            .firstOrNull { a -> a.freeFormInput() != null }

    fun Notification.Action.freeFormInput(): RemoteInput? = remoteInputs?.firstOrNull { it.allowFreeFormInput }
}
