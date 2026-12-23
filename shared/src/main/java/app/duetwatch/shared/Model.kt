package app.duetwatch.shared

/** HELD: the phone is locked and keeps the message until it is unlocked, because Duet refuses replies while locked. */
enum class Status { RECEIVED, SENT, NEEDS_PHONE, FAILED, HELD }

data class ChatMessage(
    val id: String,
    val text: String,
    val fromUser: Boolean,
    val timeMillis: Long,
    val status: Status,
    val cut: Boolean = false, // only the start is here: the rest is on the phone
)

data class PhoneState(
    val messages: List<ChatMessage> = emptyList(), // oldest first
    val listenerEnabled: Boolean = false,          // notification access granted
    val duetPackageSet: Boolean = false,
    val canReply: Boolean = false,                 // a reply action is cached right now
    val canLock: Boolean = false,                  // the phone app may lock the phone (its device admin is on)
)

/** All that Duet's notification says when it has no preview of a long reply. */
const val NO_PREVIEW = "New message"

val ChatMessage.noPreview get() = !fromUser && cut && text == NO_PREVIEW

/** [ChatMessage.text] as it is put in front of the user. */
val ChatMessage.shownText get() = if (noPreview) "Long message" else text

/** id = UUID made on the watch. */
data class SendRequest(val id: String, val text: String)
