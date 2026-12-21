package app.duetwatch.mobile

import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenParserTest {
    // Lists start at the top of the screen (0); everything else sits below that unless a test says otherwise.
    private fun node(
        text: String? = null, left: Int = 0, right: Int = 1216, editable: Boolean = false, scrollable: Boolean = false,
        vararg kids: ScreenNode, moreBelow: Boolean = false, top: Int = if (scrollable) 0 else 100,
    ) = ScreenNode(text, left, right, editable, scrollable, kids.toList(), moreBelow, top, bottom = 2200)

    private fun bubble(left: Int, right: Int, vararg texts: ScreenNode, top: Int = 100) =
        node(top = top, kids = arrayOf(node(kids = arrayOf(node(left = left, right = right, kids = texts)))))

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
            lines.lines,
        )
        assertEquals(true, lines.atEnd)
    }

    @Test fun aListThatCanStillScrollDownIsNotAtItsNewestMessage() {
        val list = node(scrollable = true, moreBelow = true, kids = arrayOf(bubble(52, 600, node("An old answer", left = 98, right = 400))))
        assertEquals(Screen(listOf(ScreenLine("An old answer", false)), atEnd = false), ScreenParser.parse(node(kids = arrayOf(list, box))))
    }

    @Test fun aRowCutOffByTheTopEdgeIsSkippedUnlessItIsTheNewest() {
        val cut = bubble(52, 600, node("the end of a long answer", left = 98, right = 400), top = 0)
        val whole = bubble(700, 1184, node("thanks", left = 746, right = 1119))
        assertEquals(listOf(ScreenLine("thanks", true)), ScreenParser.parse(node(kids = arrayOf(node(scrollable = true, kids = arrayOf(cut, whole)), box))).lines)
        // Alone, it is the newest message: an answer taller than the screen.
        assertEquals(listOf(ScreenLine("the end of a long answer", false)), ScreenParser.parse(node(kids = arrayOf(node(scrollable = true, kids = arrayOf(cut)), box))).lines)
    }

    @Test fun aScreenWithoutAMessageBoxIsNotAConversation() {
        val list = node(scrollable = true, kids = arrayOf(bubble(52, 600, node("A session", left = 98, right = 400))))
        assertEquals(emptyList<ScreenLine>(), ScreenParser.parse(node(kids = arrayOf(list))).lines)
    }
}
