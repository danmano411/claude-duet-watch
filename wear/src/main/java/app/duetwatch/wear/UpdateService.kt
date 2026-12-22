package app.duetwatch.wear

import android.util.Log
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Update
import com.google.android.gms.tasks.Tasks
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService

/** The phone asks which version runs here and, if a newer one is out, sends it over a channel. */
class UpdateService : WearableListenerService() {

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != Protocol.PATH_VERSION) return
        val answer = Update.installed(this) + if (Update.allowed(this)) "" else " blocked"
        Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, Protocol.PATH_VERSION, answer.toByteArray())
    }

    // Called on a background thread, so reading the whole APK here is fine.
    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != Protocol.PATH_APK) return
        val channels = Wearable.getChannelClient(this)
        try {
            Tasks.await(channels.getInputStream(channel)).use { Update.install(this, it) }
        } catch (e: Exception) {
            Log.w("DuetUpdate", "update from the phone failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            channels.close(channel)
        }
    }
}
