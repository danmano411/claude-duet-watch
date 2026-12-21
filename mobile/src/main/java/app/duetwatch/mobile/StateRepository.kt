package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Status
import app.duetwatch.shared.appended
import app.duetwatch.shared.toDataMap
import app.duetwatch.shared.toPhoneState
import kotlin.math.abs
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

private const val ECHO_WINDOW_MILLIS = 2 * 60 * 1000L

/**
 * Incoming Duet messages. The user's own echoed messages are dropped when a SENT message with the
 * same text was sent within 2 minutes of the echo's own timestamp (stable across re-posts of the history).
 */
fun PhoneState.withIncoming(incoming: List<ChatMessage>): PhoneState {
    var out = messages
    for (m in incoming) {
        if (m.fromUser && out.any { it.fromUser && it.status == Status.SENT && it.text == m.text && abs(m.timeMillis - it.timeMillis) <= ECHO_WINDOW_MILLIS }) continue
        out = out.appended(m)
    }
    return copy(messages = out)
}

/**
 * A message sent from the watch. Duet may echo it before we get here, so drop an echo (same
 * text, from the user, read from Duet's notification) stamped within 2 minutes of the send,
 * the same rule as [withIncoming].
 */
fun PhoneState.withSent(sent: ChatMessage): PhoneState =
    copy(messages = messages
        .filterNot {
            it.fromUser && it.status == Status.RECEIVED && it.id != sent.id && it.text == sent.text &&
                abs(it.timeMillis - sent.timeMillis) <= ECHO_WINDOW_MILLIS
        }
        .appended(sent))

private const val SAME_START = 40
private const val MIN_PREFIX = 12

// Duet's screen shows rendered text and its notification the raw text, so compare letters and digits only.
private fun String.letters() = filter { it.isLetterOrDigit() }
/** [growing]: [known] is the newest message, which may be an answer caught while it was still short. */
private fun sameText(known: String, shown: String, growing: Boolean) =
    known == shown ||
        (known.length >= SAME_START && shown.length >= SAME_START && known.take(SAME_START) == shown.take(SAME_START)) ||
        (minOf(known.length, shown.length) >= MIN_PREFIX && (known.startsWith(shown) || shown.startsWith(known))) ||
        (growing && known.isNotEmpty() && shown.startsWith(known))

/**
 * Merges what Duet's open conversation shows ([lines], top to bottom) into the thread. A line that
 * is already here (same side, same text or one a start of the other, as with an answer still being
 * written) keeps its place and id and takes the longer text. A new line goes in front of the next
 * line that is already here, or at the end.
 * ponytail: the screen has no times, so a new line takes its neighbour's time, or [now] at the end.
 */
fun PhoneState.withScreen(lines: List<ScreenLine>, now: Long = System.currentTimeMillis()): PhoneState {
    val keys = messages.map { it.text.letters() }
    val ids = messages.mapTo(HashSet()) { it.id }
    fun added(line: ScreenLine, time: Long): ChatMessage {
        var id = NotificationParser.id("screen", line.fromUser, line.text)
        while (!ids.add(id)) id = NotificationParser.id(id) // the same text twice still needs two ids
        return ChatMessage(id, line.text, line.fromUser, time, Status.RECEIVED)
    }
    val out = ArrayList<ChatMessage>()
    val waiting = ArrayList<ScreenLine>()
    var next = 0
    for (line in lines) {
        val key = line.text.letters()
        val i = (next until messages.size).firstOrNull { messages[it].fromUser == line.fromUser && sameText(keys[it], key, growing = it == messages.lastIndex && !line.fromUser) }
        if (i == null) {
            waiting += line
            continue
        }
        while (next < i) out += messages[next++]
        waiting.forEach { out += added(it, messages[i].timeMillis) }
        waiting.clear()
        val m = messages[next++]
        out += if (!m.fromUser && line.text.length > m.text.length) m.copy(text = line.text) else m
    }
    while (next < messages.size) out += messages[next++]
    waiting.forEach { out += added(it, now) }
    // appended() also cuts long text and keeps the newest MAX_MESSAGES.
    return copy(messages = out.fold(emptyList()) { all, m -> all.appended(m) })
}

private const val NOTICE_WINDOW_MILLIS = 10_000L // Duet's notice followed the reply by 250 ms on a real phone

/**
 * Duet posted, at [noticeTime], that it could not send a reply: that is the newest message passed
 * to it in the seconds before. A notice that arrives before the send is recorded marks nothing,
 * and the message stays SENT.
 */
fun PhoneState.withSendFailed(noticeTime: Long): PhoneState {
    val i = messages.indexOfLast { it.fromUser && it.status == Status.SENT && noticeTime - it.timeMillis in 0..NOTICE_WINDOW_MILLIS }
    return if (i < 0) this else copy(messages = messages.toMutableList().also { it[i] = it[i].copy(status = Status.FAILED) })
}

class StateRepository private constructor(private val context: Context) {
    private val mutex = Mutex()
    private var loaded = false
    private val _state = MutableStateFlow(PhoneState())
    private val _error = MutableStateFlow<String?>(null)

    val state: StateFlow<PhoneState> = _state
    /** Why the Data Layer is unusable (for example no Wear OS setup on this phone), or null. */
    val error: StateFlow<String?> = _error

    suspend fun update(transform: (PhoneState) -> PhoneState): PhoneState = mutex.withLock {
        var applied = false
        try {
            val data = Wearable.getDataClient(context)
            load(data)
            _state.value = transform(_state.value)
            applied = true
            val req = PutDataMapRequest.create(Protocol.PATH_STATE).apply { dataMap.putAll(_state.value.toDataMap()) }
            data.putDataItem(req.asPutDataRequest().setUrgent()).await()
            _error.value = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep the in-memory state so the phone UI still works, and show why the watch is not updated.
            Log.w(TAG, "Data Layer unavailable: ${e.javaClass.simpleName}")
            _error.value = "Watch link unavailable: ${e.message ?: e.javaClass.simpleName}"
            if (!applied) _state.value = transform(_state.value)
        }
        Log.i(TAG, "state: ${_state.value.messages.size} messages, canReply=${_state.value.canReply}")
        _state.value
    }

    private suspend fun load(data: DataClient) {
        if (loaded) return
        loaded = true // if reading fails, carry on with what is in memory
        val items = data.getDataItems(PutDataMapRequest.create(Protocol.PATH_STATE).uri).await()
        try {
            // The stored canReply belongs to an earlier process; the reply action only lives in memory.
            items.firstOrNull()?.let {
                _state.value = DataMapItem.fromDataItem(it).dataMap.toPhoneState()
                    .copy(canReply = ReplyCache.has(Settings(context).duetPackage))
            }
        } finally {
            items.release()
        }
    }

    /** The stored state, read from the DataItem first if this process has not yet. */
    suspend fun current(): PhoneState = mutex.withLock {
        try {
            load(Wearable.getDataClient(context))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not read stored state: ${e.javaClass.simpleName}")
        }
        _state.value
    }

    /** Number of reachable watches; throws if the Wearable API is unavailable. */
    suspend fun connectedWatches(): Int = Wearable.getNodeClient(context).connectedNodes.await().size

    companion object {
        private const val TAG = "DuetState"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        @Volatile private var instance: StateRepository? = null
        fun get(context: Context): StateRepository = instance ?: synchronized(this) {
            instance ?: StateRepository(context.applicationContext).also { instance = it }
        }
    }
}
