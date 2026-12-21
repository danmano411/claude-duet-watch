package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import app.duetwatch.shared.toSendRequest
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.WearableListenerService
import kotlinx.coroutines.runBlocking

class PhoneMessageService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        when (event.path) {
            Protocol.PATH_SEND -> send(event.data)
        }
    }

    private fun send(data: ByteArray) = runBlocking { handleSend(this@PhoneMessageService, data) }

    companion object {
        private const val TAG = "DuetService"

        /** Handles a /duet/send payload; the debug fake calls this directly too. */
        suspend fun handleSend(context: Context, data: ByteArray) {
            val req = data.toSendRequest()
            if (req == null) {
                Log.w(TAG, "send: ignored malformed request")
                return
            }
            val repo = StateRepository.get(context)
            val status = sendOnce(req, repo::current, DuetSender(context)::send) { sent ->
                repo.update { it.withSent(sent).copy(canReply = ReplyCache.has(Settings(context).duetPackage)) }
            }
            // A repeat means the watch never saw the record; write it again in case that write failed.
            if (status == null) repo.update { it }
            Log.i(TAG, if (status == null) "send: repeated id, not sent again" else "send: result $status")
        }

        /**
         * Passes [req] to Duet and records it, unless the stored state already has its id: the
         * watch retries with the same id, and Duet must never get one request twice. Null for a
         * repeat. Race-free: the service handles one message at a time (onMessageReceived blocks
         * in runBlocking until this returns), and [record] has updated the stored state by then.
         */
        internal suspend fun sendOnce(
            req: SendRequest,
            stored: suspend () -> PhoneState,
            send: suspend (String) -> Status,
            record: suspend (ChatMessage) -> Unit,
        ): Status? {
            if (stored().messages.any { it.id == req.id }) return null
            val started = System.currentTimeMillis()
            val status = send(req.text)
            record(ChatMessage(req.id, req.text, fromUser = true, timeMillis = started, status = status))
            return status
        }
    }
}
