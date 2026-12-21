package app.duetwatch.shared

enum class Status { RECEIVED, SENT, NEEDS_PHONE, FAILED }

data class ChatMessage(
    val id: String,
    val text: String,
    val fromUser: Boolean,
    val timeMillis: Long,
    val status: Status,
)

data class PhoneState(
    val messages: List<ChatMessage> = emptyList(), // oldest first
    val listenerEnabled: Boolean = false,          // notification access granted
    val duetPackageSet: Boolean = false,
    val canReply: Boolean = false,                 // a reply action is cached right now
)

/** id = UUID made on the watch. */
data class SendRequest(val id: String, val text: String)
