package app.duetwatch.mobile

import app.duetwatch.shared.Attachment
import app.duetwatch.shared.Card
import app.duetwatch.shared.NO_CELL
import app.duetwatch.shared.Part
import app.duetwatch.shared.Table
import app.duetwatch.shared.parts

/**
 * Finds the messages in a tree of Duet's conversation screen. These are layout rules read off
 * Claude Duet in December 2026, not an API: if Duet changes its screen they can stop matching.
 *
 * The conversation is the list on a screen that has a message box. Each message is a
 * row with its text nested inside a bubble; date lines are bare text directly in the list. The
 * user's bubbles hug the right edge and Claude's the left. A reply with a heading, list, code or
 * table is several rows drawn as one bubble. A card or a table is kept as a [[card ...]] or [[table ...]] block.
 */
object ScreenParser {
    /** Starts every line of a code block, its "Code:" header too. Not seen on screen. */
    internal const val CODE_MARK = '\u2063'
    private const val CHANNEL = " channel"
    private const val CARD = "Made by Claude"
    private const val COPY_CODE = "Copy code"
    private const val COPY_TABLE = "Copy table"
    private const val INVISIBLE = "\u2060\u2068\u2069" // word joiner, and the isolates around names
    // A short name, then the message between isolate marks: the marks do not depend on the language.
    private val QUOTED = Regex("[^\u2068]{1,20}: \u2068(.+)\u2069", RegexOption.DOT_MATCHES_ALL)
    // "Open", then the file's name between the marks.
    private val FILE = Regex("[^\u2068]{1,20} \u2068([^\u2069]+)\u2069")
    private val HOST = Regex("[\\p{L}\\d.-]+\\.\\p{L}{2,}")
    // The description of a task's icon, then the task's name, held together by no-break spaces.
    private val TASK = Regex("([^,\n]{1,30}),\u00A0\u2060([^ \n]+)")
    private const val MAX_ATTACHMENTS = 5
    private const val MAX_NAME = 80
    private val MARKER = Regex("\u2022|\\d{1,3}\\.?")
    // Claude's plain bubble starts 16 dp from the edge; the rows of a rich reply start at 20 dp or more.
    private const val BUBBLE_EDGE_DP = 18

    /** [density]: pixels per dp, as the positions are in pixels. */
    fun parse(root: ScreenNode, density: Float): Screen {
        val none = Screen(emptyList(), atEnd = true)
        val all = root.flatten()
        // Only a conversation has a message box; lists of sessions and settings do not.
        if (all.none { it.editable }) return none
        val list = all.filter { it.scrollable }.maxByOrNull { it.texts().size } ?: return none
        // A list that does not say it can scroll down counts as showing the newest message.
        return Screen(lines(list, (BUBBLE_EDGE_DP * density).toInt()), atEnd = !list.moreBelow, channel = channel(root, list))
    }

    /**
     * The open channel, by the button in the header: "ai-news channel", and "Claude" in the main one.
     * The label Duet gives the whole screen is no use: it can still name the channel that was open before.
     * ponytail: English only. In another language nothing is read off the screen; notifications still work.
     */
    private fun channel(root: ScreenNode, list: ScreenNode): String? {
        fun outside(n: ScreenNode): List<ScreenNode> = if (n === list) emptyList() else listOf(n) + n.children.flatMap(::outside)
        val header = outside(root).filter { it.button }.mapNotNull { it.description?.clean() }
        return header.firstOrNull { it.endsWith(CHANNEL) }?.removeSuffix(CHANNEL) ?: MAIN.takeIf { "Claude" in header }
    }

