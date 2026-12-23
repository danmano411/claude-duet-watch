package app.duetwatch.mobile

import android.content.Context
import android.util.Log
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Status
import app.duetwatch.shared.appended
import app.duetwatch.shared.noPreview
import app.duetwatch.shared.toDataMap
import app.duetwatch.shared.toPhoneState
import kotlin.math.abs
import com.google.android.gms.wearable.DataClient
import com.google.android.gms.wearable.DataMapItem
import com.google.android.gms.wearable.PutDataMapRequest
import com.google.android.gms.wearable.Wearable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.tasks.await

private const val ECHO_WINDOW_MILLIS = 2 * 60 * 1000L

// A watch sign the user typed at the end is taken off the echo too, see [WatchInstructions.unmarked].
private fun echoes(sent: String, echo: String) = echo == sent || echo == WatchInstructions.unmarked(sent)

/**
 * Incoming Duet messages. The user's own echoed messages are dropped when a SENT message with the
 * same text was sent within 2 minutes of the echo's own timestamp (stable across re-posts of the history).
 * A message that was first read off Duet's screen is the same message: it keeps its place and takes
 * the notification's id, so it is not added a second time behind newer ones.
 */
fun PhoneState.withIncoming(incoming: List<ChatMessage>): PhoneState {
    var out = messages
    for (m in incoming) {
        if (m.fromUser && out.any { it.fromUser && it.status == Status.SENT && echoes(it.text, m.text) && abs(m.timeMillis - it.timeMillis) <= ECHO_WINDOW_MILLIS }) continue
        if (out.none { it.id == m.id }) {
            val key = m.text.letters()
            val list = out
            // The newest line may be an answer the screen reader caught half written.
            val i = list.indices.lastOrNull { j ->
                val line = list[j].text.letters()
                list[j].id.startsWith(SCREEN_ID) && list[j].fromUser == m.fromUser && (
                    sameText(line, key, m.fromUser, growing = j == list.lastIndex && !m.fromUser) ||
                        sameText(key, line, m.fromUser, growing = false) // the notification is the shorter wording
                    )
            }
            // A message behind that line which is older than this one rules the line out: this one is new.
            if (i != null && list.drop(i + 1).none { !it.id.startsWith(SCREEN_ID) && it.timeMillis < m.timeMillis }) {
                out = list.toMutableList().also { it[i] = it[i].copy(id = m.id) }
            }
        }
        // Duet's notification may hold only the start of a reply (a preview, or a cut at Android's limit)
        // and never has its bullets or code, so it never takes from one of Claude's messages: what the
        // screen showed of it is kept. A streaming answer has new words and comes through.
        val old = if (m.cut || !m.fromUser) out.firstOrNull { it.id == m.id } else null
        // "New message" says nothing at all, so it replaces nothing.
        val had = old?.text?.letters().orEmpty()
        val got = m.text.letters()
        val fuller = old != null && (m.noPreview ||
            (got.isNotEmpty() && had.startsWith(got) && (had.length > got.length || old.text.length >= m.text.length)))
        // With the same words, a notification that is whole also says the message is.
        out = out.appended(if (fuller) m.copy(text = old!!.text, cut = old.cut && (m.cut || had != got)) else m)
    }
    return copy(messages = out)
}

/**
 * A message sent from the watch. Duet may echo it before we get here, so drop an echo (same
 * text, from the user, read from Duet's notification) stamped within 2 minutes of the send,
 * the same rule as [withIncoming].
 */
fun PhoneState.withSent(sent: ChatMessage): PhoneState =
    copy(messages = messages
        .filterNot {
            it.fromUser && it.status == Status.RECEIVED && it.id != sent.id && echoes(sent.text, it.text) &&
                abs(it.timeMillis - sent.timeMillis) <= ECHO_WINDOW_MILLIS
        }
        .appended(sent))

private const val SCREEN_ID = "s" // ids of lines read off Duet's screen start with this; notification ids are plain hex
private const val MIN_PREFIX = 80
private const val MIN_PREVIEW = 40 // Duet previews a long reply with its first sentences only, which can be short

