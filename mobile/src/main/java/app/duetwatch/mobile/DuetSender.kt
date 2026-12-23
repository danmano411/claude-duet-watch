package app.duetwatch.mobile

import android.app.ActivityOptions
import android.app.KeyguardManager
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import app.duetwatch.mobile.NotificationParser.freeFormInput
import app.duetwatch.shared.Status

/** The reply action of the latest Duet notification, with the package it came from. Lives as long as the process. */
object ReplyCache {
    private class Cached(val pkg: String, val action: Notification.Action)

    @Volatile private var cached: Cached? = null

    fun set(pkg: String, action: Notification.Action) { cached = Cached(pkg, action) }
    fun clear() { cached = null }
    /** The action, only if it belongs to [pkg]. */
    fun actionFor(pkg: String?): Notification.Action? = cached?.takeIf { it.pkg == pkg }?.action
    fun has(pkg: String?) = actionFor(pkg) != null
}

/** Never starts an activity: the watch finishes a NEEDS_PHONE send through TrampolineActivity. */
class DuetSender(private val context: Context) {

    suspend fun send(text: String): Status {
        val pkg = Settings(context).duetPackage ?: return Status.FAILED
        ReplyCache.actionFor(pkg)?.let { action ->
            // Claude Duet turns a reply down while the phone is locked ("Couldn't send while your
            // device was locked"), so it is not even tried: the caller keeps it until the unlock.
            if (context.getSystemService(KeyguardManager::class.java).isDeviceLocked) return Status.HELD
            try {
                reply(action, text)
                return Status.SENT
            } catch (e: PendingIntent.CanceledException) {
                Log.w(TAG, "cached reply action was cancelled")
                ReplyCache.clear()
            }
        }
        return Status.NEEDS_PHONE
    }

    private fun reply(action: Notification.Action, text: String) {
        val input = action.freeFormInput() ?: throw PendingIntent.CanceledException()
        val intent = Intent()
        RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(input.resultKey, WatchInstructions.forDuet(context, text)) })
        RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        // Opt in as the sender (API 34+) in case the target is an activity.
        val options = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        action.actionIntent.send(context, 0, intent, null, null, null, options)
    }

    private companion object {
        const val TAG = "DuetSender"
    }
}
