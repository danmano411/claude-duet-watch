package app.duetwatch.mobile

import android.accessibilityservice.AccessibilityService
import android.graphics.Rect
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

/** One message as Duet's conversation screen shows it. */
data class ScreenLine(val text: String, val fromUser: Boolean)

/** The part of an accessibility node the parser needs, so the parser can be tested without Android. */
class ScreenNode(
    val text: String?,
    val left: Int,
    val right: Int,
    val editable: Boolean,
    val scrollable: Boolean,
    val children: List<ScreenNode>,
)

/**
 * Optional and read-only. Duet posts no notification while its own screen is open, so answers given
 * then never reach the watch. This copies the messages visible in the chosen Duet app's open
 * conversation into the watch thread. It gets events from that one package and never performs an
 * action: no typing, no taps, no gestures. Message text is never logged.
 */
class DuetScreenReader : AccessibilityService() {
    private var last: List<ScreenLine> = emptyList()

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
        val root = rootInActiveWindow ?: return
        if (root.packageName != pkg) return
        val lines = ScreenParser.parse(root.toScreenNode(Budget(MAX_NODES)))
        if (lines.isEmpty() || lines == last) return
        last = lines
        Log.i(TAG, "duet screen: ${lines.size} messages")
        val repo = StateRepository.get(this)
        StateRepository.scope.launch { repo.update { it.withScreen(lines) } }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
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
        return ScreenNode(text?.toString(), r.left, r.right, isEditable, isScrollable, kids)
    }

    companion object {
        private const val TAG = "DuetScreen"
        private const val MAX_NODES = 600 // ponytail: a longer screen is cut off here; raise if messages go missing
        @Volatile private var instance: DuetScreenReader? = null

        val connected = MutableStateFlow(false)

        /** The chosen Duet app changed: follow it. */
        fun packageChanged() { instance?.restrict() }
    }
}