    private fun lines(list: ScreenNode, edge: Int): List<ScreenLine> {
        // Top to bottom, whichever way round the list hands over its rows. A row without text is a
        // spacer or a divider; at the top edge it can also be all that is left of a rich reply's row,
        // and what follows is then not the start. One block is one message: a row, or all the rows of
        // one rich reply.
        val blocks = ArrayList<MutableList<ScreenNode>>()
        val attached = HashMap<ScreenNode, List<Attachment>>() // what a row without words of its own adds to the block that starts with this one
        var open: MutableList<ScreenNode>? = null // the rich reply the next row may belong to
        for (row in list.children.sortedBy { it.top }) {
            when {
                row.text != null -> open = null // bare text directly in the list is a date line
                row.texts().isEmpty() && row.attachments().isNotEmpty() -> {
                    val sides = row.flatten().filter { it.button }
                    open = null
                    if (sides.minOf { it.left } - list.left > list.right - sides.maxOf { it.right }) continue // at the user's side
                    val above = blocks.lastOrNull()?.first()?.takeUnless { it.isUsers() }
                    // At the top of what is shown, the message it came with is out of sight.
                    if (above != null) attached.merge(above, row.attachments()) { a, b -> a + b }
                    else if (blocks.isNotEmpty() || !list.moreAbove) blocks += mutableListOf(row)
                }
                row.texts().isEmpty() && !(list.moreAbove && row.top <= list.top && isRich(row, list, edge)) -> Unit
                isRich(row, list, edge) -> open?.add(row) ?: mutableListOf(row).also { blocks += it; open = it }
                else -> { blocks += mutableListOf(row); open = null }
            }
        }
        return blocks.mapIndexedNotNull { i, rows ->
            // With more to see above, the row at the top edge is cut off and its first paragraphs
            // are not in the tree. Mid-list it waits until it is seen whole. As the newest one it
            // is an answer taller than the screen: passed on marked, to continue a line already read.
            val cut = list.moreAbove && rows.first().top <= list.top
            if (cut && i < blocks.lastIndex) return@mapIndexedNotNull null
            val attachments = (rows.flatMap { it.attachments() } + attached[rows.first()].orEmpty()).distinct().take(MAX_ATTACHMENTS)
            if (isRich(rows.first(), list, edge)) {
                val texts = rows.map { richText(it, list) }.filter { it.isNotEmpty() }.ifEmpty { return@mapIndexedNotNull null }
                ScreenLine(texts.joinToString("\n"), fromUser = false, cutTop = cut, rows = texts, attachments = attachments)
            } else {
                val row = rows.single()
                card(row)?.let { return@mapIndexedNotNull ScreenLine(it, fromUser = false, cutTop = cut, attachments = attachments) }
                val texts = row.texts()
                if (texts.isEmpty()) return@mapIndexedNotNull ScreenLine(attachments.joinToString("\n") { it.name }, fromUser = false, attachments = attachments)
                val leftGap = texts.minOf { it.left } - list.left
                val rightGap = list.right - texts.maxOf { it.right }
                val fromUser = row.isUsers() || leftGap > rightGap
                // A lone character next to other text is a marker on the bubble, not part of the message.
                val words = texts.filter { it.text!!.trim().length > 1 }.ifEmpty { texts }
                val text = row.quoted().takeIf { fromUser } ?: words.joinToString("\n") { said(it, row) }
                ScreenLine(if (fromUser) WatchInstructions.unmarked(text) else text, fromUser, cutTop = cut, attachments = attachments)
            }
        }
    }

    /**
     * A row of a reply with a heading, list, code or table: Claude's, its text at the text edge
     * and nothing at a bubble's own left edge, as a plain bubble has.
     * ponytail: read off one version of Duet. Should its edges move, each row of such a reply is a
     * message of its own again.
     */
    private fun isRich(row: ScreenNode, list: ScreenNode, edge: Int): Boolean {
        val nodes = row.flatten()
        return !row.isUsers() && nodes.none { it.description == CARD } &&
            (row.texts().minOfOrNull { it.left } ?: list.left) - list.left < (list.right - list.left) / 5 &&
            nodes.none { it.left - list.left in 1..edge }
    }

