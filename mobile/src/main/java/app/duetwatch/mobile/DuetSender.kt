package app.duetwatch.mobile

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import app.duetwatch.mobile.NotificationParser.freeFormInput
import app.duetwatch.shared.Status

/** The reply action of the latest Duet notification, kept for the life of the process. */
object ReplyCache {
    @Volatile var action: Notification.Action? = null
}

class DuetSender(private val context: Context) {

    suspend fun send(text: String): Status {
        ReplyCache.action?.let { action ->
            try {
                reply(action, text)
                return Status.SENT
            } catch (e: PendingIntent.CanceledException) {
                Log.w(TAG, "cached reply action was cancelled; falling back to share")
                ReplyCache.action = null
            }
        }
        return share(text)
    }

    private fun reply(action: Notification.Action, text: String) {
        val input = action.freeFormInput() ?: throw PendingIntent.CanceledException()
        val intent = Intent()
        RemoteInput.addResultsToIntent(arrayOf(input), intent, Bundle().apply { putCharSequence(input.resultKey, text) })
        RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        // Opt in as the sender (API 34+) in case the target is an activity.
        val options = if (Build.VERSION.SDK_INT >= 34) {
            ActivityOptions.makeBasic()
                .setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                .toBundle()
        } else null
        action.actionIntent.send(context, 0, intent, null, null, null, options)
    }

    private fun share(text: String): Status {
        val pkg = Settings(context).duetPackage ?: return Status.FAILED
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
            .setPackage(pkg)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) return Status.FAILED
        return try {
            context.startActivity(intent)
            Status.NEEDS_PHONE
        } catch (e: ActivityNotFoundException) {
            Status.FAILED
        } catch (e: SecurityException) {
            Status.FAILED
        }
    }

    private companion object {
        const val TAG = "DuetSender"
    }
}
