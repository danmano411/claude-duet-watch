package app.duetwatch.shared

/** What a scene is painted with. The watch picks the shade of each, so all can be seen on black. */
enum class Hue { WHITE, GRAY, BLACK, RED, ORANGE, YELLOW, GREEN, TEAL, BLUE, PURPLE, PINK, BROWN }

enum class Shape { BOX, BALL, RING, LINE }

/** x to the right, y away from you (up, in a flat scene), z up. */
data class Point(val x: Float, val y: Float, val z: Float = 0f)

/** [points]: the low and the high corner of a box, the middle of a ball or a ring, or the bends of a line. No [width]: as thin as can be seen. */
data class Node(
    val shape: Shape,
    val points: List<Point>,
    val radius: Float = 0f,
    val hue: Hue = Hue.WHITE,
    val hollow: Boolean = false,
    val width: Float? = null,
    val label: String? = null,
)

/** Cells side by side, the same in each of [layers]. */
data class Bar(val columns: IntRange, val y: Int, val layers: IntRange, val hue: Hue) {
    val size get() = columns.count() * layers.count()
}

data class Grid(val width: Int, val height: Int, val depth: Int?)

/** One block of a scene: shapes, or the rows of a [grid], and which [part] [of] how many it is, if it says so. */
data class SceneLine(
    val is3d: Boolean,
    val nodes: List<Node> = emptyList(),
    val grid: Grid? = null,
    val bars: List<Bar> = emptyList(),
    val part: Int? = null,
    val of: Int? = null,
) {
    val label get() = name(is3d, grid, nodes.size) + if (of == null) "" else ", part $part of $of"
}

// The watch turns all of this at the speed of a finger, so a scene has to end somewhere.
const val MAX_SHAPES = 200 // each stretch of a line is one
const val MAX_CELLS = 4096
const val MAX_SIDE = 32
private const val MAX_WIDTH = 10f

private val SHAPES = mapOf(
    "box" to Shape.BOX, "cube" to Shape.BOX, "rect" to Shape.BOX,
    "sphere" to Shape.BALL, "ball" to Shape.BALL, "dot" to Shape.BALL, "circle" to Shape.BALL,
    "ring" to Shape.RING, "line" to Shape.LINE,
)
private val HUES = Hue.entries.associateBy { it.name.lowercase() } + mapOf("grey" to Hue.GRAY, "cyan" to Hue.TEAL, "violet" to Hue.PURPLE)

private val SPACES = Regex("""\s+""")
private val BETWEEN_NUMBERS = Regex(""" ?(->|[,>]) ?""")
private val BEFORE_NUMBER = Regex("""\b(r|w|z|row)[ =](?=[-.\d])""")
private val NUMBER = Regex("""[-+]?(?:\d{1,3}(?:\.\d{0,6})?|\.\d{1,6})""") // no further than 999, and no NaN
private val PART = Regex("""(\d{1,2})/(\d{1,2})""")
private val GRID = Regex("""(\d{1,2})x(\d{1,2})(?:x(\d{1,2}))?""")
private val LAYERS = Regex("""z(\d{1,2})(?:-(\d{1,2}))?""")
private val ROW = Regex("""row(\d{1,2})""")
private val PAINT = Regex("""(?:([^\d.])=)?([A-Za-z]+)""")
private val RUN = Regex("""(\d{0,2})(\D)""")

/** The words of [text] in any order. Each is taken once by what can read it; one left over is one nobody understood. */
private class Words(text: String) {
    // The spaces and signs that make no difference to what is meant.
    val left = text.replace(SPACES, " ").replace('×', 'x').replace('−', '-').replace("(", "").replace(")", "")
        .replace(BETWEEN_NUMBERS) { it.groupValues[1].takeLast(1) }.replace(BEFORE_NUMBER, "$1")
        .split(' ').filterTo(mutableListOf()) { it.isNotEmpty() }

    fun <T : Any> take(read: (String) -> T?): T? {
        left.forEachIndexed { i, word -> read(word)?.let { left.removeAt(i); return it } }
        return null
    }

    fun take(word: String) = left.remove(word)
}

private fun number(text: String) = if (NUMBER.matches(text)) text.toFloat() else null

/** "r0.5" */
private fun measure(letter: Char) = { word: String -> if (word[0] == letter) number(word.drop(1))?.takeIf { it > 0 } else null }

private fun <T, R : Any> List<T>.allOrNull(read: (T) -> R?): List<R>? = map { read(it) ?: return null }

/** "0,0>3,1": each point as its numbers, two or three. */
private fun points(word: String) = word.split('>').allOrNull { p -> p.split(',').allOrNull(::number)?.takeIf { it.size in 2..3 } }
    ?.takeIf { all -> all.all { it.size == all[0].size } }

private fun part(word: String) = PART.matchEntire(word)?.destructured?.let { (n, of) -> n.toInt() to of.toInt() }?.takeIf { (n, of) -> n in 1..of }

