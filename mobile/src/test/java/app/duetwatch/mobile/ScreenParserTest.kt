package app.duetwatch.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenParserTest {
    private fun node(text: String? = null, left: Int = 0, right: Int = 1000, editable: Boolean = false, scrollable: Boolean = false, vararg kids: ScreenNode) =
        ScreenNode(text, left, right, editable, scrollable, kids.toList())

    private val box = node("Type a message", editable = true)

    @Test fun readsRowsOfTheConversationAndTellsTheSidesApart() {
        val list = node(scrollable = true, kids = arrayOf(
            node(kids = arrayOf(node("Hello.", left = 40, right = 300), node("How can I help?", left = 40, right = 520))),
            node(kids = arrayOf(node("What time is it?", left = 560, right = 960))),
            node(), // a spacer
        ))
        val lines = ScreenParser.parse(node(kids = arrayOf(node("Session title", left = 100, right = 500), list, box)), width = 1000)
        assertEquals(listOf(ScreenLine("Hello.\nHow can I help?", false), ScreenLine("What time is it?", true)), lines)
    }

    @Test fun aScreenWithoutAMessageBoxIsNotAConversation() {
        val list = node(scrollable = true, kids = arrayOf(node("A session", left = 40, right = 400)))
        assertEquals(emptyList<ScreenLine>(), ScreenParser.parse(node(kids = arrayOf(list)), width = 1000))
    }
}
