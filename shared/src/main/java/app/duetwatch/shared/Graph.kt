package app.duetwatch.shared

data class Edge(val from: String, val to: String, val label: String?)

data class Graph(val edges: List<Edge>) {
    val names get() = edges.flatMap { listOf(it.from, it.to) }.distinct()
}

private const val MAX_NAMES = 20

/** `[[graph: Start > Check logs | Check logs > Restart = fails]]` */
fun parseGraph(b: Block): Graph? {
    if (b.head.isNotEmpty()) return null
    return Graph(b.items.map { edge(it) ?: return null }).takeIf { it.names.size <= MAX_NAMES }
}

private val EDGE = Regex("""(.+?) > (.+?)(?: = (.+))?""")

private fun edge(item: String): Edge? {
    val (from, to, label) = EDGE.matchEntire(item)?.groupValues?.drop(1)?.map { it.trim() } ?: return null
    return if (" > " in to || from == to) null else Edge(from, to, label.ifEmpty { null })
}

/** The graphs of a turn are one, a long one coming as several blocks; if that has too many names, the one tapped alone. */
fun mergeGraphs(graphs: List<Graph>, tapped: Int): Graph =
    Graph(graphs.flatMap { it.edges }.distinct()).takeIf { it.names.size <= MAX_NAMES } ?: graphs[tapped]

/** For TalkBack: "Start to Check logs. Check logs to Restart, fails." */
fun Graph.spoken() = edges.joinToString(" ") { e -> "${e.from} to ${e.to}" + e.label?.let { ", $it" }.orEmpty() + "." }

/**
 * The layer of each name: the longest way to it from a root. An edge that closes a cycle does not
 * count, so it is one that leads up. What a name leads to comes in the order of [edges].
 */
fun layers(edges: List<Edge>): Map<String, Int> {
    val names = Graph(edges).names
    val next = names.associateWith { n -> edges.filter { it.from == n }.map { it.to } }.toMutableMap()
    val open = HashSet<String>()
    val order = LinkedHashSet<String>() // each name after those it leads to
    fun visit(name: String) {
        if (name in order || name in open) return
        open += name
        next[name] = next.getValue(name) - open // what is left closes no cycle
        next.getValue(name).asReversed().forEach(::visit)
        open -= name
        order += name
    }
    val roots = names.filter { n -> edges.none { it.to == n } }
    (roots.asReversed() + names).forEach(::visit)
    val layers = order.toList().asReversed().associateWithTo(LinkedHashMap()) { 0 }
    for (n in layers.keys) for (m in next.getValue(n)) layers[m] = maxOf(layers.getValue(m), layers.getValue(n) + 1)
    return layers
}

/** A box, a label, or a bend of a line, by its middle. All spots of a row are as high as the row. */
class Spot internal constructor(val text: String?, val width: Float, height: Float) {
    var height = height
        internal set
    var x = 0f
        internal set
    var y = 0f
        internal set
    val top get() = y - height / 2
    val bottom get() = y + height / 2
}

/** The line of an edge, from box to box over a spot in each row between. [label] is one of them. */
data class Route(val spots: List<Spot>, val label: Spot?)

data class GraphLayout(val boxes: Map<String, Spot>, val routes: List<Route>, val width: Float, val height: Float)

private const val SWEEPS = 8 // ponytail: boxes settle well before, but lines may still cross

/**
 * Places a graph from the top down: a row for each layer, and one between two layers for the labels.
 * A line has a spot of its own in every row it passes, so it never lies on a box or a label. [size] is
 * the width and height of a text, on a line or in a box; [gapX] and [gapY] are what stays free between.
 */
fun layout(edges: List<Edge>, gapX: Float, gapY: Float, size: (text: String, onLine: Boolean) -> Pair<Float, Float>): GraphLayout {
    val layers = layers(edges)
    val rows = List(layers.values.max() * 2 + 1) { mutableListOf<Spot>() }
    fun spot(row: Int, text: String?, onLine: Boolean): Spot {
        val (width, height) = text?.let { size(it, onLine) } ?: (0f to 0f)
        return Spot(text, width, height).also { rows[row] += it }
    }
    val boxes = layers.mapValues { (name, layer) -> spot(layer * 2, name, onLine = false) }
    // Edges between the same two, the same way, are one line with both labels.
    val routes = edges.groupBy({ it.from to it.to }, { it.label }).map { (ends, labels) ->
        val (from, to) = ends.toList().map { layers.getValue(it) * 2 }
        val text = labels.filterNotNull().distinct().joinToString().ifEmpty { null }
        val between = (if (from < to) from + 1 until to else from - 1 downTo to + 1).mapIndexed { i, row -> spot(row, text.takeIf { i == 0 }, onLine = true) }
        Route(listOf(boxes.getValue(ends.first)) + between + boxes.getValue(ends.second), between.first().takeIf { text != null })
    }

    val links = routes.flatMap { it.spots.zipWithNext() }.flatMap { (a, b) -> listOf(a to b, b to a) }.groupBy({ it.first }, { it.second })
    // Each spot goes under or over the middle of its neighbours in the row [beside]. Those that would
    // overlap stand side by side round the middle of where they want to be; the others stay straight.
    fun place(row: MutableList<Spot>, beside: List<Spot>) {
        val want = row.associateWith { s -> links.getValue(s).filter { it in beside }.ifEmpty { listOf(s) }.map { it.x }.average().toFloat() }
        row.sortBy { want.getValue(it) }
        val offsets = row.runningFold(0f) { left, s -> left + s.width + gapX }.zip(row) { left, s -> left + s.width / 2 }
        val groups = ArrayList<List<Float>>() // where each would have the row begin
        row.forEachIndexed { i, s ->
            groups += listOf(want.getValue(s) - offsets[i])
            while (groups.size > 1 && groups[groups.lastIndex - 1].average() > groups.last().average()) {
                val last = groups.removeAt(groups.lastIndex)
                groups[groups.lastIndex] += last
            }
        }
        val begins = groups.flatMap { g -> List(g.size) { g.average().toFloat() } }
        row.forEachIndexed { i, s -> s.x = begins[i] + offsets[i] }
    }
    place(rows[0], emptyList())
    repeat(SWEEPS) {
        for (i in 1..rows.lastIndex) place(rows[i], rows[i - 1])
        for (i in rows.lastIndex - 1 downTo 0) place(rows[i], rows[i + 1])
    }

    val left = rows.flatten().minOf { it.x - it.width / 2 }
    var top = 0f
    for (row in rows) {
        val height = row.maxOf { it.height }
        for (s in row) {
            s.x -= left
            s.y = top + height / 2
            s.height = height
        }
        top += height + gapY
    }
    return GraphLayout(boxes, routes, rows.flatten().maxOf { it.x + it.width / 2 }, top - gapY)
}