/** `[[space 3d: box 0,0,0 2x1x1 blue | sphere 3,1,0 r0.5 hollow red | line 0,0,0>3,1,0 w0.1 = axis]]` */
fun parseSpace(b: Block): SceneLine? {
    val head = Words(b.head.lowercase())
    val part = head.take(::part)
    val named = head.take { w -> w.takeIf { it == "2d" || it == "3d" } }
    if (head.left.isNotEmpty()) return null
    val (nodes, dimensions) = b.items.allOrNull(::node)?.unzip() ?: return null
    val is3d = dimensions[0] == 3
    if (dimensions.distinct().size > 1 || (named != null && is3d != (named == "3d"))) return null
    return SceneLine(is3d, nodes, part = part?.first, of = part?.second).takeIf { it.shapes <= MAX_SHAPES }
}

private val SceneLine.shapes get() = nodes.sumOf { if (it.shape == Shape.LINE) it.points.size - 1 else 1 }
private val SceneLine.cells get() = bars.sumOf { it.size }

/** The shape of one item, and whether it is given in two or three dimensions. */
private fun node(item: String): Pair<Node, Int>? {
    val words = Words(item.substringBefore(" = ").lowercase())
    val label = item.substringAfter(" = ", "").trim().ifEmpty { null }
    val shape = words.take { SHAPES[it] } ?: return null
    val points = words.take(::points) ?: return null
    val sides = words.take { w -> w.split('x').allOrNull { n -> number(n)?.takeIf { it >= 0 } } }
    val radius = words.take(measure('r'))
    val width = words.take(measure('w'))
    val hollow = words.take("hollow")
    val hue = words.take { HUES[it] } ?: Hue.WHITE
    if (words.left.isNotEmpty() || (width ?: 0f) > MAX_WIDTH) return null

    val dimensions = points[0].size
    val placed = when (shape) {
        Shape.BOX -> corners(points, sides).takeIf { radius == null }
        Shape.LINE -> points.takeIf { p -> p.size > 1 && p.zipWithNext().none { (a, b) -> a == b } && sides == null && radius == null && !hollow }
        else -> points.takeIf { it.size == 1 && sides == null }
    } ?: return null
    val round = shape == Shape.BALL || shape == Shape.RING
    return Node(shape, placed.map { Point(it[0], it[1], it.getOrElse(2) { 0f }) }, if (round) radius ?: 0.5f else 0f, hue, hollow, width, label) to dimensions
}

/** The low and the high corner of a box, from its middle and [sides] (1 each if left out, one number for all) or from two corners. */
private fun corners(points: List<List<Float>>, sides: List<Float>?): List<List<Float>>? {
    val dimensions = points[0].size
    val (a, b) = when {
        points.size == 2 && sides == null -> points
        points.size != 1 -> return null
        else -> {
            val all = (sides ?: listOf(1f)).let { if (it.size == 1) List(dimensions) { _ -> it[0] } else it }
            if (all.size != dimensions) return null
            listOf(-0.5f, 0.5f).map { end -> points[0].zip(all) { middle, side -> middle + side * end } }
        }
    }
    if (a.zip(b).count { (p, q) -> p != q } < 2) return null // a floor may be flat, but then it has two sides
    return listOf(a.zip(b, ::minOf), a.zip(b, ::maxOf))
}

/** `[[pixels 8x8 red: .2#2.2# | 8# | 8# | 1.6# | 2.4# | 3.2#]]` */
fun parsePixels(b: Block) = parseGrid(b, is3d = false)

/** `[[voxels 8x8 z0-2 brown: . | . | . | 3.2# | 3.2#]]` */
fun parseVoxels(b: Block) = parseGrid(b, is3d = true)

private fun parseGrid(b: Block, is3d: Boolean): SceneLine? {
    val head = Words(b.head)
    val part = head.take(::part)
    head.take(if (is3d) "3d" else "2d")
    val grid = head.take { word -> GRID.matchEntire(word)?.destructured?.let { (w, h, d) -> Grid(w.toInt(), h.toInt(), d.toIntOrNull()) } } ?: return null
    val (width, height, depth) = grid
    if (listOfNotNull(width, height, depth).any { it !in 1..MAX_SIDE } || (depth != null && !is3d)) return null
    val bars = mutableListOf<Bar>()
    var layers = 0..0
    var row = 1
    /** Takes out of [words] where the next row goes: "z3", which begins a layer at its top, and "row9". */
    fun move(words: Words) {
        if (is3d) words.take { LAYERS.matchEntire(it) }?.destructured?.let { (from, to) ->
            layers = from.toInt()..to.ifEmpty { from }.toInt()
            row = 1
        }
        words.take { ROW.matchEntire(it) }?.let { row = it.groupValues[1].toInt() }
    }
    move(head)
    val paints = head.left.allOrNull { PAINT.matchEntire(it) }?.map { m -> m.groupValues[1].ifEmpty { "#" } to (HUES[m.groupValues[2].lowercase()] ?: return null) }
        ?: return null
    val hues = paints.toMap().ifEmpty { mapOf("#" to Hue.WHITE) }
    if (paints.size > hues.size) return null // two colors for one sign

    for (item in b.items) {
        val words = Words(item)
        move(words)
        if (words.left.isEmpty()) continue
        if (row !in 1..height || layers.isEmpty() || layers.last >= (depth ?: MAX_SIDE)) return null
        bars += bars(words.left.joinToString(""), hues, width, height - row, layers) ?: return null
        row++
    }
    val line = SceneLine(is3d, grid = grid, bars = bars, part = part?.first, of = part?.second)
    return line.takeIf { it.cells in 1..MAX_CELLS }
}

