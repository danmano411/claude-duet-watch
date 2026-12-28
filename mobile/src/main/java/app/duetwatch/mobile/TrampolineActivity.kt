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
            is Route.Share -> shareToDuet(pkg, WatchInstructions.forDuet(this, r.text))
            Route.Ignore, Route.Missing -> Unit
        }
    }
}

/**
 * Opens Duet's share screen with [text], for the user to send there. An app that takes no shares is
 * opened with the text on the clipboard. False when the text got to neither. Call from an activity.
 */
fun Context.shareToDuet(pkg: String, text: String): Boolean {
    // Duet puts a share in whichever channel was open last, so the right one is opened first.
    // Named, because the message may have been spoken before another channel was chosen.
    toast(if (openChannel(pkg)) "Channel: ${Settings(this).channel.title}" else "Check the channel in Duet before you send.")
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    return try {
        startActivity(send)
        true
    } catch (e: ActivityNotFoundException) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Duet message", text))
        launchDuet(pkg).also { toast(if (it) "Copied. Paste it in Duet." else "Could not open the Duet app.") }
    }
}

/** Opens the watch's channel in Duet by Duet's own link. Without an id the link is to the main channel. */
private fun Context.openChannel(pkg: String): Boolean {
    val link = Uri.parse("https://claude.ai/messages").buildUpon()
    Settings(this).channel.id.takeIf { it.isNotEmpty() }?.let(link::appendPath)
    return try {
        startActivity(Intent(Intent.ACTION_VIEW, link.build()).setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private fun Context.launchDuet(pkg: String): Boolean {
    if (openChannel(pkg)) return true
    val launch = packageManager.getLaunchIntentForPackage(pkg) ?: return false
    return try {
        startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    } catch (e: ActivityNotFoundException) {
        false
    }
}

private fun Context.toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_LONG).show()
