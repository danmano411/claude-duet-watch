package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import app.duetwatch.shared.appended
import app.duetwatch.shared.toSendRequest
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class PhoneMessageService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            Protocol.PATH_SEND -> send(event.data)
            Protocol.PATH_LOCK -> PhoneLock.onWatchAsked(this, event.sourceNodeId)
            Protocol.PATH_VERSION -> Updater.onWatchAnswer(event.sourceNodeId, event.data)
        }
    }

    private fun send(data: ByteArray) = runBlocking { handleSend(this@PhoneMessageService, data) }

    companion object {
        private const val TAG = "DuetService"
        private const val LISTENER_WAIT_MILLIS = 7000L // longer than ListenerRepair needs, shorter than the watch waits

        // One request at a time: the same message arrives here and through the notification
        // listener's live listener, and sendOnce must see the first copy recorded before the second.
        private val sendLock = Mutex()

        /** Handles a /duet/send payload; the live listener and the debug fake call this directly too. */
        suspend fun handleSend(context: Context, data: ByteArray) = sendLock.withLock {
            val req = data.toSendRequest()
            if (req == null) {
                Log.w(TAG, "send: ignored malformed request")
                return@withLock
            }
            // A watch message can be what started this process. Give the notification listener a
            // moment to reconnect and find Duet's reply action before deciding there is none.
            if (!DuetNotificationListener.connected.value && ListenerRepair.accessGranted(context)) {
                val ready = withTimeoutOrNull(LISTENER_WAIT_MILLIS) { DuetNotificationListener.connected.first { it } }
                Log.i(TAG, "send: waited for the listener, connected=${ready != null}")
            }
            // Anything still held goes first, so messages reach Duet in the order they were spoken.
            // This also covers an unlock that was never announced to this app.
            flushHeldLocked(context)
            val repo = StateRepository.get(context)
            val status = sendOnce(req, repo::current, DuetSender(context)::send, { Settings(context).sentBefore[it] }) { sent ->
                repo.update { it.withSent(sent).copy(canReply = ReplyCache.has(Settings(context).duetPackage)) }
            }
            // A repeat means the watch never saw the record; write it again in case that write failed.
            if (status == null) repo.update { it }
            Log.i(TAG, if (status == null) "send: repeated id, not sent again" else "send: result $status")
        }

        /** Sends what was kept while the phone was locked, oldest first. Stops if it is still locked. */
        suspend fun flushHeld(context: Context) = sendLock.withLock { flushHeldLocked(context) }

        private suspend fun flushHeldLocked(context: Context) {
            val repo = StateRepository.get(context)
            val sender = DuetSender(context)
            for (m in repo.current().messages.filter { it.fromUser && it.status == Status.HELD }) {
                // Another channel may have been chosen while the one before it went out.
                if (repo.current().messages.none { it.id == m.id && it.status == Status.HELD }) continue
                val started = System.currentTimeMillis()
                val status = sender.send(m.text)
                // No reply action right now (the listener may be reconnecting) is no reason to give
                // up on it either: it stays held for the next unlock, notification or send.
                if (status == Status.HELD || status == Status.NEEDS_PHONE) return
                // Stamped with when it really went out, so Duet's echo of it is recognised as the same message.
                repo.update { it.copy(messages = it.messages.appended(m.copy(status = status, timeMillis = started))) }
                Log.i(TAG, "held message: result $status")
            }
        }

        /**
         * Passes [req] to Duet and records it, unless the stored state already has its id: the
         * watch retries with the same id, and Duet must never get one request twice. Null for a
         * repeat. One that went out but has left the stored state since, [sentBefore] says when, is
         * recorded again as sent: that is what the watch waits for.
         * Race-free: handleSend runs one request at a time, and [record] has updated the
         * stored state before the next one starts.
         */
        internal suspend fun sendOnce(
            req: SendRequest,
            stored: suspend () -> PhoneState,
            send: suspend (String) -> Status,
            sentBefore: (String) -> Long? = { null },
            record: suspend (ChatMessage) -> Unit,
        ): Status? {
            if (stored().messages.any { it.id == req.id }) return null
            sentBefore(req.id)?.let { time ->
                record(ChatMessage(req.id, req.text, fromUser = true, timeMillis = time, status = Status.SENT))
                return null
            }
            val started = System.currentTimeMillis()
            val status = send(req.text)
            record(ChatMessage(req.id, req.text, fromUser = true, timeMillis = started, status = status))
            return status
        }
    }
}
