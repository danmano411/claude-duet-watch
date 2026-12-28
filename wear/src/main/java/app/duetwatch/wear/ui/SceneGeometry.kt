package app.duetwatch.wear.ui

import app.duetwatch.shared.MAX_SIDE
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.Shape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal operator fun Point.plus(p: Point) = Point(x + p.x, y + p.y, z + p.z)
internal operator fun Point.minus(p: Point) = Point(x - p.x, y - p.y, z - p.z)
internal operator fun Point.times(by: Float) = Point(x * by, y * by, z * by)
private infix fun Point.dot(p: Point) = x * p.x + y * p.y + z * p.z
private val Point.length get() = sqrt(this dot this)
private fun Point.at(axis: Int) = when (axis) { 0 -> x; 1 -> y; else -> z }

/** The corners of what lies between two opposite ones: four of them, twice, if it is flat. */
private fun corners(low: Point, high: Point) = List(8) { Point(if (it and 1 == 0) low.x else high.x, if (it and 2 == 0) low.y else high.y, if (it and 4 == 0) low.z else high.z) }

private const val LINE_SLOPE = 1.5f // across to up, at the ends of a line along the edge

/** The middle of a scene and how far anything in it is from there, from whatever side. */
internal class Extent(scene: Scene) {
    private val tips: List<Pair<Point, Float>> = scene.nodes.flatMap { n ->
        if (n.shape == Shape.BOX) corners(n.points[0], n.points[1]).map { it to 0f } else n.points.map { it to n.radius + (n.width ?: 0f) / 2 }
    } + scene.bars.flatMap { b ->
        val (bottom, top) = if (scene.is3d) b.layers.first.toFloat() to b.layers.last + 1f else 0f to 0f
        corners(Point(b.columns.first.toFloat(), b.y.toFloat(), bottom), Point(b.columns.last + 1f, b.y + 1f, top)).map { it to 0f }
    }
    val low = Point(tips.minOf { (p, r) -> p.x - r }, tips.minOf { (p, r) -> p.y - r }, tips.minOf { (p, r) -> if (scene.is3d) p.z - r else 0f })
    val high = Point(tips.maxOf { (p, r) -> p.x + r }, tips.maxOf { (p, r) -> p.y + r }, tips.maxOf { (p, r) -> if (scene.is3d) p.z + r else 0f })
    val middle = (low + high) * 0.5f
    val reach = tips.maxOf { (p, r) -> (p - middle).length + r }

    /** The scale at which all of it is within [round] of the middle of the screen, seen from [eye], and within [ends] where lines run along the top and the bottom edge. */
    fun fit(eye: Eye, round: Float, ends: Float) = tips.minOf { (p, r) ->
        val across = abs(eye.across(p - middle))
        val above = abs(eye.above(p - middle))
        (if (across - r < (above + r) * LINE_SLOPE) ends else round) / (hypot(across, above) + r)
    }
}

/** The hue of each filled cell of a scene. Where two lines fill one cell, the later has it. */
internal class Cells(scene: Scene) {
    private val hues = ByteArray(MAX_SIDE * MAX_SIDE * MAX_SIDE)
    val layers = scene.bars.minOf { it.layers.first }..scene.bars.maxOf { it.layers.last }

    init {
        for (b in scene.bars) for (z in b.layers) for (x in b.columns) hues[at(x, b.y, z)] = (b.hue.ordinal + 1).toByte()
    }

    private fun at(x: Int, y: Int, z: Int) = (z * MAX_SIDE + y) * MAX_SIDE + x
    operator fun get(x: Int, y: Int, z: Int) = if (x in 0 until MAX_SIDE && y in 0 until MAX_SIDE && z in 0 until MAX_SIDE) hues[at(x, y, z)] - 1 else -1

    inline fun forEach(upTo: Int = layers.last, with: (x: Int, y: Int, z: Int, hue: Int) -> Unit) {
        for (z in layers.first..upTo) for (y in 0 until MAX_SIDE) for (x in 0 until MAX_SIDE) get(x, y, z).let { if (it >= 0) with(x, y, z, it) }
    }
}

/** Where a scene is seen from, far away: what is [right], [up] and [near] on the screen, as directions in the scene. */
internal class Eye(yaw: Float, pitch: Float) {
    val right = Point(cos(yaw), -sin(yaw), 0f)
    val up = Point(sin(yaw) * sin(pitch), cos(yaw) * sin(pitch), cos(pitch))
    val near = Point(-sin(yaw) * cos(pitch), -cos(yaw) * cos(pitch), sin(pitch))

    /** Which three sides of anything square can be seen: 1, 2 and 4 for those towards higher x, y and z. What hides what depends on nothing else. */
    val octant = (if (near.x >= 0) 1 else 0) + (if (near.y >= 0) 2 else 0) + if (near.z >= 0) 4 else 0

    fun nearness(p: Point) = near dot p
    fun across(p: Point) = right dot p
    fun above(p: Point) = up dot p
}

private fun sign(octant: Int, axis: Int) = if (octant shr axis and 1 == 1) 1 else -1

