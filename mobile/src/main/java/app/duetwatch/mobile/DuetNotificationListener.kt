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
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Status
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class DuetNotificationListener : NotificationListenerService() {

    // Watch messages are also taken here, in the process the system keeps alive for this listener.
    // PhoneMessageService alone is not enough: on a locked Redmagic the system received the
    // message but never started that service, and the message was lost.
    private val onWatchMessage = MessageClient.OnMessageReceivedListener { event ->
        val context = applicationContext
        when (event.path) {
            Protocol.PATH_SEND -> StateRepository.scope.launch { PhoneMessageService.handleSend(context, event.data) }
            Protocol.PATH_LOCK -> PhoneLock.onWatchAsked(context, event.sourceNodeId) // twice is harmless
            Protocol.PATH_VERSION -> Updater.onWatchAnswer(event.sourceNodeId, event.data) // twice is harmless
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
        // Exported on purpose: the unlock broadcast comes from the system UI's own uid, which a
        // non-exported receiver never hears (seen on a Redmagic). Only the system may send this action.
        ContextCompat.registerReceiver(this, onUnlock, IntentFilter(Intent.ACTION_USER_PRESENT), ContextCompat.RECEIVER_EXPORTED)
        catchUp()
        connected.value = true
        sendHeld() // this process may have started after the unlock
    }

    // Also called by the framework when the service is destroyed, so it can run twice.
    override fun onListenerDisconnected() {
        if (instance !== this) return
        Log.i(TAG, "listener disconnected")
        instance = null
        connected.value = false
        Wearable.getMessageClient(this).removeListener(onWatchMessage)
        unregisterReceiver(onUnlock)
        ReplyCache.clear()
        launchUpdate { it.copy(listenerEnabled = false, canReply = false) }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn, fresh = true)

    override fun onNotificationRemoved(sbn: StatusBarNotification, rankingMap: RankingMap, reason: Int) {
        if (sbn.packageName == Settings(this).duetPackage) Log.i(TAG, "duet notification removed, reason=$reason")
    }

    /** Rebuilds the reply cache and messages from what is in the shade for the chosen package. */
    private fun catchUp() {
        val pkg = Settings(this).duetPackage
        ReplyCache.clear()
        val active = if (pkg == null) emptyList() else activeNotifications.filter { it.packageName == pkg }
        active.forEach { handle(it, fresh = false) }
        launchUpdate { it.copy(listenerEnabled = true, duetPackageSet = pkg != null, canReply = ReplyCache.has(pkg)) }
    }

    /** [fresh]: posted just now, as opposed to found in the shade when the listener connected. */
    private fun handle(sbn: StatusBarNotification, fresh: Boolean) {
        val pkg = Settings(this).duetPackage
        // Package check first: nothing else about the notification is read before it passes.
        if (pkg == null || sbn.packageName != pkg) {
            Log.d(TAG, "ignored a notification from another package")
            return
        }
        // Duet's own notice that it could not send a reply we passed to it. Not a message from Claude.
        if (sbn.tag?.startsWith(SEND_FAILED_TAG) == true) {
            // An old notice left in the shade says nothing about a later send, so only a fresh one counts.
            if (fresh) {
                Log.w(TAG, "duet reported a reply as not sent")
                launchUpdate { it.withSendFailed(noticeTime = sbn.postTime) }
            }
            return
        }
        val settings = Settings(this)
        val channel = NotificationParser.channel(sbn.notification)
        if (channel != null) settings.remember(channel)
        val parsed = NotificationParser.parse(sbn)
        if (channel != null) unnamed.value = false
        else if (parsed.replyAction != null && !sbn.notification.extras.containsKey(NotificationParser.EXTRA_CHANNEL)) unnamed.value = true
        // Neither its messages nor its reply action: a watch message answered through it would land in that channel.
        if (!settings.isWatched(channel)) {
            Log.i(TAG, "ignored a notification from another Duet channel, named=${channel != null}")
            return
        }
        parsed.replyAction?.let { ReplyCache.set(pkg, it) }
        // Duet writes its refusal of a locked reply into the thread as if the user had said it.
        val (refusals, messages) = parsed.messages.partition { it.fromUser && LOCKED_NOTICE in it.text }
        Log.i(TAG, "duet notification: ${messages.size} messages, reply=${ReplyCache.has(pkg)}")
        launchUpdate { state ->
            // The lock is checked before sending, so a fresh refusal means Duet judged it differently:
            // say so on the watch instead of leaving the message looking sent.
            val marked = if (fresh) refusals.fold(state) { s, r -> s.withSendFailed(noticeTime = r.timeMillis) } else state
            marked.withIncoming(messages).copy(canReply = ReplyCache.has(pkg))
        }
        // A message can be waiting only for a reply action, which this notification may have brought.
        if (fresh && parsed.replyAction != null) sendHeld()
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

        /** Duet's newest message did not say which channel it is from, as before Duet had channels. */
        val unnamed = MutableStateFlow(false)

        /** The chosen Duet app changed: forget the old app's channels, reply action and messages, then re-read the shade. */
        fun packageChanged(context: Context) {
            Settings(context).forgetChannels()
            unnamed.value = false
            sourceChanged(context) { emptyList() }
        }

        /**
         * Another channel was chosen: its messages take the place of the old one's. What was not sent yet
         * was meant for the old one, so it never goes out by itself: the user can finish it, and is told which channel it goes to.
         */
        fun channelChanged(context: Context) = sourceChanged(context, ::unsent)

        internal fun unsent(old: List<ChatMessage>): List<ChatMessage> =
            old.filter { it.fromUser && (it.status == Status.HELD || it.status == Status.NEEDS_PHONE) }.map { it.copy(status = Status.NEEDS_PHONE) }

        /** The state after a change of channel or Duet app, with only [kept] of the [old] thread. What went out is put in [settings] first, so a retry finds it in one or the other. */
        internal fun cleared(old: PhoneState, settings: Settings, pkgSet: Boolean, kept: (List<ChatMessage>) -> List<ChatMessage>): PhoneState {
            settings.rememberSent(old.messages)
            return PhoneState(kept(old.messages), listenerEnabled = old.listenerEnabled, duetPackageSet = pkgSet, canLock = old.canLock, pauseEnds = old.pauseEnds)
        }

        private fun sourceChanged(context: Context, kept: (List<ChatMessage>) -> List<ChatMessage>) {
            DuetScreenReader.sourceChanged()
            ReplyCache.clear()
            val repo = StateRepository.get(context)
            val settings = Settings(context)
            val pkgSet = settings.duetPackage != null
            StateRepository.scope.launch {
                repo.update { cleared(it, settings, pkgSet, kept) }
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
