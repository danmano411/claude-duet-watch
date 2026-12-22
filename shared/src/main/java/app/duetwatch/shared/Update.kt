package app.duetwatch.shared

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import java.io.InputStream

private const val TAG = "DuetUpdate"

/** Installing a newer build of this app over itself. Used by the phone and the watch. */
object Update {
    /** Told why an install did not go through, for a screen to show. */
    @Volatile var onProblem: (String) -> Unit = {}

    /** True when [offered] ("0.2.1", a leading "v" allowed) is later than [installed]. Unreadable versions are never newer. */
    fun newer(offered: String, installed: String): Boolean {
        val a = parts(offered) ?: return false
        val b = parts(installed) ?: return false
        for (i in 0 until maxOf(a.size, b.size)) {
            val d = a.getOrElse(i) { 0 }.compareTo(b.getOrElse(i) { 0 })
            if (d != 0) return d > 0
        }
        return false
    }

    private fun parts(version: String): List<Int>? =
        version.trim().removePrefix("v").split(".").map { it.toIntOrNull()?.takeIf { n -> n >= 0 } ?: return null }

    fun installed(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** False until the user (or adb) has allowed this app to install apps. */
    fun allowed(context: Context) = context.packageManager.canRequestPackageInstalls()

    /**
     * Hands [apk] to Android as an update of this app and returns. Android checks that it is signed
     * with the same key as the installed app. A successful install ends this process, so nothing
     * after it can be relied on; a failure arrives in [InstallResultReceiver].
     */
    fun install(context: Context, apk: InputStream) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            // An app updating itself needs no confirmation once it is allowed to install.
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("apk", 0, -1).use { out ->
                    val bytes = apk.copyTo(out)
                    session.fsync(out)
                    Log.i(TAG, "install: $bytes bytes handed to Android")
                }
                val result = Intent(context, InstallResultReceiver::class.java)
                session.commit(
                    PendingIntent.getBroadcast(context, id, result, PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender
                )
            }
        } catch (e: Exception) {
            installer.abandonSession(id)
            throw e
        }
    }
}

class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_SUCCESS) return
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            // Android wants a tap after all. Its screen opens only while this app is in front.
            Update.onProblem("Android asks you to confirm the update. Open this app and check again.")
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            try {
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: RuntimeException) {
                Log.w(TAG, "install: could not ask for confirmation: ${e.javaClass.simpleName}")
            }
            return
        }
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        Log.w(TAG, "install: failed, status $status, $message")
        Update.onProblem("The update did not install: ${message ?: "status $status"}")
    }
}