// Duet's screen shows rendered text and its notification the raw text, so compare letters and digits only.
// The notification leaves code blocks out, so they do not count, unless there is nothing else.
private fun String.letters(): String {
    val prose = lineSequence().filterNot { it.startsWith(ScreenParser.CODE_MARK) }.joinToString("")
    return prose.filter { it.isLetterOrDigit() }.ifEmpty { filter { it.isLetterOrDigit() } }
}

/**
 * The same message, worded by two sources: equal, or one a long start of the other (a text cut
 * for length). Claude's [known] counts as such a start from [MIN_PREVIEW] letters. [growing]: [known]
 * is the newest message and may be an answer caught while short.
 * Deliberately strict: a wrong "same" loses a message, a wrong "different" only shows it twice.
 */
private fun sameText(known: String, shown: String, fromUser: Boolean, growing: Boolean) =
    known == shown ||
        (!fromUser && known.length >= MIN_PREVIEW && shown.startsWith(known)) ||
        (minOf(known.length, shown.length) >= MIN_PREFIX && (known.startsWith(shown) || shown.startsWith(known))) ||
        (growing && known.isNotEmpty() && shown.startsWith(known))

/**
 * Whether [rows], from row [from] on, begin with [message]: its words are a run of whole rows, or,
 * as a preview, at least [MIN_PREVIEW] letters of their start.
 */
private fun startsAt(message: ChatMessage, rows: List<String>, from: Int): Boolean {
    val key = message.text.letters()
    if (message.fromUser || message.noPreview || key.isEmpty()) return false
    fun words(to: Int) = rows.subList(from, to).joinToString("\n").letters()
    return (from + 1..rows.size).any { words(it) == key } || (key.length >= MIN_PREVIEW && words(rows.size).startsWith(key))
}

/**
 * Two rich messages in a row are one bubble on Duet's screen. Where [thread] already has them one
 * by one, the line is cut again: before the row where the message that directly follows the one the
 * line starts with begins. Without two such neighbours it stays whole.
 */
private fun ScreenLine.split(thread: List<ChatMessage>): List<ScreenLine> {
    if (fromUser) return listOf(this)
    fun piece(from: Int, to: Int) = rows.subList(from, to).let { ScreenLine(it.joinToString("\n"), false, rows = it) }
    val out = ArrayList<ScreenLine>()
    var start = 0
    for (k in 1 until rows.size) {
        // A row that is only code adds no words to compare, and stays with the message before it.
        if (rows[k].lines().all { it.startsWith(ScreenParser.CODE_MARK) }) continue
        val before = piece(start, k).text.letters()
        val here = thread.zipWithNext().any { (a, b) ->
            startsAt(a, rows, start) && before.startsWith(a.text.letters()) && startsAt(b, rows, k)
        }
        if (here) {
            out += piece(start, k)
            start = k
        }
    }
    return if (start == 0) listOf(this) else out + piece(start, rows.size)
}

/**
 * Merges what Duet's open conversation shows ([lines], top to bottom) into the thread. The lines
 * are lined up with the thread as the longest run of messages both have, in order; where two
 * line-ups are as long, the one that uses the later screen lines is taken. A line already here
 * keeps its place and id. A message without a preview takes the line of Claude's at its place: next
 * to a message both have, or newest and at the bottom of the screen. A new line goes in front of the
 * next line that is already here. New lines below the last known one are added at the end only when
 * the screen is [atEnd]: scrolled up, Duet shows old messages, and those must never look like the
 * newest ones. A last line that is cut off at the top never makes a message: it can only continue
 * the newest one, see [stitched]. A line holding several messages is cut apart first, see [split].
 * ponytail: the screen has no times, so a new line takes its neighbour's time, or [now] at the end.
 */
