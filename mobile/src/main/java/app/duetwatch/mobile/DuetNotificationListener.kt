package app.duetwatch.mobile

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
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

    override fun onListenerConnected() {
        Log.i(TAG, "listener connected")
        instance = this
        Wearable.getMessageClient(this).addListener(onWatchMessage)
            .addOnFailureListener { Log.w(TAG, "watch message listener not added: ${it.javaClass.simpleName}") }
        catchUp()
        connected.value = true
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "listener disconnected")
        instance = null
        connected.value = false
        Wearable.getMessageClient(this).removeListener(onWatchMessage)
        ReplyCache.clear()
        launchUpdate { it.copy(listenerEnabled = false, canReply = false) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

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
        val parsed = NotificationParser.parse(sbn)
        parsed.replyAction?.let { ReplyCache.set(pkg, it) }
        Log.i(TAG, "duet notification: ${parsed.messages.size} messages, reply=${ReplyCache.has(pkg)}")
        launchUpdate { it.withIncoming(parsed.messages).copy(canReply = ReplyCache.has(pkg)) }
    }

    private fun launchUpdate(transform: (PhoneState) -> PhoneState) {
        val repo = StateRepository.get(this)
        StateRepository.scope.launch { repo.update(transform) }
    }

    companion object {
        private const val TAG = "DuetListener"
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
