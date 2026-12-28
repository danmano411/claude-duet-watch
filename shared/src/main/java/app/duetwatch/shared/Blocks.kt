package app.duetwatch.shared

import java.time.Instant
import java.time.format.TextStyle
import java.util.Locale

/** One line of a message that the watch draws: `[[<kind> <head>: <item> | <item>]]`, the head optional. */
data class Block(val kind: String, val head: String, val items: List<String>)

sealed interface Part {
    data class Prose(val text: String) : Part
    data class Drawn(val block: Block, val value: Any) : Part {
        /** The kind whose screen draws it: shapes, voxels and pixels share one. */
        val screen get() = if (value is SceneLine) "space" else block.kind
    }
}

/** What each kind makes of a block; null: malformed, and the line stays text. */
val KINDS: Map<String, (Block) -> Any?> = mapOf(
    "chips" to ::chips,
    "schedule" to ::parseSchedule,
    "card" to ::card,
    "progress" to ::progress,
    "countdown" to ::countdown,
    "route" to ::route,
    "places" to ::places,
    "table" to ::parseTable,
    "graph" to ::parseGraph,
    "space" to ::parseSpace,
    "pixels" to ::parsePixels,
    "voxels" to ::parseVoxels,
)

/** No line break inside, and no brackets of another block. */
private val BLOCK = Regex("""\[\[([a-z]++)((?:(?!\[\[|\]\]).)*)\]\]""")

/** Duet's screen puts a word joiner before the last word and isolates around names. */
private val MARKS = Regex("[\\u2060\\u2068\\u2069]")

/**
 * [text] in order, as prose and blocks. Prose is trimmed and never blank. Whatever cannot be drawn
 * stays in the prose, so nothing is hidden without being drawn.
 */
fun parts(text: String): List<Part> = buildList {
    var from = 0
    fun prose(to: Int) {
        // " · " is where Duet's notification broke a line, so next to a block it says nothing.
        val t = text.substring(from, to).trim { it.isWhitespace() || it == '·' || MARKS.matches(it.toString()) }
        if (t.isNotEmpty()) add(Part.Prose(t))
    }
    for (m in BLOCK.findAll(text)) {
        val drawn = drawn(m.groupValues[1], m.groupValues[2].replace(MARKS, "")) ?: continue
        prose(m.range.first)
        add(drawn)
        from = m.range.last + 1
    }
    prose(text.length)
}

/** [body] is all that follows the kind: an optional " head", then ": " and the items. */
private fun drawn(kind: String, body: String): Part.Drawn? {
    val colon = body.indexOf(": ")
    if (colon < 0 || (colon > 0 && body[0] != ' ')) return null
    val items = body.substring(colon + 2).split('|').map { it.trim() }
    if (items.any { it.isEmpty() }) return null
    val block = Block(kind, body.substring(0, colon).trim(), items)
    return KINDS[kind]?.invoke(block)?.let { Part.Drawn(block, it) }
}

/** The run of Claude's messages that holds [id]; empty if it is the user's or has gone. */
fun List<ChatMessage>.turnAround(id: String): List<ChatMessage> {
    val at = indexOfFirst { it.id == id && !it.fromUser }
    if (at < 0) return emptyList()
    return subList(0, at).takeLastWhile { !it.fromUser } + subList(at, size).takeWhile { !it.fromUser }
}

/** What stands for a block where it cannot be drawn: on a chip, in speech, on the tile, for TalkBack. */
fun blockLabel(part: Part.Drawn, now: Instant = Instant.now(), is24Hour: Boolean = false): String = when (val v = part.value) {
    is Chips -> (v.labels.size + if (v.openOnPhone) 1 else 0).let { if (it == 1) "1 reply choice" else "$it reply choices" }
    // The weekday tells the chips of several days apart.
    is Day -> v.date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.US) + v.events.size.let { if (it == 1) ", 1 event" else ", $it events" }
    is Card -> v.title
    is Progress -> "${v.label}, ${v.percent}%"
    is Countdown -> "${v.label}, ${v.whenText(now, is24Hour)}"
    is Route -> v.label
    is StopDay -> v.label
    is Table -> "${v.headers[0]} table".trim().replaceFirstChar { it.uppercase() } + v.rows.size.let { if (it == 1) ", 1 row" else ", $it rows" }
    is Graph -> "Graph, ${v.names.size} boxes"
    is SceneLine -> v.label
    else -> part.block.kind.replaceFirstChar { it.uppercase() }
}

