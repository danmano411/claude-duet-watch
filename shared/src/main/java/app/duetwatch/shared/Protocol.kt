package app.duetwatch.shared

import com.google.android.gms.wearable.DataMap

object Protocol {
    const val CAPABILITY_PHONE = "duet_phone" // advertised by mobile in res/values/wear.xml
    const val PATH_OPEN = "/duet/open"        // watch -> phone message, empty payload
    const val PATH_SEND = "/duet/send"        // watch -> phone message, payload = SendRequest.toBytes()
    const val PATH_STATE = "/duet/state"      // phone -> watch DataItem holding PhoneState
    const val MAX_MESSAGES = 20
    const val MAX_TEXT_CHARS = 4000
}

private const val MESSAGES = "messages"
private const val LISTENER = "listenerEnabled"
private const val PACKAGE_SET = "duetPackageSet"
private const val CAN_REPLY = "canReply"
private const val ID = "id"
private const val TEXT = "text"
private const val FROM_USER = "fromUser"
private const val TIME = "time"
private const val STATUS = "status"

fun PhoneState.toDataMap(): DataMap = DataMap().apply {
    putDataMapArrayList(MESSAGES, ArrayList(messages.map { m ->
        DataMap().apply {
            putString(ID, m.id)
            putString(TEXT, m.text)
            putBoolean(FROM_USER, m.fromUser)
            putLong(TIME, m.timeMillis)
            putString(STATUS, m.status.name)
        }
    }))
    putBoolean(LISTENER, listenerEnabled)
    putBoolean(PACKAGE_SET, duetPackageSet)
    putBoolean(CAN_REPLY, canReply)
}

fun DataMap.toPhoneState(): PhoneState = PhoneState(
    messages = getDataMapArrayList(MESSAGES).orEmpty().map { m ->
        ChatMessage(
            id = m.getString(ID).orEmpty(),
            text = m.getString(TEXT).orEmpty(),
            fromUser = m.getBoolean(FROM_USER),
            timeMillis = m.getLong(TIME),
            status = Status.entries.firstOrNull { it.name == m.getString(STATUS) } ?: Status.RECEIVED,
        )
    },
    listenerEnabled = getBoolean(LISTENER),
    duetPackageSet = getBoolean(PACKAGE_SET),
    canReply = getBoolean(CAN_REPLY),
)

fun SendRequest.toBytes(): ByteArray = DataMap().apply {
    putString(ID, id)
    putString(TEXT, text)
}.toByteArray()

/** Null on malformed input. */
fun ByteArray.toSendRequest(): SendRequest? = try {
    val m = DataMap.fromByteArray(this)
    val id = m.getString(ID)
    val text = m.getString(TEXT)
    if (id == null || text == null) null else SendRequest(id, text)
} catch (e: RuntimeException) {
    null
}

/**
 * Dedup by id (existing entry is replaced in place), truncate text to MAX_TEXT_CHARS
 * (ending in an ellipsis), keep the newest MAX_MESSAGES.
 */
fun List<ChatMessage>.appended(msg: ChatMessage): List<ChatMessage> {
    val m = if (msg.text.length > Protocol.MAX_TEXT_CHARS) {
        msg.copy(text = msg.text.take(Protocol.MAX_TEXT_CHARS - 1) + "…")
    } else msg
    val i = indexOfFirst { it.id == m.id }
    val out = if (i >= 0) toMutableList().also { it[i] = m } else this + m
    return out.takeLast(Protocol.MAX_MESSAGES)
}
