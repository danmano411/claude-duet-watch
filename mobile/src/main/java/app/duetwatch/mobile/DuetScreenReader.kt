package app.duetwatch.mobile

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import app.duetwatch.shared.Attachment
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/**
 * One message as Duet's conversation screen shows it. [cutTop]: the row runs off the top of the
 * screen, so [text] is only the end of the message. [rows]: the list rows that make up [text];
 * Duet draws two rich messages in a row as one bubble, so a line can hold more than one.
 */
data class ScreenLine(
    val text: String, val fromUser: Boolean, val cutTop: Boolean = false, val rows: List<String> = listOf(text),
    val attachments: List<Attachment> = emptyList(),
)

/**
 * The messages Duet's conversation shows, top to bottom. [atEnd]: the list is scrolled to its newest
 * message. [channel]: the name of the channel they are in, null when the screen does not say.
 */
data class Screen(val lines: List<ScreenLine>, val atEnd: Boolean, val channel: String? = null)

/** The part of an accessibility node the parser needs, so the parser can be tested without Android. */
class ScreenNode(
    val text: String?,
    val left: Int,
    val right: Int,
    val editable: Boolean,
    val scrollable: Boolean, // scrolls, or is a list too short to scroll
    val children: List<ScreenNode>,
    val moreBelow: Boolean = false, // a scrolling node says it can still be scrolled down
    val top: Int = 0,
    val bottom: Int = 0,
    val moreAbove: Boolean = false, // and that it can be scrolled up
    val button: Boolean = false,
    val description: String? = null,
)

/**
 * Optional and read-only. Duet posts no notification while its own screen is open, so answers given
 * then never reach the watch. This copies the messages visible in the chosen Duet app's open
 * conversation into the watch thread. It gets events from that one package and never performs an
 * action: no typing, no taps, no gestures. Message text is never logged.
 */
class DuetScreenReader : AccessibilityService() {
    private var last: Screen? = null
    private var seen: Screen? = null // what the latest look found, until a later look agrees
    private var seenAt = 0L
    private val main = Handler(Looper.getMainLooper())
    private val look = Runnable { read() }

    override fun onServiceConnected() {
        Log.i(TAG, "screen reader connected")
        instance = this
        connected.value = true
        restrict()
        read() // Duet may already be open
    }

    /** The system then only delivers events from the chosen app. With none chosen: from this app, which is nothing useful. */
    private fun restrict() {
        serviceInfo = serviceInfo.apply { packageNames = arrayOf(Settings(this@DuetScreenReader).duetPackage ?: packageName) }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        // Package check first: nothing on screen is read before it passes.
        if (event.packageName == Settings(this).duetPackage) read()
    }

    private fun read() {
        val pkg = Settings(this).duetPackage ?: return
        // While the list scrolls, the nodes of one look are from different moments and make up messages
        // that are not there. So nothing comes from the cache, and two looks a moment apart have to agree.
        if (Build.VERSION.SDK_INT >= 33) clearCache()
        val root = rootInActiveWindow ?: return
        if (root.packageName != pkg) return
        val screen = ScreenParser.parse(root.toScreenNode(Budget(MAX_NODES)), resources.displayMetrics.density)
        // Every channel, project and session looks alike but for its header.
        if (screen.channel != Settings(this).channel.name) return
        if (screen.lines.isEmpty() || screen == last) return
        val now = SystemClock.uptimeMillis()
        if (screen != seen) {
            seen = screen
            seenAt = now
            main.removeCallbacks(look)
            main.postDelayed(look, SECOND_LOOK_MILLIS)
            return
        }
        if (now - seenAt < SECOND_LOOK_MILLIS) return // an event in between: the look that waits decides
        last = screen
        Log.i(TAG, "duet screen: ${screen.lines.size} messages, atEnd=${screen.atEnd}")
        val repo = StateRepository.get(this)
        StateRepository.scope.launch { repo.update { it.withScreen(screen, Settings(this@DuetScreenReader).channel) } }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        main.removeCallbacks(look)
        Log.i(TAG, "screen reader stopped")
        if (instance === this) {
            instance = null
            connected.value = false
        }
        super.onDestroy()
    }

    private class Budget(var left: Int)

    private fun AccessibilityNodeInfo.toScreenNode(budget: Budget): ScreenNode {
        val r = Rect().also(::getBoundsInScreen)
        val kids = ArrayList<ScreenNode>()
        for (i in 0 until childCount) {
            if (budget.left-- <= 0) break
            getChild(i)?.let { kids += it.toScreenNode(budget) }
        }
        // Reading which scroll actions a node offers is not performing one.
        val moreBelow = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_DOWN in actionList
        val moreAbove = AccessibilityNodeInfo.AccessibilityAction.ACTION_SCROLL_UP in actionList
        // A list whose rows all fit does not count as scrollable, but it still says it is a list.
        val list = isScrollable || collectionInfo != null
        return ScreenNode(
            text?.toString(), r.left, r.right, isEditable, list, kids, moreBelow, r.top, r.bottom, moreAbove,
            className == "android.widget.Button", contentDescription?.toString(),
        )
    }

    companion object {
        private const val TAG = "DuetScreen"
        private const val SECOND_LOOK_MILLIS = 200L
        private const val MAX_NODES = 600 // ponytail: a longer screen is cut off here; raise if messages go missing
        @Volatile private var instance: DuetScreenReader? = null

        val connected = MutableStateFlow(false)

        /** The chosen Duet app or channel changed: follow it, and read again what is on screen. */
        fun sourceChanged() {
            instance?.apply {
                last = null
                restrict()
            }
        }
    }
}
