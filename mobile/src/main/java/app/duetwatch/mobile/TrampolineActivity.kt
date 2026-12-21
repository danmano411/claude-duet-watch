package app.duetwatch.mobile

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Status
import kotlinx.coroutines.launch

/** What a duetwatch:// URI asks for. [Share] carries text read from our own stored state, never from the URI. */
sealed interface Route {
    data object Open : Route
    data class Share(val text: String) : Route
    /** A well-formed share URI that matches no unsent message (for example after the Duet app was changed). */
    data object Missing : Route
    data object Ignore : Route
}

/** Any app or web page can fire these URIs: only act on a stored, unsent message of the user's. */
fun route(uri: Uri?, messages: List<ChatMessage>): Route {
    if (uri == null || uri.scheme != "duetwatch") return Route.Ignore
    return when (uri.host) {
        "open" -> Route.Open
        "share" -> {
            val id = uri.getQueryParameter("id") ?: return Route.Ignore
            val m = messages.firstOrNull { it.id == id && it.fromUser && it.status == Status.NEEDS_PHONE }
            if (m == null) Route.Missing else Route.Share(m.text)
        }
        else -> Route.Ignore
    }
}

/**
 * Started on the phone by the watch (RemoteActivityHelper). It is a visible activity, so it may start Duet,
 * which a background service may not. Translucent, and always finishes.
 */
class TrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        StateRepository.scope.launch {
            val r = route(uri, StateRepository.get(this@TrampolineActivity).current().messages)
            runOnUiThread {
                try {
                    act(r)
                } finally {
                    finish()
                }
            }
        }
    }

    private fun act(r: Route) {
        val pkg = Settings(this).duetPackage
        if (r == Route.Ignore) return
        if (r == Route.Missing) {
            toast("Nothing to send. Try again from the watch.")
            return
        }
        if (pkg == null) {
            toast("Choose the Duet app in Duet Watch first.")
            return
        }
        when (r) {
            Route.Open -> if (!launchDuet(pkg)) toast("Could not open the Duet app.")
            is Route.Share -> {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, r.text).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    startActivity(send)
                } catch (e: ActivityNotFoundException) {
                    getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Duet message", r.text))
                    if (launchDuet(pkg)) toast("Copied. Paste it in Duet.") else toast("Could not open the Duet app.")
                }
            }
            Route.Ignore, Route.Missing -> Unit
        }
    }

    private fun launchDuet(pkg: String): Boolean {
        val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        return try {
            startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (e: ActivityNotFoundException) {
            false
        }
    }

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
}
