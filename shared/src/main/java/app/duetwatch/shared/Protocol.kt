package app.duetwatch.shared

import com.google.android.gms.wearable.DataMap

object Protocol {
    const val CAPABILITY_PHONE = "duet_phone" // advertised by mobile in res/values/wear.xml
    const val PATH_SEND = "/duet/send"        // watch -> phone message, payload = SendRequest.toBytes()
    const val PATH_STATE = "/duet/state"      // phone -> watch DataItem holding PhoneState
    const val PATH_SCORES = "/duet/scores"    // phone -> watch DataItem holding Scores
    const val PATH_LOCK = "/duet/lock"        // watch -> phone: lock now, and ask for the PIN at the next unlock
    const val PATH_LOCKED = "/duet/locked"    // phone -> watch answer, payload = one byte, 1 = locked
    const val PATH_VERSION = "/duet/version"  // phone -> watch: empty, a question. watch -> phone: its version, + " blocked" if it may not install
    const val PATH_APK = "/duet/apk"          // phone -> watch channel carrying a newer watch APK
    // The watch opens these on the phone with RemoteActivityHelper (Android blocks activity
    // starts from a background service). Handled by mobile's TrampolineActivity.
    const val URI_OPEN = "duetwatch://open"
    const val URI_SHARE = "duetwatch://share" // + "?id=<id of a NEEDS_PHONE message>"
    const val MAX_MESSAGES = 60               // Duet answers in several short messages
    const val MAX_TEXT_BYTES = 4000           // UTF-8, per message
    const val MAX_THREAD_BYTES = 90_000       // text plus MESSAGE_BYTES each: under the 100 KB DataItem limit
    const val MESSAGE_BYTES = 200             // what a message takes besides its text
}

private const val MESSAGES = "messages"
private const val LISTENER = "listenerEnabled"
private const val PACKAGE_SET = "duetPackageSet"
private const val CAN_REPLY = "canReply"
private const val CAN_LOCK = "canLock"
private const val PAUSE_ENDS = "pauseEnds"
private const val ID = "id"
private const val TEXT = "text"
private const val FROM_USER = "fromUser"
private const val TIME = "time"
private const val STATUS = "status"
private const val CUT = "cut"
private const val ATTACHED = "attached"              // names, and at the same places what stands beside them
private const val ATTACHED_DETAILS = "attachedDetails"

fun PhoneState.toDataMap(): DataMap = DataMap().apply {
    putDataMapArrayList(MESSAGES, ArrayList(messages.map { m ->
        DataMap().apply {
            putString(ID, m.id)
            putString(TEXT, m.text)
            putBoolean(FROM_USER, m.fromUser)
            putLong(TIME, m.timeMillis)
            putString(STATUS, m.status.name)
            putBoolean(CUT, m.cut)
            if (m.attachments.isNotEmpty()) {
                putStringArray(ATTACHED, m.attachments.map { it.name }.toTypedArray())
                putStringArray(ATTACHED_DETAILS, m.attachments.map { it.detail }.toTypedArray())
            }
        }
    }))
    putBoolean(LISTENER, listenerEnabled)
    putBoolean(PACKAGE_SET, duetPackageSet)
    putBoolean(CAN_REPLY, canReply)
    putBoolean(CAN_LOCK, canLock)
    putBoolean(PAUSE_ENDS, pauseEnds)
}

fun DataMap.toPhoneState(): PhoneState = PhoneState(
    messages = getDataMapArrayList(MESSAGES).orEmpty().map { m ->
        ChatMessage(
            id = m.getString(ID).orEmpty(),
            text = m.getString(TEXT).orEmpty(),
            fromUser = m.getBoolean(FROM_USER),
            timeMillis = m.getLong(TIME),
            status = Status.entries.firstOrNull { it.name == m.getString(STATUS) } ?: Status.RECEIVED,
            cut = m.getBoolean(CUT), // absent from an older phone app: false
            attachments = m.getStringArray(ATTACHED).orEmpty().zip(m.getStringArray(ATTACHED_DETAILS).orEmpty(), ::Attachment),
        )
    },
    listenerEnabled = getBoolean(LISTENER),
    duetPackageSet = getBoolean(PACKAGE_SET),
    canReply = getBoolean(CAN_REPLY),
    canLock = getBoolean(CAN_LOCK),
    pauseEnds = getBoolean(PAUSE_ENDS), // absent from an older phone app: false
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
    if (id.isNullOrBlank() || text.isNullOrBlank()) null else SendRequest(id, text)
} catch (e: RuntimeException) {
    null
}

/**
 * Dedup by id (existing entry is replaced in place), truncate text to MAX_TEXT_BYTES of UTF-8
 * (ending in an ellipsis, and marked cut), keep the newest MAX_MESSAGES, fewer when their text
 * would pass MAX_THREAD_BYTES. What the screen showed with a message stays when the new one does not say.
 */
fun List<ChatMessage>.appended(msg: ChatMessage): List<ChatMessage> {
    val text = msg.text.truncatedUtf8(Protocol.MAX_TEXT_BYTES)
    val i = indexOfFirst { it.id == msg.id }
    val attached = msg.attachments.ifEmpty { getOrNull(i)?.attachments.orEmpty() }
    val m = msg.copy(text = text, cut = msg.cut || text != msg.text, attachments = attached)
    val out = if (i >= 0) toMutableList().also { it[i] = m } else this + m
    var bytes = 0
    return out.takeLast(Protocol.MAX_MESSAGES).takeLastWhile {
        bytes += it.text.toByteArray().size + it.attachments.sumOf { a -> (a.name + a.detail).toByteArray().size } + Protocol.MESSAGE_BYTES
        bytes <= Protocol.MAX_THREAD_BYTES
    }
}

/** Cuts on a code point boundary so an emoji is never split. */
private fun String.truncatedUtf8(maxBytes: Int): String {
    if (toByteArray().size <= maxBytes) return this
    val out = StringBuilder()
    var bytes = 3 // the ellipsis
    var i = 0
    while (i < length) {
        val cp = codePointAt(i)
        val n = when {
            cp < 0x80 -> 1
            cp < 0x800 -> 2
            cp < 0x10000 -> 3
            else -> 4
        }
        if (bytes + n > maxBytes) break
        out.appendCodePoint(cp)
        bytes += n
        i += Character.charCount(cp)
    }
    return out.append('…').toString()
}
