package app.duetwatch.shared

/** What a row has where its cell is missing or empty. */
const val NO_CELL = "–"

/** Every row has a cell for each header. Only the first header can be empty, as the corner of a comparison is. */
data class Table(val headers: List<String>, val rows: List<List<String>>)

private const val MAX_ROWS = 20

/** `[[table City; High; Low: Atlanta; 12; 3 | Boston; 2; -4]]`, 2 to 5 columns. */
fun parseTable(b: Block): Table? {
    val headers = cells(b.head)
    val rows = b.items.map(::cells)
    if (headers.size !in 2..5 || headers.drop(1).any { it.isEmpty() }) return null
    if (rows.size > MAX_ROWS || rows.any { it.size > headers.size }) return null
    return Table(headers, rows.map { row -> headers.indices.map { i -> row.getOrNull(i).orEmpty().ifEmpty { NO_CELL } } })
}

private fun cells(text: String) = text.split(';').map { it.trim() }

/** Tables with the same header are one, a long table coming as several blocks, as long as it has room. A repeated block counts once. */
fun mergeTables(tables: List<Table>): List<Table> = tables.distinct().fold(emptyList()) { all, t ->
    val before = all.lastOrNull { it.headers == t.headers }?.takeIf { it.rows.size + t.rows.size <= MAX_ROWS }
    if (before == null) all + t else all.map { if (it === before) Table(t.headers, it.rows + t.rows) else it }
}

/** Row [i] for TalkBack: "Row 2 of 6. City, Boston. High, 2. Low, -4." */
fun Table.spoken(i: Int) = "Row ${i + 1} of ${rows.size}. " +
    headers.zip(rows[i]) { header, cell -> if (header.isEmpty()) cell else "$header, $cell" }.joinToString(". ", postfix = ".")
