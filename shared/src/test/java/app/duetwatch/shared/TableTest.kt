package app.duetwatch.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class TableTest {
    private fun parse(line: String) = (parts(line).single() as? Part.Drawn)?.value as Table?

    private fun table(vararg rows: String) = rows.map { it.split(',') }.let { Table(it.first(), it.drop(1)) }

    @Test fun aHeaderAndItsRows() {
        assertEquals(table("City,High,Low", "Atlanta,12,3", "Boston,2,-4"), parse("[[table City; High; Low: Atlanta; 12; 3 | Boston; 2; -4]]"))
    }

    @Test fun aMissingOrEmptyCellIsADash() {
        assertEquals(table("City,High,Low", "Atlanta,–,3", "Boston,2,–"), parse("[[table City; High; Low: Atlanta; ; 3 | Boston; 2]]"))
    }

    // The corner of a comparison is often empty.
    @Test fun onlyTheFirstHeaderMayBeEmpty() {
        assertEquals(table(",Plan A,Plan B", "Price,$5,$8"), parse("[[table ; Plan A; Plan B: Price; $5; $8]]"))
    }

    @Test fun aMalformedTableStaysText() {
        val rows = List(21) { "a; $it" }
        for (body in listOf(
            ": Atlanta; 12", // no header
            " City: Atlanta", // one column
            " a; b; c; d; e; f: 1", // six
            " a; b: 1; 2; 3", // more cells than headers
            " a; : 1; 2",
            " a; b: ${rows.joinToString(" | ")}", // 21 rows
        )) assertEquals(listOf(Part.Prose("[[table$body]]")), parts("[[table$body]]"))
        assertEquals(20, parse("[[table a; b: ${rows.drop(1).joinToString(" | ")}]]")!!.rows.size)
    }

    @Test fun tablesWithTheSameHeaderAreOne() {
        val a = table("City,High", "Atlanta,12", "Boston,2")
        val other = table("Day,Rain", "Mon,yes")
        val b = table("City,High", "Miami,25", "Boston,2")
        // The same line twice counts once, the same row in two lines does not.
        assertEquals(listOf(table("City,High", "Atlanta,12", "Boston,2", "Miami,25", "Boston,2"), other), mergeTables(listOf(a, other, b, a)))
    }

    @Test fun aTableThatWouldGetTooLongIsTwo() {
        fun rows(n: Int, name: String) = Table(listOf("a", "b"), List(n) { listOf(name, "$it") })
        val (first, second, third) = listOf(rows(15, "x"), rows(8, "y"), rows(2, "z"))
        assertEquals(listOf(first, Table(first.headers, second.rows + third.rows)), mergeTables(listOf(first, second, third)))
    }

    @Test fun aRowIsSpokenWithItsHeaders() {
        assertEquals("Row 2 of 2. City, Boston. High, 2. Low, -4.", table("City,High,Low", "Atlanta,12,3", "Boston,2,-4").spoken(1))
        assertEquals("Row 1 of 1. Price. Plan A, $5.", table(",Plan A", "Price,$5").spoken(0))
    }
}