    /**
     * A card as a `[[card ...]]` block: a heading, then one label and its value side by side on each
     * line. Null, and the row is read as plain text, for any other row, for one with a field to type
     * in, and for text the block cannot hold: it has to parse back to exactly what was read.
     */
    private fun card(row: ScreenNode): String? {
        val nodes = row.flatten()
        if (nodes.none { it.description == CARD } || nodes.any { it.editable }) return null
        val lines = row.texts().byLine()
        if (lines.size < 2 || lines.first().size != 1 || lines.drop(1).any { it.size != 2 }) return null
        val words = lines.map { line -> line.map { said(it, row) } }
        val card = Card(words[0][0], words.drop(1).map { it[0] to it[1] })
        val block = "[[card ${card.title}: " + card.rows.joinToString(" | ") { "${it.first} = ${it.second}" } + "]]"
        return block.takeIf { (parts(it).singleOrNull() as? Part.Drawn)?.value == card }
    }

    /** Top to bottom, and each line left to right. Beside a tall text the others may start lower: above its end is still the same line. */
    private fun List<ScreenNode>.byLine(): List<List<ScreenNode>> {
        val lines = ArrayList<MutableList<ScreenNode>>()
        for (n in sortedBy { it.top }) lines.lastOrNull()?.takeIf { n.top < it.first().bottom }?.add(n) ?: lines.add(mutableListOf(n))
        return lines.map { line -> line.sortedBy { it.left } }
    }

    private fun ScreenNode.isUsers() = flatten().any { it.description?.startsWith("You: ") == true }

    /**
     * The user's row describes itself as "You: " and the whole message between isolate marks. That
     * leaves out what else is in the row, such as the read receipt "Seen".
     */
    private fun ScreenNode.quoted(): String? = flatten()
        .firstNotNullOfOrNull { n -> n.description?.let(QUOTED::matchEntire) }
        ?.let { m -> m.groupValues[1].filterNot { it in INVISIBLE }.trim() }

    /** A rich row's text. Nodes on one line are a list marker and its item, or the cells of a table row. */
    private fun richText(row: ScreenNode, list: ScreenNode): String = table(row, list)
        ?: row.texts().byLine().joinToString("\n") { line ->
            val words = line.map { said(it, row) }
            val marker = words.first()
            // A marker touches its item; table cells stand well apart.
            val item = line.size > 1 && MARKER.matches(marker) && line[1].left - line[0].right <= (list.right - list.left) / 100
            when {
                !item -> words.joinToString(", ")
                marker == "\u2022" -> "$marker ${words.drop(1).joinToString(" ")}"
                else -> "${marker.removeSuffix(".")}. ${words.drop(1).joinToString(" ")}"
            }
        }

    /**
     * A table as a `[[table ...]]` block, each cell in the column whose left it has. Null, and the row
     * is read as text, unless the block parses back to exactly the cells read.
     */
    private fun table(row: ScreenNode, list: ScreenNode): String? {
        val copy = row.buttons(COPY_TABLE).firstOrNull() ?: return null
        if (list.moreAbove && copy.top <= list.top) return null // cut off by the top edge: the header may be gone
        val cells = row.texts()
        val lines = cells.byLine()
        val lefts = cells.map { it.left }.distinct().sorted()
        val grid = lines.map { line -> lefts.map { left -> line.filter { it.left == left }.joinToString("\n") { said(it, row) } } }
        if (grid.size < 2 || grid.drop(1).any { it[0].isEmpty() }) return null // without its first cell a line may belong to the one above
        val rows = grid.drop(1)
        val block = "[[table ${grid[0].joinToString("; ")}: ${rows.joinToString(" | ") { it.joinToString("; ") }}]]"
        val read = Table(grid[0], rows.map { cs -> cs.map { it.ifEmpty { NO_CELL } } })
        return block.takeIf { (parts(it).singleOrNull() as? Part.Drawn)?.value == read }
    }

