package app.duetwatch.mobile

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.util.Log
import app.duetwatch.shared.Protocol
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.launch

/** Device admin with the lock right only (res/xml/lock_admin.xml). It exists so the watch can lock the phone. */
class LockAdmin : DeviceAdminReceiver() {
    override fun onEnabled(context: Context, intent: Intent) = PhoneLock.publish(context)
    // Android still counts the admin as active until this call returns, so do not ask it.
    override fun onDisabled(context: Context, intent: Intent) = PhoneLock.publish(context, canLock = false)
}

/**
 * The watch's "Lock phone": a device admin lock, after which Android wants the PIN. Fingerprint
 * and Extend Unlock stay off until it is entered, so a phone that is only open because the
 * watch is near can be shut from the wrist.
 */
object PhoneLock {
    private const val TAG = "DuetLock"

    fun admin(context: Context) = ComponentName(context, LockAdmin::class.java)

    fun ready(context: Context) = context.getSystemService(DevicePolicyManager::class.java).isAdminActive(admin(context))

    /** Tells the watch whether the lock button can work. */
    fun publish(context: Context, canLock: Boolean = ready(context)) {
        val app = context.applicationContext
        StateRepository.scope.launch { StateRepository.get(app).update { it.copy(canLock = canLock) } }
    }

    /** Locks if this app is allowed to, and answers the watch [nodeId] either way. */
    fun onWatchAsked(context: Context, nodeId: String) {
        val locked = ready(context) && try {
            context.getSystemService(DevicePolicyManager::class.java).lockNow()
            true
        } catch (e: SecurityException) {
            false // the admin was turned off in this very moment
        }
        Log.i(TAG, "lock asked by the watch: locked=$locked")
        Wearable.getMessageClient(context).sendMessage(nodeId, Protocol.PATH_LOCKED, byteArrayOf(if (locked) 1 else 0))
            .addOnFailureListener { Log.w(TAG, "lock answer not sent: ${it.javaClass.simpleName}") }
        if (!locked) publish(context) // the watch showed the button on old information
    }
}