/** One row, "2.4#2.": how many of a sign, then the sign. A dot is an empty cell, and those at the end can be left out. */
private fun bars(row: String, hues: Map<String, Hue>, width: Int, y: Int, layers: IntRange): List<Bar>? {
    val runs = RUN.findAll(row).toList()
    if (runs.sumOf { it.value.length } < row.length) return null // a number with no sign after it
    var x = 0
    return buildList {
        for (run in runs) {
            val (count, sign) = run.destructured
            val from = x
            x += count.ifEmpty { "1" }.toInt()
            if (sign == "." || x == from) continue
            if (x > width) return null
            add(Bar(from until x, y, layers, hues[sign] ?: return null))
        }
    }
}

/** What one screen draws: lines of one answer that agree. */
data class Scene(val lines: List<SceneLine>) {
    val is3d get() = lines[0].is3d
    val nodes = lines.flatMap { it.nodes }
    val bars = lines.flatMap { it.bars }
    val grid = lines.mapNotNull { it.grid }.let { all -> all.firstOrNull()?.copy(depth = all.mapNotNull { it.depth }.maxOrNull()) }

    /** "2 of 4 parts" if some have not come; null if all have, or no line says how many there are. */
    val missing: String?
        get() {
            val of = lines.firstNotNullOfOrNull { it.of } ?: return null
            val here = lines.count { it.part != null }
            return if (here == of) null else "$here of $of parts"
        }
}

/**
 * The scene that holds the line [tapped]. The lines of an answer are one scene as long as they agree:
 * all flat or all 3D, grids of one size, one count of parts and no part twice, no cell filled twice
 * unless they are numbered parts, within the caps. A line that does not agree begins another scene.
 * One that came twice counts once, unless it is the first of another numbered scene.
 */
fun mergeScenes(lines: List<SceneLine>, tapped: Int): Scene {
    val scenes = mutableListOf<MutableList<SceneLine>>()
    lateinit var found: List<SceneLine>
    lines.forEachIndexed { i, line ->
        val scene = scenes.lastOrNull { line in it && !Scene(it).isWhole } ?: scenes.lastOrNull { all ->
            (all + line).let { t -> t.sumOf { it.shapes } <= MAX_SHAPES && t.sumOf { it.cells } <= MAX_CELLS } && all.all { it.agrees(line) }
        } ?: mutableListOf<SceneLine>().also { scenes += it }
        if (line !in scene) scene += line
        if (i == tapped) found = scene
    }
    return Scene(scenes.first { it.containsAll(found) }) // one that only repeats parts of another is that other
}

private val Scene.isWhole get() = missing == null && lines.any { it.of != null }

private fun SceneLine.agrees(other: SceneLine) = is3d == other.is3d &&
    (grid == null || other.grid == null || (grid.width == other.grid.width && grid.height == other.grid.height)) &&
    (if (of != null && other.of != null) of == other.of && part != other.part else !overlaps(other))

private fun SceneLine.overlaps(other: SceneLine) = bars.any { a ->
    other.bars.any { b -> a.y == b.y && a.columns.first <= b.columns.last && b.columns.first <= a.columns.last && a.layers.first <= b.layers.last && b.layers.first <= a.layers.last }
}

private fun name(is3d: Boolean, grid: Grid?, shapes: Int) = when {
    grid != null -> listOfNotNull(grid.width, grid.height, grid.depth).joinToString(" by ") + if (is3d) " voxel drawing" else " pixel drawing"
    else -> (if (is3d) "3D scene, " else "2D scene, ") + if (shapes == 1) "1 shape" else "$shapes shapes"
}

/** For TalkBack: "2D scene, 3 shapes. Incomplete, 2 of 4 parts. White, blue. Kitchen. Bath." */
fun Scene.spoken(): String {
    val hues = (nodes.map { it.hue } + bars.map { it.hue }).distinct().joinToString { it.name.lowercase() }.replaceFirstChar { it.uppercase() }
    return (listOfNotNull(name(is3d, grid, nodes.size), missing?.let { "Incomplete, $it" }, hues) + nodes.mapNotNull { it.label }).joinToString(". ", postfix = ".")
}