fun PhoneState.withScreen(screen: List<ScreenLine>, atEnd: Boolean = true, now: Long = System.currentTimeMillis()): PhoneState {
    val tail = screen.lastOrNull()?.takeIf { it.cutTop }
    val lines = screen.filterNot { it.cutTop }.flatMap { it.split(messages) }
    val keys = messages.map { it.text.letters() }
    val shown = lines.map { it.text.letters() }
    val n = lines.size
    val m = messages.size
    fun worded(i: Int, j: Int) = !messages[j].noPreview && lines[i].fromUser == messages[j].fromUser &&
        sameText(keys[j], shown[i], lines[i].fromUser, growing = j == messages.lastIndex && !lines[i].fromUser)
    // A message without a preview has no words to compare: its neighbours tell where it is.
    fun placed(i: Int, j: Int) = messages[j].noPreview && !lines[i].fromUser && (
        (atEnd && i == n - 1 && j == m - 1) || listOf(-1, 1).any { step ->
            var k = step
            while (i + k in 0 until n && j + k in 0 until m && messages[j + k].noPreview && !lines[i + k].fromUser) k += step
            i + k in 0 until n && j + k in 0 until m && worded(i + k, j + k)
        })
    fun same(i: Int, j: Int) = worded(i, j) || placed(i, j)

    val best = Array(n + 1) { IntArray(m + 1) } // best[i][j]: longest common run of the first i lines and first j messages
    for (i in 1..n) for (j in 1..m) {
        best[i][j] = if (same(i - 1, j - 1)) best[i - 1][j - 1] + 1 else maxOf(best[i - 1][j], best[i][j - 1])
    }
    val match = IntArray(n) { -1 }
    var i = n
    var j = m
    while (i > 0 && j > 0) {
        when {
            same(i - 1, j - 1) -> { match[i - 1] = j - 1; i--; j-- }
            best[i - 1][j] >= best[i][j - 1] -> i--
            else -> j--
        }
    }

    val ids = messages.mapTo(HashSet()) { it.id }
    fun added(line: ScreenLine, time: Long): ChatMessage {
        var id = SCREEN_ID + NotificationParser.id(line.fromUser, line.text)
        while (!ids.add(id)) id = SCREEN_ID + NotificationParser.id(id) // the same text twice still needs two ids
        return ChatMessage(id, line.text, line.fromUser, time, Status.RECEIVED)
    }
    val out = ArrayList<ChatMessage>()
    val waiting = ArrayList<ScreenLine>()
    var next = 0
    for ((k, line) in lines.withIndex()) {
        val at = match[k]
        if (at < 0) {
            waiting += line
            continue
        }
        while (next < at) out += messages[next++]
        waiting.forEach { out += added(it, messages[at].timeMillis) }
        waiting.clear()
        val known = messages[next++]
        // The screen's text wins when it says more: Claude's notification may hold only the start of a
        // reply, and has no bullets or code. A line that was itself read off the screen also follows it
        // as the answer grows.
        val longer = known.noPreview || ((known.cut || !known.fromUser) && shown[k].length > keys[at].length) ||
            ((known.id.startsWith(SCREEN_ID) || (!known.fromUser && shown[k] == keys[at])) && line.text.length > known.text.length)
        out += if (longer) known.copy(text = line.text, cut = false) else known
    }
    while (next < messages.size) out += messages[next++]
    if (atEnd) waiting.forEach { out += added(it, now) }
    // appended() also cuts long text and keeps the newest MAX_MESSAGES.
    var result = out.fold(emptyList<ChatMessage>()) { all, msg -> all.appended(msg) }
    val newest = result.lastOrNull()
    if (tail != null && atEnd && newest != null && newest.id.startsWith(SCREEN_ID) && newest.fromUser == tail.fromUser) {
        stitched(newest.text, tail.text)?.let { result = result.appended(newest.copy(text = it)) }
    }
    return copy(messages = result)
}

/**
 * An answer that has grown taller than the screen: [known] is what was read while its top was
 * still showing, [shown] its paragraphs that are on screen now. Returns [known] carried on with
 * [shown] where the end of one is the start of the other (the last shared paragraph may have
 * grown), or null when they do not overlap.
 */
