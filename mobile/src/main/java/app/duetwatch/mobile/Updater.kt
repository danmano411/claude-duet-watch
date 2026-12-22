package app.duetwatch.mobile

import android.content.Context
import android.net.Uri
import android.util.Log
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Update
import com.google.android.gms.wearable.Wearable
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/**
 * Keeps this app and the watch app at the newest published release of the project on GitHub.
 * This is the only thing the app uses the network for. The watch has no network access: its
 * update is passed to it over the Data Layer.
 */
object Updater {
    private const val TAG = "DuetUpdater"
    private const val REPO = "danmano411/claude-duet-watch"
    private const val LATEST = "https://api.github.com/repos/$REPO/releases/latest" // published releases only, no drafts
    private const val DOWNLOADS = "https://github.com/$REPO/releases/download/"
    private const val EVERY_MILLIS = 6 * 60 * 60 * 1000L
    private const val RETRY_MILLIS = 60 * 60 * 1000L // after a check that failed
    private const val WATCH_ANSWER_MILLIS = 5000L
    private const val WATCH_INSTALL_MILLIS = 3 * 60 * 1000L // transfer over Bluetooth plus the install
    private const val WATCH_ASK_AGAIN_MILLIS = 15_000L
    private const val WATCH_STEP_MILLIS = 5 * 60 * 1000L // nothing about the watch may hold up the phone's own update for longer

    /** What the last check found, for the companion's screen. */
    val status = MutableStateFlow("")

    private val watchAnswers = Channel<Pair<String, String>>(Channel.CONFLATED) // node id, its answer
    private val lock = Mutex()

    internal class Release(val version: String, val phoneUrl: String?, val watchUrl: String?)

    /** Reads GitHub's "latest release" answer. Throws on anything that is not one. */
    internal fun parse(json: String): Release {
        val release = JSONObject(json)
        val assets = release.getJSONArray("assets")
        fun url(prefix: String): String? = (0 until assets.length()).map(assets::getJSONObject)
            .firstOrNull { it.getString("name").startsWith(prefix) }
            ?.getString("browser_download_url")
            ?.also { require(it.startsWith(DOWNLOADS)) { "unexpected download address" } }
        return Release(release.getString("tag_name").removePrefix("v"), url("duet-watch-phone-"), url("duet-watch-watch-"))
    }

    /** The watch's answer to PATH_VERSION. */
    fun onWatchAnswer(node: String, data: ByteArray) {
        watchAnswers.trySend(node to String(data))
    }

    suspend fun checkIfDue(context: Context) {
        if (System.currentTimeMillis() - Settings(context).lastUpdateCheck >= EVERY_MILLIS) check(context)
    }

    suspend fun check(context: Context): Unit = lock.withLock {
        withContext(Dispatchers.IO) {
            try {
                status.value = "Checking"
                // A failed check is tried again in an hour, not at every watchdog run.
                Settings(context).lastUpdateCheck = System.currentTimeMillis() - EVERY_MILLIS + RETRY_MILLIS
                val release = parse(open(LATEST).use { it.reader().readText() })
                Settings(context).lastUpdateCheck = System.currentTimeMillis()
                // The watch first: installing this app's own update ends the process.
                val watch = try {
                    withTimeoutOrNull(WATCH_STEP_MILLIS) { updateWatch(context, release) } ?: "Watch update timed out."
                } catch (e: Exception) {
                    Log.w(TAG, "watch update failed: ${e.javaClass.simpleName}: ${e.message}")
                    "Watch update failed: ${e.message ?: e.javaClass.simpleName}."
                }
                val mine = Update.installed(context)
                status.value = when {
                    !Update.newer(release.version, mine) -> "Up to date. $watch"
                    release.phoneUrl == null -> "Release ${release.version} has no phone app. $watch"
                    !Update.allowed(context) -> "${release.version} is out. Allow installs to get it. $watch"
                    else -> {
                        Log.i(TAG, "installing ${release.version} over $mine")
                        // ponytail: installs at once, even mid-send. Wait for an idle moment if that ever bites.
                        open(release.phoneUrl).use { Update.install(context, it) }
                        "Installing ${release.version}. $watch"
                    }
                }
                Log.i(TAG, "check: latest ${release.version}, phone $mine")
            } catch (e: Exception) {
                Log.w(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
                status.value = "Could not check for updates: ${e.message ?: e.javaClass.simpleName}"
            }
        }
    }

    /** Asks the connected watch which version it runs. Null when none answers in time. */
    private suspend fun askWatch(context: Context): Pair<String, String>? {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        while (watchAnswers.tryReceive().isSuccess) Unit // an answer left over from an earlier question
        nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, Protocol.PATH_VERSION, ByteArray(0)).await() }
        // ponytail: one watch. With two, only the first to answer is looked at in each check.
        return if (nodes.isEmpty()) null else withTimeoutOrNull(WATCH_ANSWER_MILLIS) { watchAnswers.receive() }
    }

    /** For asking again and again: a question that fails (the watch is busy installing) is just no answer yet. */
    private suspend fun watchVersionOrNull(context: Context): String? = try {
        askWatch(context)?.second?.substringBefore(' ')
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    /** Sends the watch the release if it runs an older one, and waits for it to install. Returns a line for the status. */
    private suspend fun updateWatch(context: Context, release: Release): String {
        if (Wearable.getNodeClient(context).connectedNodes.await().isEmpty()) return "Watch not connected."
        val (node, answer) = askWatch(context)
            ?: return "No answer from a watch (a watch app older than 0.2.0 needs one install by hand)."
        val version = answer.substringBefore(' ')
        return when {
            !Update.newer(release.version, version) -> "Watch has $version."
            answer.endsWith(" blocked") -> "Watch has $version and is not allowed to install updates yet."
            release.watchUrl == null -> "Watch has $version; release ${release.version} has no watch app."
            else -> {
                Log.i(TAG, "sending the watch ${release.version} over $version")
                val file = File(context.cacheDir, "watch.apk")
                try {
                    open(release.watchUrl).use { input -> file.outputStream().use { input.copyTo(it) } }
                    val channels = Wearable.getChannelClient(context)
                    val channel = channels.openChannel(node, Protocol.PATH_APK).await()
                    // Play services moves the file by itself; the watch closes the channel when it has it.
                    channels.sendFile(channel, Uri.fromFile(file)).await()
                    // Done when the watch answers with the new version. This app's own update waits
                    // for that, because it ends the process that opened the channel.
                    val installed = withTimeoutOrNull(WATCH_INSTALL_MILLIS) {
                        do delay(WATCH_ASK_AGAIN_MILLIS) while (watchVersionOrNull(context) != release.version)
                    } != null
                    if (installed) "Watch updated to ${release.version}."
                    else "Watch has $version and was sent ${release.version}, but has not installed it."
                } finally {
                    file.delete()
                }
            }
        }
    }

    private fun open(url: String): InputStream {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
        // 404 is also what GitHub says while no release has been published.
        val code = connection.responseCode
        if (code != 200) {
            connection.disconnect()
            throw IOException("GitHub answered $code")
        }
        return connection.inputStream
    }
}
