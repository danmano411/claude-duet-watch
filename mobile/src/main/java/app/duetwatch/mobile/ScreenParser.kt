package app.duetwatch.mobile

/**
 * Finds the messages in a tree of Duet's conversation screen. These are layout rules, not an API:
 * if Duet changes its screen they can stop matching, and then nothing is added.
 */
object ScreenParser {
    private const val SIDE_MARGIN_FRACTION = 12 // a bubble counts as the user's when it sits this much (1/12 of the width) further right

    fun parse(root: ScreenNode, width: Int): List<ScreenLine> {
        val all = root.flatten()
        // Only a conversation has a message box; lists of sessions and settings do not.
        if (all.none { it.editable }) return emptyList()
        val list = all.filter { it.scrollable }.maxByOrNull { it.texts().size } ?: return emptyList()
        return list.children.mapNotNull { row ->
            val texts = row.texts()
            if (texts.isEmpty()) return@mapNotNull null
            val leftGap = texts.minOf { it.left } - list.left
            val rightGap = list.right - texts.maxOf { it.right }
            ScreenLine(texts.joinToString("\n") { it.text!!.trim() }, fromUser = leftGap > rightGap + width / SIDE_MARGIN_FRACTION)
        }
    }

    private fun ScreenNode.flatten(): List<ScreenNode> = listOf(this) + children.flatMap { it.flatten() }

    private fun ScreenNode.texts(): List<ScreenNode> = flatten().filter { !it.editable && !it.text.isNullOrBlank() }
}
