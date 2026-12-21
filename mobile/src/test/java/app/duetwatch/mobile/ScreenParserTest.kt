package app.duetwatch.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenParserTest {
    private fun node(text: String? = null, left: Int = 0, right: Int = 1216, editable: Boolean = false, scrollable: Boolean = false, vararg kids: ScreenNode) =
        ScreenNode(text, left, right, editable, scrollable, kids.toList())

    private fun bubble(left: Int, right: Int, vararg texts: ScreenNode) =
        node(kids = arrayOf(node(kids = arrayOf(node(left = left, right = right, kids = texts)))))

    private val box = node(editable = true, left = 247, right = 852)

    // Positions as measured on a 1216 px wide phone.
    @Test fun readsBubblesSkipsDateLinesAndTellsTheSidesApart() {
        val list = node(scrollable = true, kids = arrayOf(
            node("Today 1:08 PM", left = 506, right = 710),
            bubble(543, 1184, node("What time is it?", left = 589, right = 1119)),
            bubble(52, 1110, node("It is three.", left = 98, right = 400), node("Anything else?", left = 98, right = 1064)),
            node(left = 52, right = 1164), // a divider
            bubble(780, 1184, node("Thanks a lot", left = 826, right = 1119), node("!", left = 1049, right = 1093)),
        ))
        val lines = ScreenParser.parse(node(kids = arrayOf(node("Session title", left = 100, right = 500), list, box)))
        assertEquals(
            listOf(ScreenLine("What time is it?", true), ScreenLine("It is three.\nAnything else?", false), ScreenLine("Thanks a lot", true)),
            lines,
        )
    }

    @Test fun aScreenWithoutAMessageBoxIsNotAConversation() {
        val list = node(scrollable = true, kids = arrayOf(bubble(52, 600, node("A session", left = 98, right = 400))))
        assertEquals(emptyList<ScreenLine>(), ScreenParser.parse(node(kids = arrayOf(list))))
    }
}
