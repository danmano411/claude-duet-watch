package app.duetwatch.mobile

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.service.notification.NotificationListenerService
import android.service.notification.NotificationListenerService.RankingMap
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.content.ContextCompat
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class DuetNotificationListener : NotificationListenerService() {

    // Watch messages are also taken here, in the process the system keeps alive for this listener.
    // PhoneMessageService alone is not enough: on a locked Redmagic the system received the
    // message but never started that service, and the message was lost.
    private val onWatchMessage = MessageClient.OnMessageReceivedListener { event ->
        if (event.path == Protocol.PATH_SEND) {
            val context = applicationContext
            StateRepository.scope.launch { PhoneMessageService.handleSend(context, event.data) }
        }
    }

    // Messages kept while the phone was locked go out as soon as it is unlocked.
    private val onUnlock = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = sendHeld()
    }

    private fun sendHeld() {
        val context = applicationContext
        StateRepository.scope.launch { PhoneMessageService.flushHeld(context) }
    }

    override fun onListenerConnected() {
        Log.i(TAG, "listener connected")
        instance = this
        Wearable.getMessageClient(this).addListener(onWatchMessage)
            .addOnFailureListener { Log.w(TAG, "watch message listener not added: ${it.javaClass.simpleName}") }
        ContextCompat.registerReceiver(this, onUnlock, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_NOT_EXPORTED)
        catchUp()
        connected.value = true
        sendHeld() // this process may have started after the unlock
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "listener disconnected")
        drop()
    }

    // The system can also destroy the service without the disconnect callback (seen when the
    // component is stopped), so both ends clear the same things.
    override fun onDestroy() {
        drop()
        super.onDestroy()
    }

    private fun drop() {
        if (instance !== this) return
        instance = null
        connected.value = false
        Wearable.getMessageClient(this).removeListener(onWatchMessage)
        unregisterReceiver(onUnlock)
        ReplyCache.clear()
        launchUpdate { it.copy(listenerEnabled = false, canReply = false) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (sbn.packageName == Settings(this).duetPackage) Log.i(TAG, "duet notification removed, reason=$reason")
    }

    /** Rebuilds the reply cache and messages from what is in the shade for the chosen package. */
    private fun catchUp() {
        val pkg = Settings(this).duetPackage
        ReplyCache.clear()
        val active = if (pkg == null) emptyList() else activeNotifications.filter { it.packageName == pkg }
        active.forEach(::handle)
        launchUpdate { it.copy(listenerEnabled = true, duetPackageSet = pkg != null, canReply = ReplyCache.has(pkg)) }
    }

    private fun handle(sbn: StatusBarNotification) {
        val pkg = Settings(this).duetPackage
        // Package check first: nothing else about the notification is read before it passes.
        if (pkg == null || sbn.packageName != pkg) {
            Log.d(TAG, "ignored a notification from another package")
            return
        }
        // Duet's own notice that it could not send a reply we passed to it. Not a message from Claude.
        if (sbn.tag?.startsWith(SEND_FAILED_TAG) == true) {
            Log.w(TAG, "duet reported a reply as not sent")
            launchUpdate { it.withLastSendFailed() }
            return
        }
        val parsed = NotificationParser.parse(sbn)
        parsed.replyAction?.let { ReplyCache.set(pkg, it) }
        // Duet writes its refusal of a locked reply into the thread as if the user had said it.
        val messages = parsed.messages.filterNot { it.fromUser && LOCKED_NOTICE in it.text }
        Log.i(TAG, "duet notification: ${messages.size} messages, reply=${ReplyCache.has(pkg)}")
        launchUpdate { it.withIncoming(messages).copy(canReply = ReplyCache.has(pkg)) }
    }

    private fun launchUpdate(transform: (PhoneState) -> PhoneState) {
        val repo = StateRepository.get(this)
        StateRepository.scope.launch { repo.update(transform) }
    }

    companion object {
        private const val TAG = "DuetListener"
        // ponytail: tag prefix read off Claude Duet's "Couldn't send your response" notification
        // (December 2026). If Duet renames it, the notice shows up as a message again.
        private const val SEND_FAILED_TAG = "answer_not_sent"
        // ponytail: same ceiling, the wording of Duet's "Couldn't send while your device was locked." line.
        private const val LOCKED_NOTICE = "send while your device was locked"
        @Volatile private var instance: DuetNotificationListener? = null

        /** True once the shade has been read into [ReplyCache] in this process. */
        val connected = MutableStateFlow(false)

        /** The chosen Duet app changed: forget the old app's reply action and messages, then re-read the shade. */
        fun packageChanged(context: Context) {
            ReplyCache.clear()
            val repo = StateRepository.get(context)
            val pkgSet = Settings(context).duetPackage != null
            StateRepository.scope.launch {
                repo.update { PhoneState(listenerEnabled = it.listenerEnabled, duetPackageSet = pkgSet) }
                instance?.catchUp()
            }
            try {
                requestRebind(ComponentName(context, DuetNotificationListener::class.java))
            } catch (e: RuntimeException) {
                Log.w(TAG, "rebind request failed: ${e.javaClass.simpleName}")
            }
        }
    }
}
