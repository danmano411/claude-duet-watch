package app.duetwatch.mobile

import android.app.Notification
import android.app.Person
import android.app.RemoteInput
import android.os.Bundle
import android.service.notification.StatusBarNotification
import androidx.core.os.BundleCompat
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.NO_PREVIEW
import app.duetwatch.shared.Status
import java.security.MessageDigest

// Android cuts each notification text to Notification.MAX_CHARSEQUENCE_LENGTH (hidden, 1024 on Android 15).
internal const val NOTIFICATION_MAX_CHARS = 1024

object NotificationParser {
    data class Parsed(val messages: List<ChatMessage>, val replyAction: Notification.Action?)

    private val EMPTY = Parsed(emptyList(), null)

    // ponytail: read off Claude Duet 1.261225 (December 2026). If Duet renames them, no notification
    // says where it is from, and none is used: better no message than one in the wrong channel.
    const val EXTRA_CHANNEL = "com.anthropic.claude.notification.extra.SESSION_NOTIF_GROUP_ID"
    const val EXTRA_THREAD = "com.anthropic.claude.notification.extra.SESSION_NOTIF_THREAD_ID"

    /** The Duet channel [n] is from: a channel has its name as the conversation's title, the main one has none. Null if it does not say. */
    fun channel(n: Notification): Channel? {
        val id = n.extras.getString(EXTRA_CHANNEL)?.takeIf { it.startsWith("chan_") } ?: return null
        return Channel(id, n.extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString().orEmpty().trim())
    }

    /** Call only after the package check has passed: this reads the notification's content. */
    fun parse(sbn: StatusBarNotification): Parsed = parse(sbn.key, sbn.notification)

    internal fun parse(key: String, n: Notification): Parsed {
        val skip = Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT or Notification.FLAG_FOREGROUND_SERVICE
        if (n.flags and skip != 0) return EMPTY
        val extras = n.extras
        val styled = BundleCompat.getParcelableArray(extras, Notification.EXTRA_MESSAGES, Bundle::class.java)
        val messages = if (styled != null) {
            val self = BundleCompat.getParcelable(extras, Notification.EXTRA_MESSAGING_PERSON, Person::class.java)
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(styled).mapNotNull { m ->
                val text = m.text?.toString()
                if (text.isNullOrBlank()) null
                else {
                    val sender = m.senderPerson
                    val fromUser = sender == null || same(sender, self)
                    // No text in the id: a message updated in place keeps its id and replaces its bubble.
                    chat(id(key, m.timestamp, sender?.key ?: sender?.name), m.timestamp, text, fromUser)
                }
            }
        } else {
            val text = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
            if (text.isNullOrBlank()) emptyList() else listOf(chat(id(key, text), n.`when`, text, fromUser = false))
        }
        return Parsed(messages, replyAction(n))
    }

    // Person.equals compares icon bitmaps by reference, which breaks after parcelling: use key, else name.
    internal fun same(a: Person, b: Person?): Boolean = when {
        b == null -> false
        a.key != null && b.key != null -> a.key == b.key
        else -> a.name?.toString() == b.name?.toString()
    }

    // Fixed length (16 hex chars) so ids stay small in the DataItem; stable across re-posts.
    internal fun id(vararg parts: Any?): String =
        MessageDigest.getInstance("SHA-256").digest(parts.joinToString("|").toByteArray())
            .take(8).joinToString("") { "%02x".format(it) }

    // Duet joins the lines and list items of Claude's messages with " \u00b7 ".
    private fun chat(id: String, time: Long, text: String, fromUser: Boolean) = ChatMessage(
        id = id, text = if (fromUser) WatchInstructions.unmarked(text) else text.replace(" \u00b7 ", "\n"),
        fromUser = fromUser, timeMillis = time, status = Status.RECEIVED,
        cut = text.length >= NOTIFICATION_MAX_CHARS || (!fromUser && text == NO_PREVIEW),
    )

    // A reply to a thread stays in that thread, so its action is not one for the channel.
    @Suppress("DEPRECATION")
    private fun replyAction(n: Notification): Notification.Action? =
        if (n.extras.getString(EXTRA_THREAD) != null) null else (n.actions.orEmpty().asList() + Notification.WearableExtender(n).actions)
            .firstOrNull { a -> a.freeFormInput() != null }

    fun Notification.Action.freeFormInput(): RemoteInput? = remoteInputs?.firstOrNull { it.allowFreeFormInput }
}
