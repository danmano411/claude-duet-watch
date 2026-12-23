package app.duetwatch.wear

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.concurrent.futures.await
import androidx.wear.remote.interactions.RemoteActivityHelper
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.toBytes
import app.duetwatch.shared.toPhoneState
import com.google.android.gms.wearable.CapabilityClient
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataEvent
import com.google.android.gms.wearable.DataItem
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.MessageClient
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "DuetLink"
private const val LOCK_ANSWER_TIMEOUT_MS = 5000L

/** The watch side of the Data Layer: find the phone, message it, open things on it, read its state DataItem. */
class PhoneLink(context: Context) {
    private val remote = RemoteActivityHelper(context)
    private val capabilities = Wearable.getCapabilityClient(context)
    private val messages = Wearable.getMessageClient(context)
    private val data = Wearable.getDataClient(context)
    private val stateUri = Uri.parse("wear://*${Protocol.PATH_STATE}")

    /** A reachable node running the companion, nearby (Bluetooth) preferred. Null when there is none. */
    suspend fun phoneNodeId(): String? = try {
        val nodes = capabilities.getCapability(Protocol.CAPABILITY_PHONE, CapabilityClient.FILTER_REACHABLE).await().nodes
        (nodes.firstOrNull { it.isNearby } ?: nodes.firstOrNull())?.id
    } catch (e: Exception) {
        Log.w(TAG, "capability lookup failed: ${e.javaClass.simpleName}")
        null
    }

    suspend fun send(req: SendRequest): Boolean {
        val node = phoneNodeId() ?: return false.also { Log.i(TAG, "no phone for send") }
        return try {
            messages.sendMessage(node, Protocol.PATH_SEND, req.toBytes()).await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "send failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /** Asks the phone to lock itself. True only when the phone answered that it did. */
    suspend fun lock(): Boolean {
        val node = phoneNodeId() ?: return false.also { Log.i(TAG, "no phone to lock") }
        val answer = CompletableDeferred<Boolean>()
        val listener = MessageClient.OnMessageReceivedListener {
            if (it.path == Protocol.PATH_LOCKED) answer.complete(it.data.firstOrNull() == 1.toByte())
        }
        return try {
            messages.addListener(listener).await()
            messages.sendMessage(node, Protocol.PATH_LOCK, null).await()
            withTimeoutOrNull(LOCK_ANSWER_TIMEOUT_MS) { answer.await() } ?: false
        } catch (e: Exception) {
            Log.w(TAG, "lock failed: ${e.javaClass.simpleName}")
            false
        } finally {
            messages.removeListener(listener)
        }
    }

    /** Opens Duet on the phone. */
    suspend fun open(): Boolean = openOnPhone(Protocol.URI_OPEN)

    /** Has the phone hand a NEEDS_PHONE message to Duet. Only the id travels, never the text. */
    suspend fun finishOnPhone(messageId: String): Boolean = openOnPhone("${Protocol.URI_SHARE}?id=${Uri.encode(messageId)}")

    /** Opens a link from a message in the phone's browser. Nothing but https leaves the watch. */
    suspend fun openLink(url: String): Boolean = url.startsWith("https://") && openOnPhone(url)

    // Phone activities are started from here, never from the phone's background service.
    private suspend fun openOnPhone(uri: String): Boolean {
        val node = phoneNodeId() ?: return false.also { Log.i(TAG, "no phone to open on") }
        val intent = Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_BROWSABLE).setData(Uri.parse(uri))
        return try {
            remote.startRemoteActivity(intent, node).await()
            true
        } catch (e: Exception) {
            Log.w(TAG, "remote start failed: ${e.javaClass.simpleName}")
            false
        }
    }

    /** The current [PhoneState] (empty if the phone never wrote one), then every change. */
    val state: Flow<PhoneState> = callbackFlow {
        val listener = DataClient.OnDataChangedListener { events ->
            events.lastOrNull { it.type == DataEvent.TYPE_CHANGED }?.let { trySend(it.dataItem.toPhoneState()) }
        }
        try {
            data.addListener(listener, stateUri, DataClient.FILTER_LITERAL).await()
            val items = data.getDataItems(stateUri).await()
            val current = items.firstOrNull()?.toPhoneState()
            items.release()
            trySend(current ?: PhoneState())
        } catch (e: Exception) {
            // No Wearable API: behave like a phone that never wrote state; sends will say "Phone not connected".
            Log.w(TAG, "state read failed: ${e.javaClass.simpleName}")
            trySend(PhoneState())
        }
        awaitClose { data.removeListener(listener) }
    }

    private fun DataItem.toPhoneState() = DataMapItem.fromDataItem(this).dataMap.toPhoneState()
}
