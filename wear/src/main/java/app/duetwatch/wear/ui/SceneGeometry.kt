package app.duetwatch.wear.ui

import app.duetwatch.shared.MAX_SIDE
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.Shape
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal operator fun Point.plus(p: Point) = Point(x + p.x, y + p.y, z + p.z)
internal operator fun Point.minus(p: Point) = Point(x - p.x, y - p.y, z - p.z)
internal operator fun Point.times(by: Float) = Point(x * by, y * by, z * by)
private infix fun Point.dot(p: Point) = x * p.x + y * p.y + z * p.z
internal val Point.length get() = sqrt(this dot this)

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

    /** The sides of the cells up to layer [top] that [eye] can see and that touch no other cell. */
    fun faces(eye: Eye, top: Int): IntArray {
        var all = IntArray(1024)
        var count = 0
        forEach(upTo = top) { x, y, z, hue ->
            if (all.size < count + 3) all = all.copyOf(all.size * 2)
            for (axis in 0..2) {
                val by = eye.side(axis)
                val isHidden = if (axis == 2) z + by <= top && this[x, y, z + by] >= 0 else this[if (axis == 0) x + by else x, if (axis == 1) y + by else y, z] >= 0
                if (!isHidden) all[count++] = x or (y shl 5) or (z shl 10) or (axis shl 15) or (hue shl 17)
            }
        }
        return all.copyOf(count)
    }

    // A face in one number: the list can be long, and is read for each frame.
    companion object {
        fun x(face: Int) = face and 31
        fun y(face: Int) = face shr 5 and 31
        fun z(face: Int) = face shr 10 and 31
        fun axis(face: Int) = face shr 15 and 3
        fun hue(face: Int) = face shr 17
    }
}

/** Where a scene is seen from, far away: what is [right], [up] and [near] on the screen, as directions in the scene. */
internal class Eye(yaw: Float, pitch: Float) {
    val right = Point(cos(yaw), -sin(yaw), 0f)
    val up = Point(sin(yaw) * sin(pitch), cos(yaw) * sin(pitch), cos(pitch))
    val near = Point(-sin(yaw) * cos(pitch), -cos(yaw) * cos(pitch), sin(pitch))

    /** Which three sides of anything square can be seen: 1, 2 and 4 for those towards higher x, y and z. */
    val octant = (if (near.x >= 0) 1 else 0) + (if (near.y >= 0) 2 else 0) + if (near.z >= 0) 4 else 0

    /** Which of the two sides along an axis that is: 1 or -1. */
    fun side(axis: Int) = if (octant shr axis and 1 == 1) 1 else -1

    fun nearness(p: Point) = near dot p
    fun across(p: Point) = right dot p
    fun above(p: Point) = up dot p
}

private const val RING_LEGS = 48

internal val Node.isSolid get() = !hollow && (shape == Shape.BOX || shape == Shape.BALL)

/** The straight parts of what is made of lines. */
internal fun Node.legs(): List<Pair<Point, Point>> = when {
    shape == Shape.LINE -> points.zipWithNext()
    shape == Shape.RING -> List(RING_LEGS + 1) { i -> (2 * PI * i / RING_LEGS).let { points[0] + Point(cos(it).toFloat() * radius, sin(it).toFloat() * radius) } }.zipWithNext()
    shape == Shape.BOX && hollow -> corners(points[0], points[1]).let { c -> // those one step apart on the cube of eight
        listOf(1, 2, 4).flatMap { step -> c.indices.filter { it and step == 0 }.map { c[it] to c[it + step] } }.filter { (a, b) -> a != b }
    }
    else -> emptyList()
}
