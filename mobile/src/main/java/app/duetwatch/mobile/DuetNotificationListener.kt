package app.duetwatch.mobile

import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.launch

class DuetNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        Log.i(TAG, "listener connected")
        val pkg = Settings(this).duetPackage
        // Catch up on what is already in the shade, then record that access works.
        val active = if (pkg == null) emptyList() else activeNotifications.filter { it.packageName == pkg }
        launchUpdate { state ->
            state.copy(listenerEnabled = true, duetPackageSet = pkg != null)
        }
        active.forEach(::handle)
    }

    override fun onListenerDisconnected() {
        Log.i(TAG, "listener disconnected")
        launchUpdate { it.copy(listenerEnabled = false) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) {
        // Package check first: nothing else about the notification is read before it passes.
        if (sbn.packageName != Settings(this).duetPackage) {
            Log.d(TAG, "ignored a notification from another package")
            return
        }
        val parsed = NotificationParser.parse(sbn)
        parsed.replyAction?.let { ReplyCache.action = it }
        Log.i(TAG, "duet notification: ${parsed.messages.size} messages, reply=${ReplyCache.action != null}")
        launchUpdate { it.withIncoming(parsed.messages).copy(canReply = ReplyCache.action != null) }
    }

    private fun launchUpdate(transform: (app.duetwatch.shared.PhoneState) -> app.duetwatch.shared.PhoneState) {
        val repo = StateRepository.get(this)
        StateRepository.scope.launch { repo.update(transform) }
    }

    private companion object {
        const val TAG = "DuetListener"
    }
}
