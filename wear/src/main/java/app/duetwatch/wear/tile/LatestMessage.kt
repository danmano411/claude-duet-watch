package app.duetwatch.wear.tile

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Countdown
import app.duetwatch.shared.Day
import app.duetwatch.shared.Due
import app.duetwatch.shared.Part
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Progress
import app.duetwatch.shared.blockLabel
import app.duetwatch.shared.clock
import app.duetwatch.shared.drawings
import app.duetwatch.shared.parts
import app.duetwatch.shared.prose
import app.duetwatch.shared.proseText
import app.duetwatch.shared.replyChips
import app.duetwatch.shared.turnAround
import app.duetwatch.shared.upcoming
import app.duetwatch.wear.ROUTE_CONVERSATION
import app.duetwatch.wear.blockRoute
import java.time.Instant
import java.time.format.TextStyle
import java.util.Locale

/** Characters kept for the tile; the layout ellipsizes to 3 lines, this only keeps the proto small. */
const val TILE_MAX_CHARS = 160

/** Characters kept of the title of an event on now, so that the time it ends still fits behind it. */
private const val TITLE_MAX_CHARS = 36

/** Newest message from Duet to read out: not one that is only the reply chips to the one before it. */
private fun PhoneState.newestToRead(): ChatMessage? {
    val newest = messages.lastOrNull { !it.fromUser } ?: return null
    return messages.turnAround(newest.id).lastOrNull { it.replyChips == null || it.prose.isNotBlank() || it.drawings.isNotEmpty() } ?: newest
}

/** [newestToRead], cut to [TILE_MAX_CHARS], or null if there is none. */
fun PhoneState.latestDuetText(now: Instant = Instant.now(), is24Hour: Boolean = false): String? {
    val text = newestToRead()?.proseText(now, is24Hour)?.trim().orEmpty()
    return if (text.isEmpty()) null else text.cut()
}

private fun String.cut(max: Int = TILE_MAX_CHARS): String {
    if (length <= max) return this
    // Do not split a surrogate pair.
    val end = if (Character.isHighSurrogate(this[max - 1])) max - 1 else max
    return substring(0, end) + "…"
}

/** The progress, or countdown still running, that Duet's newest turn ends on; null if it has neither. */
private fun PhoneState.newestMeter(now: Instant): Part.Drawn? {
    val last = messages.lastOrNull { !it.fromUser } ?: return null
    return messages.turnAround(last.id).flatMap { parts(it.text) }.filterIsInstance<Part.Drawn>().lastOrNull {
        val value = it.value
        value is Progress || (value is Countdown && value.target.toInstant() > now)
    }
}

/** The event on now or coming up in the schedules of Duet's newest turn; null if it has none left. */
private fun PhoneState.scheduleLine(now: Instant, is24Hour: Boolean): TileLine? {
    val last = messages.lastOrNull { !it.fromUser } ?: return null
    val blocks = messages.turnAround(last.id).flatMap { m ->
        m.drawings.mapNotNull { it.value as? Day }.mapIndexed { nth, day -> ScheduleRef(m.id, nth) to day }
    }
    val (event, due, until) = upcoming(blocks.map { it.second }, now) ?: return null
    val text = when (due) {
        Due.NOW -> "Now: ${event.title.cut(TITLE_MAX_CHARS)} until ${event.end.toLocalTime().clock(is24Hour)}"
        Due.NEXT -> "Next: ${event.start.toLocalTime().clock(is24Hour)} ${event.title}"
        Due.LATER -> "${event.start.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US)}: ${event.title}"
    }
    val date = event.start.toLocalDate()
    return TileLine(text.cut(), false, until, event.place?.cut(), blocks.first { it.second.date == date }.first)
}

/** When a countdown's line stops being true: at its end, and at midnight, for the day it names or does not. */
private fun Countdown.staleAt(now: Instant): Instant {
    val midnight = now.atOffset(target.offset).toLocalDate().plusDays(1).atStartOfDay().toInstant(target.offset)
    return target.toInstant().takeIf { it > now && it < midnight } ?: midnight
}

/** The [nth] schedule block of message [messageId]: what a tap opens. */
data class ScheduleRef(val messageId: String, val nth: Int)

/**
 * What the tile shows. [notice] lines are not messages and are drawn dimmer. [until]: when the line
 * stops being true, so the tile is drawn again. [place] is a line of its own. [schedule]: the day a tap
 * opens, in place of the conversation.
 */
data class TileLine(
    val text: String,
    val notice: Boolean,
    val until: Instant? = null,
    val place: String? = null,
    val schedule: ScheduleRef? = null,
)

/** The screen a tap on the line opens. */
val TileLine.route: String get() = schedule?.let { blockRoute(it.messageId, "schedule", it.nth) } ?: ROUTE_CONVERSATION

/** [state] is null when the phone never wrote one; [readFailed] when the Data Layer could not be read. */
fun tileLine(state: PhoneState?, readFailed: Boolean, now: Instant = Instant.now(), is24Hour: Boolean = false): TileLine = when {
    readFailed -> TileLine("Can't reach phone", true)
    state == null -> TileLine("No messages yet", true)
    !state.listenerEnabled || !state.duetPackageSet -> TileLine("Finish setup on phone", true)
    else -> state.newestMeter(now)?.let { TileLine(blockLabel(it, now, is24Hour), false, (it.value as? Countdown)?.staleAt(now)) }
        ?: state.scheduleLine(now, is24Hour)
        ?: state.latestDuetText(now, is24Hour)?.let { text ->
            val countdowns = state.newestToRead()!!.drawings.mapNotNull { it.value as? Countdown }
            TileLine(text, false, countdowns.minOfOrNull { it.staleAt(now) })
        }
        ?: TileLine("No messages yet", true)
}

// ponytail: a countdown weeks away has a new line every day. After this many the last one stays until the phone writes again.
private const val MAX_LINES_AHEAD = 32

/** The line at [now] and those that take its place as time passes, each when the one before it is no longer true. */
fun linesAhead(state: PhoneState?, now: Instant, is24Hour: Boolean = false): List<TileLine> =
    generateSequence(tileLine(state, readFailed = false, now, is24Hour)) { line ->
        line.until?.let { tileLine(state, readFailed = false, it, is24Hour) }
    }.take(MAX_LINES_AHEAD).toList()