internal fun stitched(known: String, shown: String): String? {
    val a = known.split("\n")
    val b = shown.split("\n")
    for (k in a.indices) {
        val n = a.size - k
        if (n <= b.size && (0 until n).all { i -> if (i == n - 1) b[i].startsWith(a[k + i]) else b[i] == a[k + i] }) {
            return (a.take(k) + b).joinToString("\n")
        }
    }
    return null
}

private const val NOTICE_WINDOW_MILLIS = 5_000L // Duet's notice followed the reply by 250 ms on a real phone; room for a cold start

/**
 * Duet posted, at [noticeTime], that it could not send a reply: that is the newest message passed
 * to it in the seconds before. A notice that arrives before the send is recorded marks nothing,
 * and the message stays SENT.
 */
fun PhoneState.withSendFailed(noticeTime: Long): PhoneState {
    // The newest message of the user's in the window, whatever became of it: Duet repeats its
    // notices, and a second pass, or a notice about something else, must not reach the message before.
    val i = messages.indexOfLast { it.fromUser && noticeTime - it.timeMillis in 0..NOTICE_WINDOW_MILLIS }
    return if (i < 0 || messages[i].status != Status.SENT) this else copy(messages = messages.toMutableList().also { it[i] = it[i].copy(status = Status.FAILED) })
}

class StateRepository private constructor(private val context: Context) {
    private val mutex = Mutex()
    private var loaded = false
    private val _state = MutableStateFlow(PhoneState())
    private val _error = MutableStateFlow<String?>(null)

    val state: StateFlow<PhoneState> = _state
    /** Why the Data Layer is unusable (for example no Wear OS setup on this phone), or null. */
    val error: StateFlow<String?> = _error

    suspend fun update(transform: (PhoneState) -> PhoneState): PhoneState = mutex.withLock {
        var applied = false
        try {
            val data = Wearable.getDataClient(context)
            load(data)
            _state.value = transform(_state.value)
            applied = true
            val req = PutDataMapRequest.create(Protocol.PATH_STATE).apply { dataMap.putAll(_state.value.toDataMap()) }
            data.putDataItem(req.asPutDataRequest().setUrgent()).await()
            _error.value = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keep the in-memory state so the phone UI still works, and show why the watch is not updated.
            Log.w(TAG, "Data Layer unavailable: ${e.javaClass.simpleName}")
            _error.value = "Watch link unavailable: ${e.message ?: e.javaClass.simpleName}"
            if (!applied) _state.value = transform(_state.value)
        }
        Log.i(TAG, "state: ${_state.value.messages.size} messages, canReply=${_state.value.canReply}")
        _state.value
    }

    private suspend fun load(data: DataClient) {
        if (loaded) return
        loaded = true // if reading fails, carry on with what is in memory
        val items = data.getDataItems(PutDataMapRequest.create(Protocol.PATH_STATE).uri).await()
        try {
            // The stored canReply belongs to an earlier process; the reply action only lives in memory.
            items.firstOrNull()?.let {
                _state.value = DataMapItem.fromDataItem(it).dataMap.toPhoneState()
                    .copy(canReply = ReplyCache.has(Settings(context).duetPackage))
            }
        } finally {
            items.release()
        }
    }

    /** The stored state, read from the DataItem first if this process has not yet. */
    suspend fun current(): PhoneState = mutex.withLock {
        try {
            load(Wearable.getDataClient(context))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "could not read stored state: ${e.javaClass.simpleName}")
        }
        _state.value
    }

    /** Number of reachable watches; throws if the Wearable API is unavailable. */
    suspend fun connectedWatches(): Int = Wearable.getNodeClient(context).connectedNodes.await().size

    companion object {
        private const val TAG = "DuetState"
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        @Volatile private var instance: StateRepository? = null
        fun get(context: Context): StateRepository = instance ?: synchronized(this) {
            instance ?: StateRepository(context.applicationContext).also { instance = it }
        }
    }
}
