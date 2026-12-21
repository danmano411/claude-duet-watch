package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Protocol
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
            val started = System.currentTimeMillis()
            val status = DuetSender(context).send(req.text)
            Log.i(TAG, "send: result $status")
            val sent = ChatMessage(req.id, req.text, fromUser = true, timeMillis = started, status = status)
            StateRepository.get(context).update {
                it.withSent(sent, started).copy(canReply = ReplyCache.has(Settings(context).duetPackage))
            }
        }
    }
}
