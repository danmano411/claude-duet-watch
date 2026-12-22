package app.duetwatch.wear

import android.net.Uri
import android.util.Log
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Update
import com.google.android.gms.wearable.ChannelClient
import com.google.android.gms.wearable.MessageEvent
import com.google.android.gms.wearable.Wearable
import com.google.android.gms.wearable.WearableListenerService
import java.io.File

/** The phone asks which version runs here and, if a newer one is out, sends it over a channel. */
class UpdateService : WearableListenerService() {

    private val apk get() = File(cacheDir, "update.apk")

    override fun onMessageReceived(event: MessageEvent) {
        if (event.path != Protocol.PATH_VERSION) return
        val answer = Update.installed(this) + if (Update.allowed(this)) "" else " blocked"
        Wearable.getMessageClient(this).sendMessage(event.sourceNodeId, Protocol.PATH_VERSION, answer.toByteArray())
    }

    // Play services writes the file by itself and reports the end in onInputClosed.
    override fun onChannelOpened(channel: ChannelClient.Channel) {
        if (channel.path != Protocol.PATH_APK) return
        Wearable.getChannelClient(this).receiveFile(channel, Uri.fromFile(apk), false)
            .addOnFailureListener { Log.w(TAG, "could not take the update from the phone: ${it.message}") }
    }

    override fun onInputClosed(channel: ChannelClient.Channel, closeReason: Int, appSpecificErrorCode: Int) {
        if (channel.path != Protocol.PATH_APK) return
        val file = apk
        try {
            // Anything but a normal end is a transfer cut short; the phone sends it again at its next check.
            if (closeReason != ChannelClient.ChannelCallback.CLOSE_REASON_NORMAL) {
                Log.w(TAG, "update from the phone ended early, reason $closeReason")
                return
            }
            file.inputStream().use { Update.install(this, it) }
        } catch (e: Exception) {
            Log.w(TAG, "update from the phone failed: ${e.javaClass.simpleName}: ${e.message}")
        } finally {
            file.delete()
            Wearable.getChannelClient(this).close(channel)
        }
    }

    private companion object {
        const val TAG = "DuetUpdate"
    }
}
