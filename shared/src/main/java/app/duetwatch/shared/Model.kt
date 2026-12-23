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

/** id = UUID made on the watch. */
data class SendRequest(val id: String, val text: String)
