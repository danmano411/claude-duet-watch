package app.duetwatch.mobile

import android.app.Application
import android.app.NotificationManager
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.service.notification.NotificationListenerService
import android.util.Log
import app.duetwatch.shared.Update
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

private const val TAG = "DuetApp"

class DuetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Whatever started this process (boot, an update, a watch message, the user), make sure the
        // notification listener is back: without it nothing is read and nothing can be sent.
        StateRepository.scope.launch { ListenerRepair.run(this@DuetApp) }
        Update.onProblem = { Updater.status.value = it }
        Watchdog.schedule(this)
    }
}

/**
 * Runs every 15 minutes and after a reboot. It starts this process if it has died (some phones do
 * not restart a killed listener), repairs a listener that is not bound, passes on new health
 * scores, and a few times a day looks for a newer release.
 */
class Watchdog : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Log.i(TAG, "watchdog ran")
        // Stays a running job until the repair is done, so the process is not frozen halfway.
        StateRepository.scope.launch {
            try {
                ListenerRepair.run(applicationContext)
                PhoneMessageService.flushHeld(applicationContext) // in case the unlock was missed
                ScoresLink.pass(applicationContext)
                Updater.checkIfDue(applicationContext)
            } finally {
                jobFinished(params, false)
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = false

    companion object {
        private const val JOB_ID = 1
        private const val PERIOD_MILLIS = 15 * 60 * 1000L // the shortest period Android allows

        fun schedule(context: Context) {
            val jobs = context.getSystemService(JobScheduler::class.java)
            if (jobs.getPendingJob(JOB_ID) != null) return
            jobs.schedule(
                JobInfo.Builder(JOB_ID, ComponentName(context, Watchdog::class.java))
                    .setPeriodic(PERIOD_MILLIS).setPersisted(true).build()
            )
        }
    }
}

/**
 * Notification access can be granted while the system has stopped binding the listener: seen on a
 * Redmagic 10 Pro after the process died, where even opening the app did not bring it back.
 */
object ListenerRepair {
    private const val BIND_WAIT_MILLIS = 3000L // a cold start binds the listener by itself within this
    private const val REPAIR_WAIT_MILLIS = 1500L
    private val lock = Mutex()

    private fun component(context: Context) = ComponentName(context, DuetNotificationListener::class.java)

    /** Asks the notification service itself: the secure setting can still list a listener it has dropped. */
    fun accessGranted(context: Context) =
        context.getSystemService(NotificationManager::class.java).isNotificationListenerAccessGranted(component(context))

    private suspend fun connectedWithin(millis: Long) =
        withTimeoutOrNull(millis) { DuetNotificationListener.connected.first { it } } != null

    suspend fun run(context: Context) = lock.withLock {
        val listener = component(context)
        val pm = context.packageManager
        // A disabled listener loses its access and cannot be granted it again, so never leave it so.
        if (pm.getComponentEnabledSetting(listener) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) {
            Log.w(TAG, "listener component was disabled, enabling it")
            pm.setComponentEnabledSetting(listener, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP)
        }
        if (!accessGranted(context) || connectedWithin(BIND_WAIT_MILLIS)) return@withLock
        try {
            NotificationListenerService.requestRebind(listener)
        } catch (e: RuntimeException) {
            Log.w(TAG, "rebind request failed: ${e.javaClass.simpleName}")
        }
        if (connectedWithin(REPAIR_WAIT_MILLIS)) return@withLock
        // The system only binds a listener when something about it changes. Switching between
        // "enabled" and "default" (which is enabled too) is that change, and at no point is the
        // component disabled, which would cost the access.
        val next = if (pm.getComponentEnabledSetting(listener) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
        } else {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        Log.w(TAG, "listener not bound, changing the component setting to make the system bind it")
        pm.setComponentEnabledSetting(listener, next, PackageManager.DONT_KILL_APP)
        Log.i(TAG, "after repair: connected=${connectedWithin(REPAIR_WAIT_MILLIS)}, access=${accessGranted(context)}")
    }
}

/** Receiving the broadcast starts the process; it is held until the listener has been checked. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "started by ${intent.action?.substringAfterLast('.')}")
        val pending = goAsync()
        StateRepository.scope.launch {
            try { ListenerRepair.run(context.applicationContext) } finally { pending.finish() }
        }
    }
}
