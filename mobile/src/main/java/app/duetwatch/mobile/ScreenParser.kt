package app.duetwatch.mobile

/**
 * Finds the messages in a tree of Duet's conversation screen. These are layout rules read off
 * Claude Duet in December 2026, not an API: if Duet changes its screen they can stop matching.
 *
 * The conversation is the list on a screen that has a message box. Each message is a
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

    private fun lines(list: ScreenNode): List<ScreenLine> {
        // Top to bottom, whichever way round the list hands over its rows. Bare text directly in
        // the list is a date line, and a row without text is a spacer.
        val rows = list.children.sortedBy { it.top }.filter { it.text == null && it.texts().isNotEmpty() }
        return rows.mapIndexedNotNull { i, row ->
            // With more to see above, the row at the top edge is cut off and its first paragraphs
            // are not in the tree. Mid-list it waits until it is seen whole. As the newest row it
            // is an answer taller than the screen: passed on marked, to continue a line already read.
            val cut = list.moreAbove && row.top <= list.top
            if (cut && i < rows.lastIndex) return@mapIndexedNotNull null
            val texts = row.texts()
            val leftGap = texts.minOf { it.left } - list.left
            val rightGap = list.right - texts.maxOf { it.right }
            // A lone character next to other text is a marker on the bubble, not part of the message.
            val words = texts.filter { it.text!!.trim().length > 1 }.ifEmpty { texts }
            val text = words.joinToString("\n") { it.text!!.trim() }
            val fromUser = leftGap > rightGap
            ScreenLine(if (fromUser) WatchInstructions.unmarked(text) else text, fromUser, cutTop = cut)
        }
    }

    private fun ScreenNode.flatten(): List<ScreenNode> = listOf(this) + children.flatMap { it.flatten() }

    private fun ScreenNode.texts(): List<ScreenNode> = flatten().filter { !it.editable && !it.text.isNullOrBlank() }
}