private val ChatMessage.ownParts get() = if (fromUser) emptyList() else parts(text) // only Claude's are split

/** [shownText] without its blocks: what a bubble shows. Empty for a message that is only blocks. */
val ChatMessage.prose: String
    get() {
        val parts = ownParts
        if (parts.none { it is Part.Drawn }) return shownText
        return parts.filterIsInstance<Part.Prose>().joinToString("\n") { it.text }
    }

/** The reply chips of this message, all its chips blocks together and no more than three; null if it has none. */
val ChatMessage.replyChips: Chips?
    get() {
        val all = ownParts.mapNotNull { (it as? Part.Drawn)?.value as? Chips }
        val labels = all.flatMap { it.labels }.distinct()
        return if (all.isEmpty()) null else Chips(labels.take(MAX_CHIPS), all.any { it.openOnPhone } || labels.size > MAX_CHIPS)
    }

/** The blocks of this message that have a screen of their own: all but the reply chips. */
val ChatMessage.drawings: List<Part.Drawn>
    get() = ownParts.filterIsInstance<Part.Drawn>().filter { it.value !is Chips }

/** What one screen draws. [tapped]: the place in [values] to open at; [arrivedAt]: when the newest of them came. */
data class Drawing(val values: List<Any>, val tapped: Int, val arrivedAt: Long)

/** All blocks of [kind], as [Part.Drawn.screen] has it, in the turn of message [id], opened at its [nth]; null if that message has gone, or has none any more. */
fun List<ChatMessage>.drawing(id: String, kind: String, nth: Int = 0): Drawing? {
    val drawn = turnAround(id).flatMap { m -> m.drawings.filter { it.screen == kind }.map { m to it.value } }
    val own = drawn.indices.filter { drawn[it].first.id == id }
    val tapped = own.getOrNull(nth) ?: own.lastOrNull()
    return if (tapped == null) null else Drawing(drawn.map { it.second }, tapped, drawn.maxOf { it.first.timeMillis })
}

/** Longer apart than this, two messages of Claude's in a row are not one answer: the question is an old one. */
private const val SAME_ANSWER_MILLIS = 10 * 60_000L

/** Whether the chips of [id] may still be tapped: the answer they belong to is the last thing in the thread. */
fun List<ChatMessage>.isLive(id: String): Boolean {
    val last = lastOrNull() ?: return false
    return turnAround(id).any { it.id == last.id } && last.timeMillis - first { it.id == id }.timeMillis <= SAME_ANSWER_MILLIS
}

private val OPEN_BLOCK = Regex("""\[\[(?:[a-z][^\[\]\n]*\]?)?$""")

/** [text] without a block at its end that has begun and not closed, as one looks while it arrives. */
fun withoutOpenBlock(text: String): String {
    val open = OPEN_BLOCK.find(text) ?: return text
    return text.substring(0, open.range.first).trimEnd { it.isWhitespace() || it == '·' }
}

/** A card says all of itself, as Duet's own sentence for one does: "Flight DL123: Gate B12, Seat 14C." */
private fun sentence(card: Card): String {
    val all = card.title + ": " + card.rows.joinToString { (label, value) -> "$label $value" }
    return if (all.last() in ".!?") all else "$all."
}

/**
 * [shownText] for speech and the tile: the prose, with [blockLabel] (a card: its sentence) where each block
 * stood, then the names of files, links and tasks it does not mention itself.
 */
fun ChatMessage.proseText(now: Instant = Instant.now(), is24Hour: Boolean = false): String {
    val parts = ownParts
    val text = if (parts.none { it is Part.Drawn }) shownText else parts.joinToString("\n") {
        when (it) {
            is Part.Prose -> it.text
            is Part.Drawn -> (it.value as? Card)?.let(::sentence) ?: blockLabel(it, now, is24Hour)
        }
    }
    fun String.plain() = replace('\u00A0', ' ')
    return (listOf(text) + attachments.map { it.name }.filter { it !in text.plain() }).joinToString("\n")
}

/** [proseText] as of now. */
val ChatMessage.proseText: String get() = proseText()
