package app.duetwatch.mobile

import android.app.Application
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
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val TAG = "DuetApp"

class DuetApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Whatever started this process (boot, an update, a watch message, the user), make sure the
        // notification listener is back: without it nothing is read and nothing can be sent.
        StateRepository.scope.launch { ListenerRepair.run(this@DuetApp) }
        Watchdog.schedule(this)
    }
}

/**
 * Runs every 15 minutes and after a reboot. Its only job is to start this process if it has died
 * (some phones do not restart a killed listener) and to repair a listener that is not bound.
 */
class Watchdog : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        Log.i(TAG, "watchdog ran")
        StateRepository.scope.launch { ListenerRepair.run(applicationContext) }
        return false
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
    private const val GRACE_MILLIS = 2000L
    private val lock = Mutex()

    fun accessGranted(context: Context) =
        context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

    suspend fun run(context: Context) = lock.withLock {
        if (!accessGranted(context) || DuetNotificationListener.connected.value) return@withLock
        val listener = ComponentName(context, DuetNotificationListener::class.java)
        try {
            NotificationListenerService.requestRebind(listener)
        } catch (e: RuntimeException) {
            Log.w(TAG, "rebind request failed: ${e.javaClass.simpleName}")
        }
        delay(GRACE_MILLIS)
        if (DuetNotificationListener.connected.value) return@withLock
        // The system only binds a listener when something about it changes; switching the
        // component off and on is that change.
        Log.w(TAG, "listener not bound, switching the component off and on")
        val pm = context.packageManager
        pm.setComponentEnabledSetting(listener, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
        pm.setComponentEnabledSetting(listener, PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP)
        delay(GRACE_MILLIS)
        Log.i(TAG, "after repair: connected=${DuetNotificationListener.connected.value}, access=${accessGranted(context)}")
    }
}

/** Empty on purpose: receiving the broadcast starts the process, and [DuetApp] does the rest. */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "started by ${intent.action?.substringAfterLast('.')}")
    }
}