/** One thing to paint: a filled box between two corners, a ball, or a stretch of a line from [a] to [b], [isStart] and [isEnd] if there is no more of the line there. */
internal class Piece(val node: Node, val a: Point, val b: Point, val isStart: Boolean = false, val isEnd: Boolean = false) {
    val isBox = node.shape == Shape.BOX && !node.hollow
    val isBall = node.shape == Shape.BALL
    val middle = (a + b) * 0.5f
    private val low = FloatArray(3) { minOf(a.at(it), b.at(it)) - if (isBall) node.radius else 0f }
    private val high = FloatArray(3) { maxOf(a.at(it), b.at(it)) + if (isBall) node.radius else 0f }

    /** Whether this can hide some of [other] from [octant], and cannot be hidden by it: it is nearer along each axis on which they are apart. */
    fun hides(other: Piece, octant: Int): Boolean {
        var nearer = false
        for (axis in 0..2) {
            val above = low[axis] >= other.high[axis] - TOUCHING
            val below = high[axis] <= other.low[axis] + TOUCHING
            if (above == below) continue
            if (above != (sign(octant, axis) > 0)) return false
            nearer = true
        }
        return nearer
    }
}

private const val TOUCHING = 1e-4f
private const val RING_LEGS = 48
private const val MAX_RING_LEGS = 1200 // of all rings
private const val MAX_STRETCHES = 800 // of all lines, more or less
private const val STRETCHES_PER_REACH = 8f
private const val MAX_PIECES = 4000 // of lines

internal val Node.isSolid get() = !hollow && (shape == Shape.BOX || shape == Shape.BALL)

/** Whether one of [solids], other than [node] itself, or of [cells] is between [at] and the eye, which is out of [reach]. What is hollow is all round what is in it, so never behind. */
internal fun isBehind(node: Node, at: Point, eye: Eye, reach: Float, solids: List<Node>, cells: Cells?): Boolean {
    if (node.hollow || node.shape == Shape.RING) return false
    val way = eye.near * (2 * reach)
    for (solid in solids) if (solid !== node && inside(solid, at, way) != null) return true
    if (cells != null) for (i in 0..(4 * reach).toInt()) {
        val far = node.radius + i / 2f
        if (cells[floor(at.x + eye.near.x * far).toInt(), floor(at.y + eye.near.y * far).toInt(), floor(at.z + eye.near.z * far).toInt()] >= 0) return true
    }
    return false
}

/** What a scene in 3D is painted with. A line is cut short where it goes into a solid, and into stretches that can go behind one thing and in front of the next. */
internal fun pieces(scene: Scene, reach: Float): List<Piece> {
    val solids = scene.nodes.filter { it.isSolid }
    val rings = scene.nodes.count { it.shape == Shape.RING }
    val legs = scene.nodes.flatMap { n ->
        when {
            n.shape == Shape.LINE -> n.points.zipWithNext()
            n.shape == Shape.RING -> ring(n, if (rings == 0) 0 else (MAX_RING_LEGS / rings).coerceAtMost(RING_LEGS))
            n.shape == Shape.BOX && n.hollow -> edges(n.points[0], n.points[1])
            else -> emptyList()
        }.map { n to it }
    }
    val stretch = maxOf(reach / STRETCHES_PER_REACH, legs.fold(0f) { all, (_, leg) -> all + (leg.second - leg.first).length } / MAX_STRETCHES)
    fun stretches(solids: List<Node>) = legs.flatMap { (n, leg) ->
        val (from, to) = leg
        val way = to - from
        outside(solids, from, way).flatMap { (start, end) ->
            val count = (way.length * (end - start) / stretch).toInt() + 1
            fun at(i: Int) = from + way * (start + (end - start) * i / count)
            List(count) { i -> Piece(n, at(i), at(i + 1), isStart = i == 0, isEnd = i == count - 1) }
        }
    }
    return scene.nodes.filter { it.shape == Shape.BALL || it.isSolid }.map { Piece(it, it.points.first(), it.points.last()) } +
        // ponytail: lines that go in and out of so many solids are not cut short, and end inside them.
        (stretches(solids).takeIf { it.size <= MAX_PIECES } ?: stretches(emptyList()))
}

private fun ring(n: Node, legs: Int): List<Pair<Point, Point>> {
    val points = List(legs + 1) { i -> (2 * PI * i / legs).let { n.points[0] + Point(cos(it).toFloat() * n.radius, sin(it).toFloat() * n.radius) } }
    return points.zipWithNext()
}

/** Corners one step apart on the cube of eight. */
private fun edges(low: Point, high: Point): List<Pair<Point, Point>> {
    val c = corners(low, high)
    return listOf(1, 2, 4).flatMap { step -> c.indices.filter { it and step == 0 }.map { c[it] to c[it + step] } }.filter { (a, b) -> a != b }
}

/** The stretches of [way], as parts of it from 0 to 1, that are in none of [solids]. */
private fun outside(solids: List<Node>, from: Point, way: Point): List<Pair<Float, Float>> = buildList {
    var free = 0f
    for ((start, end) in solids.mapNotNull { inside(it, from, way) }.sortedBy { it.first }) {
        if (start > free) add(free to start)
        free = maxOf(free, end)
    }
    if (free < 1f) add(free to 1f)
}

