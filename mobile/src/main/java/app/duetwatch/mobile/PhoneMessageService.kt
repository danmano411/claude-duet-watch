package app.duetwatch.mobile

import android.content.ActivityNotFoundException
import android.content.Intent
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
            Protocol.PATH_OPEN -> open()
            Protocol.PATH_SEND -> send(event.data)
        }
    }

    private fun open() {
        val pkg = Settings(this).duetPackage
        val intent = pkg?.let { packageManager.getLaunchIntentForPackage(it) }
        if (intent == null) {
            Log.w(TAG, "open: no launchable Duet app chosen")
            return
        }
        try {
            // Relies on the app holding a system-bound NotificationListenerService; see README.
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            Log.i(TAG, "open: started Duet")
        } catch (e: ActivityNotFoundException) {
            Log.w(TAG, "open: Duet not launchable")
        }
    }

    // Runs on a WearableListenerService worker thread, so blocking here is fine and keeps the service alive.
    private fun send(data: ByteArray) = runBlocking {
        val req = data.toSendRequest()
        if (req == null) {
            Log.w(TAG, "send: ignored malformed request")
            return@runBlocking
        }
        val started = System.currentTimeMillis()
        val status = DuetSender(this@PhoneMessageService).send(req.text)
        Log.i(TAG, "send: result $status")
        val sent = ChatMessage(req.id, req.text, fromUser = true, timeMillis = started, status = status)
        StateRepository.get(this@PhoneMessageService).update {
            it.withSent(sent, started).copy(canReply = ReplyCache.action != null)
        }
    }

    private companion object {
        const val TAG = "DuetService"
    }
}