    /**
     * The files, links and tasks in a row of Claude's. A file or a link is a button laid over its name
     * and what it is. A task is named inside the text, behind an icon that says how far it is.
     * ponytail: a task is only found at the start of a text; further on, nothing shows where the
     * icon's description begins, and it stays in the text.
     */
    private fun ScreenNode.attachments(): List<Attachment> {
        if (!hasFiles()) return emptyList()
        return flatten().mapNotNull { n ->
            n.fileOrLink() ?: n.task()?.let { attachment(it.groupValues[2].replace('\u00A0', ' ').trimEnd('.', ','), it.groupValues[1]) }
        }
    }

    /** Whether what looks like a file or a link in this row is one: in your own messages and in cards it is part of the words. */
    private fun ScreenNode.hasFiles() = !isUsers() && flatten().none { it.description == CARD }

    private fun ScreenNode.fileOrLink(): Attachment? {
        val texts = coveredTexts() ?: return null
        val file = flatten().firstNotNullOfOrNull { it.description?.let(FILE::matchEntire) }?.groupValues?.get(1)
        return when {
            file != null -> attachment(file, texts.drop(1).joinToString(" \u00b7 "))
            texts.size == 2 && HOST.matches(texts[1]) -> attachment(texts[0], texts[1])
            else -> null
        }
    }

    /** The texts in this if a button is laid over all of it, or null. */
    private fun ScreenNode.coveredTexts() =
        if (children.none { it.button && it.covers(this) }) null else flatten().mapNotNull { t -> t.text?.clean()?.ifEmpty { null } }

    private fun attachment(name: String, detail: String) = Attachment(name.clean().take(MAX_NAME), detail.clean().take(MAX_NAME))

    /** An icon inside a text is a node of its own under it, which words alone cannot make. */
    private fun ScreenNode.task() = text?.takeIf { children.isNotEmpty() }?.let { TASK.matchAt(it, 0) }

    private fun String.clean() = filterNot { it in INVISIBLE }.trim()

    /** One text node as the message words it, without the state of a task. Code is marked: Duet's notification leaves it out. */
    private fun said(node: ScreenNode, row: ScreenNode): String {
        val text = (node.task()?.let { node.text!!.removePrefix("${it.groupValues[1]},\u00A0") } ?: node.text!!).clean()
        if (row.buttons(COPY_CODE).isEmpty()) return text
        return "${CODE_MARK}Code:\n" + text.lines().joinToString("\n") { CODE_MARK + it }
    }

    private fun ScreenNode.flatten(): List<ScreenNode> = listOf(this) + children.flatMap { it.flatten() }

    private fun ScreenNode.buttons(label: String) =
        flatten().filter { b -> b.button && b.flatten().any { (it.description ?: it.text) == label } }

    private fun ScreenNode.covers(n: ScreenNode) = left <= n.left && top <= n.top && right >= n.right && bottom >= n.bottom

    /**
     * The nodes with message text: not a button's label, a file, a link, the task a reply belongs to (its
     * name, a dot and its state), nor the header of a code block or table. What else has a button over it, such as a choice, is text.
     */
    private fun ScreenNode.texts(): List<ScreenNode> {
        val copy = buttons(COPY_CODE) + buttons(COPY_TABLE)
        val isClaudes = !isUsers()
        val hasFiles = hasFiles()
        fun walk(n: ScreenNode): List<ScreenNode> {
            if (n.button || hasFiles && n.fileOrLink() != null || isClaudes && n.coveredTexts()?.contains("\u00b7") == true) return emptyList()
            val own = n.takeIf { !it.editable && !it.text.isNullOrBlank() }
            return listOfNotNull(own) + n.children.flatMap(::walk)
        }
        // The header is the text beside the copy button: left of it, level with its middle.
        return walk(this).filterNot { t -> copy.any { t.left < it.left && (it.top + it.bottom) / 2 in t.top..t.bottom } }
    }
}