/** The part of [way] that is in [solid], from 0 to 1. */
private fun inside(solid: Node, from: Point, way: Point): Pair<Float, Float>? {
    var start = 0f
    var end = 1f
    if (solid.shape == Shape.BALL) {
        val x = solid.points[0].x - from.x
        val y = solid.points[0].y - from.y
        val z = solid.points[0].z - from.z
        val length = way dot way
        val closest = (x * way.x + y * way.y + z * way.z) / length
        val half = (solid.radius * solid.radius - (x * x + y * y + z * z)) / length + closest * closest
        if (half <= 0) return null
        start = maxOf(start, closest - sqrt(half))
        end = minOf(end, closest + sqrt(half))
    } else for (axis in 0..2) {
        val low = solid.points[0].at(axis) + TOUCHING - from.at(axis) // an edge along a side is not in it
        val high = solid.points[1].at(axis) - TOUCHING - from.at(axis)
        val step = way.at(axis)
        if (step == 0f) {
            if (low >= 0 || high <= 0) return null
        } else {
            start = maxOf(start, minOf(low / step, high / step))
            end = minOf(end, maxOf(low / step, high / step))
        }
    }
    return if (start < end) start to end else null
}

/**
 * Pieces from the farthest to the nearest. By their middles, which is right for balls and short lines;
 * a long floor under a small table needs [Piece.hides] as well, and that changes only with the octant.
 */
internal class Order(private val pieces: List<Piece>) {
    private val all = IntArray(pieces.size) { it }
    private val boxes = all.filter { pieces[it].isBox }.toIntArray()
    private val hidden = arrayOfNulls<Array<IntArray>>(8) // by octant: what each piece hides
    private val byNearness = LongArray(pieces.size)
    private val done = BooleanArray(pieces.size)
    private val order = IntArray(pieces.size)
    private var count = 0

    /** The places of the pieces in the list given. The array is used again for the next call. */
    fun from(eye: Eye): IntArray {
        val hides = hidden[eye.octant] ?: Array(pieces.size) { hiddenBy(pieces[it], eye.octant) }.also { hidden[eye.octant] = it }
        // Nearness and place in one number, so that sorting makes no objects.
        for (i in pieces.indices) byNearness[i] = (sortable(eye.nearness(pieces[i].middle)) shl 32) or i.toLong()
        byNearness.sort()
        done.fill(false)
        count = 0
        for (n in byNearness) paint(n.toInt(), hides)
        return order
    }

    private fun hiddenBy(piece: Piece, octant: Int): IntArray {
        count = 0
        for (j in if (piece.isBox) all else boxes) if (piece.hides(pieces[j], octant)) order[count++] = j
        return order.copyOf(count)
    }

    /** What [i] hides goes first. Marked on the way in, so three boxes that hide each other in a circle end somewhere. */
    private fun paint(i: Int, hides: Array<IntArray>) {
        if (done[i]) return
        done[i] = true
        for (j in hides[i]) paint(j, hides)
        order[count++] = i
    }

    private fun sortable(f: Float) = f.toRawBits().let { if (it < 0) it xor Int.MAX_VALUE else it }.toLong()
}

/** How far towards the eye the cell with its low corner at x, y, z is, in steps from cell to cell: the nearer of two that touch is one further. */
internal fun step(octant: Int, x: Float, y: Float, z: Float) = sign(octant, 0) * x + sign(octant, 1) * y + sign(octant, 2) * z

/** The sides of the cells up to layer [top] that touch no other cell, by octant, from the farthest to the nearest. */
internal class Faces(private val cells: Cells, private val top: Int) {
    private val byOctant = arrayOfNulls<IntArray>(8)

    fun from(octant: Int): IntArray = byOctant[octant] ?: build(octant).also { byOctant[octant] = it }

    private fun build(octant: Int): IntArray {
        var count = 0
        cells.forEach(upTo = top) { _, _, _, _ -> count += 3 }
        val all = LongArray(count)
        count = 0
        cells.forEach(upTo = top) { x, y, z, hue ->
            val key = step(octant, x.toFloat(), y.toFloat(), z.toFloat()).toLong() shl 32
            for (axis in 0..2) {
                val by = sign(octant, axis)
                val isHidden = if (axis == 2) z + by <= top && cells[x, y, z + by] >= 0 else cells[if (axis == 0) x + by else x, if (axis == 1) y + by else y, z] >= 0
                if (!isHidden) all[count++] = key + face(x, y, z, axis, hue)
            }
        }
        all.sort(0, count)
        return IntArray(count) { all[it].toInt() }
    }

    // A face in one number: the list can be long, and is read for each frame.
    companion object {
        private fun face(x: Int, y: Int, z: Int, axis: Int, hue: Int) = x or (y shl 5) or (z shl 10) or (axis shl 15) or (hue shl 17)
        fun x(face: Int) = face and 31
        fun y(face: Int) = face shr 5 and 31
        fun z(face: Int) = face shr 10 and 31
        fun axis(face: Int) = face shr 15 and 3
        fun hue(face: Int) = face shr 17
    }
}
