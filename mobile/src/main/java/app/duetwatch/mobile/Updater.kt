package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Update
import com.google.android.gms.wearable.Wearable
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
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
    private const val WATCH_ANSWER_MILLIS = 5000L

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
                val release = parse(open(LATEST).use { it.reader().readText() })
                Settings(context).lastUpdateCheck = System.currentTimeMillis()
                // The watch first: installing this app's own update ends the process.
                val watch = try {
                    updateWatch(context, release)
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

    /** Asks a connected watch what it runs and sends it the release if that is newer. Returns a line for the status. */
    private suspend fun updateWatch(context: Context, release: Release): String {
        val nodes = Wearable.getNodeClient(context).connectedNodes.await()
        if (nodes.isEmpty()) return "Watch not connected."
        while (watchAnswers.tryReceive().isSuccess) Unit // an answer left over from an earlier question
        nodes.forEach { Wearable.getMessageClient(context).sendMessage(it.id, Protocol.PATH_VERSION, ByteArray(0)).await() }
        // ponytail: one watch. With two, only the first to answer is looked at in each check.
        val (node, answer) = withTimeoutOrNull(WATCH_ANSWER_MILLIS) { watchAnswers.receive() } ?: return "Watch did not answer."
        val version = answer.substringBefore(' ')
        return when {
            !Update.newer(release.version, version) -> "Watch has $version."
            answer.endsWith(" blocked") -> "Watch has $version and is not allowed to install updates yet."
            release.watchUrl == null -> "Watch has $version; release ${release.version} has no watch app."
            else -> {
                Log.i(TAG, "sending the watch ${release.version} over $version")
                val channels = Wearable.getChannelClient(context)
                val channel = channels.openChannel(node, Protocol.PATH_APK).await()
                try {
                    // The watch closes the channel once it has read everything.
                    channels.getOutputStream(channel).await().use { out -> open(release.watchUrl).use { it.copyTo(out) } }
                } catch (e: Exception) {
                    channels.close(channel)
                    throw e
                }
                "Watch had $version, sent it ${release.version}."
            }
        }
    }

    private fun open(url: String): InputStream {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 15_000; readTimeout = 30_000 }
        // 404 is also what GitHub says while no release has been published.
        if (connection.responseCode != 200) throw java.io.IOException("GitHub answered ${connection.responseCode}")
        return connection.inputStream
    }
}
