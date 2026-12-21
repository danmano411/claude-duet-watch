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

/**
 * Duet said it could not send a reply: that is the newest message passed to it, if it is recent.
 * ponytail: if Duet's notice arrives before the send is recorded (it took 250 ms on a real phone,
 * recording takes about 30), nothing is marked and the message stays SENT.
 */
fun PhoneState.withLastSendFailed(now: Long = System.currentTimeMillis()): PhoneState {
    val i = messages.indexOfLast { it.fromUser && it.status == Status.SENT && now - it.timeMillis <= ECHO_WINDOW_MILLIS }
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
