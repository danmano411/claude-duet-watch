package app.duetwatch.shared

import kotlin.math.abs
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GraphTest {
    private fun parse(line: String) = (parts(line).single() as? Part.Drawn)?.value as Graph?

    /** "a b, b c": edges between names of one letter or word. */
    private fun edges(text: String) = text.split(", ").map { e -> e.split(' ').let { Edge(it[0], it[1], it.getOrNull(2)) } }

    @Test fun edgesWithAndWithoutALabel() {
        assertEquals(
            Graph(listOf(Edge("Start", "Check logs", null), Edge("Check logs", "Restart", "fails"), Edge("Check logs", "Done", "n > 3 = ok"))),
            parse("[[graph: Start > Check logs | Check logs > Restart = fails | Check logs > Done = n > 3 = ok]]"),
        )
    }

    @Test fun aMalformedGraphStaysText() {
        val star = { n: Int -> List(n) { "a > $it" }.joinToString(" | ") }
        for (body in listOf(
            " Fix: a > b", // a head
            ": a", ": a > ", ": a > b > c", ": a > a", ": a > b | c",
            ": ${star(20)}", // 21 names
        )) assertEquals(listOf(Part.Prose("[[graph$body]]")), parts("[[graph$body]]"))
        assertEquals(20, parse("[[graph: ${star(19)}]]")!!.names.size)
    }

    @Test fun theGraphsOfOneAnswerAreOneUnlessThatIsTooBig() {
        val a = Graph(edges("a b, b c"))
        assertEquals(Graph(edges("a b, b c, c d")), mergeGraphs(listOf(a, Graph(edges("b c, c d"))), tapped = 1))
        val big = Graph(List(19) { Edge("a", "$it", null) })
        assertEquals(big, mergeGraphs(listOf(a, big), tapped = 1))
        assertEquals(a, mergeGraphs(listOf(a, big), tapped = 0))
    }

    private fun layersOf(text: String) = layers(edges(text)).toSortedMap().toString()

    @Test fun aNameIsBelowAllThatLeadToIt() {
        assertEquals("{a=0, b=1}", layersOf("a b"))
        assertEquals("{a=0, b=1, c=2}", layersOf("b c, a b"))
        assertEquals("{a=0, b=1, c=1, d=2}", layersOf("a b, a c, b d, c d"))
        assertEquals("{a=0, b=1, c=2, d=3}", layersOf("a d, a b, b c, c d")) // the longest way counts
        assertEquals("{a=0, b=1, c=0, d=1}", layersOf("a b, c d"))
    }

    @Test fun anEdgeThatClosesACycleDoesNotCount() {
        assertEquals("{a=0, b=1, c=2}", layersOf("a b, b c, c a")) // no root: from the first one named
        assertEquals("{a=0, b=1, c=2, d=3}", layersOf("b c, c b, c d, a b")) // from the root, wherever it is named
        assertEquals("{a=0, b=1}", layersOf("a b, b a"))
    }

    private fun layoutOf(edges: List<Edge>) = layout(edges, gapX = 10f, gapY = 5f) { text, _ -> 10f * text.length to 20f }

    @Test fun childrenStandSideBySideUnderTheirParent() {
        val g = layoutOf(edges("a b, a c yes"))
        val (a, b, c) = listOf("a", "b", "c").map { g.boxes.getValue(it) }
        assertTrue(b.x < c.x && b.y == c.y && a.y < b.y)
        assertEquals(a.x, (b.x + c.x) / 2, 10f)
        val label = g.routes.last().label!!
        assertEquals("yes", label.text)
        assertTrue(label.top > a.bottom && label.bottom < c.top)
    }

    @Test fun twoEdgesBetweenTheSameTwoAreDrawnApartUnlessTheyPointTheSameWay() {
        val back = layoutOf(edges("a b go, b a stop"))
        assertEquals(listOf("a", "b"), back.routes.map { it.spots.first().text })
        assertTrue(back.routes[0].spots[1].x != back.routes[1].spots[1].x)
        assertEquals(listOf("go, on"), layoutOf(edges("a b go, a b on")).routes.map { it.label!!.text })
    }

    // Whatever the graph, nothing lies on anything else: a line keeps to a spot of its own in every row it passes.
    @Test fun nothingOverlaps() {
        val random = Random(1)
        repeat(300) {
            val names = List(random.nextInt(2, 20)) { "n$it" }
            val edges = List(random.nextInt(1, 30)) { Edge(names.random(random), names.random(random), "label".takeIf { random.nextBoolean() }) }
                .filter { it.from != it.to }.ifEmpty { return@repeat }
            val g = layoutOf(edges)
            val spots = (g.boxes.values + g.routes.flatMap { it.spots }).distinct()
            for ((y, row) in spots.groupBy { it.y }) {
                for ((l, r) in row.sortedBy { it.x }.zipWithNext()) assertTrue("$y", l.x + l.width / 2 < r.x - r.width / 2)
                assertTrue(row.all { it.x - it.width / 2 > -0.01f && it.x + it.width / 2 < g.width + 0.01f && it.top >= 0 && it.bottom <= g.height })
            }
            val rows = spots.groupBy { it.y }.toSortedMap().values.toList()
            for ((above, below) in rows.zipWithNext()) assertTrue(above.maxOf { it.bottom } < below.minOf { it.top })
            for ((p, q) in g.routes.flatMap { it.spots.zipWithNext() }) {
                assertEquals(1, abs(rows.indexOfFirst { p in it } - rows.indexOfFirst { q in it }))
            }
        }
    }

    @Test fun aGraphIsSpokenAsItsEdges() {
        assertEquals("Start to Check logs. Check logs to Restart, fails.", parse("[[graph: Start > Check logs | Check logs > Restart = fails]]")!!.spoken())
    }
}
