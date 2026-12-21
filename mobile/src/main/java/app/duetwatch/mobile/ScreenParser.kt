package app.duetwatch.mobile

/**
 * Finds the messages in a tree of Duet's conversation screen. These are layout rules read off
 * Claude Duet in December 2026, not an API: if Duet changes its screen they can stop matching.
 *
 * The conversation is the scrolling list on a screen that has a message box. Each message is a
 * row with its text nested inside a bubble; date lines are bare text directly in the list. The
 * user's bubbles hug the right edge and Claude's the left.
 */
object ScreenParser {
    fun parse(root: ScreenNode): Screen {
        val none = Screen(emptyList(), atEnd = true)
        val all = root.flatten()
        // Only a conversation has a message box; lists of sessions and settings do not.
        if (all.none { it.editable }) return none
        val list = all.filter { it.scrollable }.maxByOrNull { it.texts().size } ?: return none
        // A list that does not say it can scroll down counts as showing the newest message.
        return Screen(lines(list), atEnd = !list.moreBelow)
    }

    private fun lines(list: ScreenNode): List<ScreenLine> =
        list.children.mapIndexedNotNull { i, row ->
            if (row.text != null) return@mapIndexedNotNull null // a date line
            // A row cut off by the top edge can be missing its first paragraphs, so it waits until
            // it is seen whole. The last row is kept: an answer taller than the screen never is.
            if (row.top <= list.top && i < list.children.lastIndex) return@mapIndexedNotNull null
            val texts = row.texts()
            if (texts.isEmpty()) return@mapIndexedNotNull null
            val leftGap = texts.minOf { it.left } - list.left
            val rightGap = list.right - texts.maxOf { it.right }
            // A lone character next to other text is a marker on the bubble, not part of the message.
            val words = texts.filter { it.text!!.trim().length > 1 }.ifEmpty { texts }
            ScreenLine(words.joinToString("\n") { it.text!!.trim() }, fromUser = leftGap > rightGap)
        }

    private fun ScreenNode.flatten(): List<ScreenNode> = listOf(this) + children.flatMap { it.flatten() }

    private fun ScreenNode.texts(): List<ScreenNode> = flatten().filter { !it.editable && !it.text.isNullOrBlank() }
}
