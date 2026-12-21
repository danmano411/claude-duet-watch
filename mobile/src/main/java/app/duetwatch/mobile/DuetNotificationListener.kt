package app.duetwatch.mobile

import android.content.ComponentName
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import app.duetwatch.shared.PhoneState
import kotlinx.coroutines.launch

class DuetNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Log.i(TAG, "listener connected")
        instance = this
        catchUp()
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "listener disconnected")
        instance = null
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
