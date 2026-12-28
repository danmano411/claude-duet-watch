package app.duetwatch.wear.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.ui.graphics.toArgb
import app.duetwatch.shared.Hue
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.Shape
import java.nio.IntBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Tune on the watch.
private const val EDGE_ON = 0.15f // a side turned further away than this is a sliver
private const val AMBIENT = 0.62f // the brightness of a side that is edge on to the light
private const val BALL_AMBIENT = 0.72f // more than a flat side, as most of a ball is turned away
private const val DIRECT = 0.38f
private const val SHINE = 0.38f // how white the brightest spot of a ball is
private const val FAR = 0.5f // of the brightness: what the farthest balls and lines lose
private const val FAR_STEPS = 8 // shades of a line from the nearest to the farthest
private const val LOWER_LAYERS = 0.5f // of the brightness, below the layer that is looked at
private const val BOX_EDGE = 0.82f
private const val SEAM = 0.28f // of its brightness: what the edge of a cell loses, less if it is small
private const val SEAM_WHOLE = 32f // pixels: how large a cell is for all of that

private val GRAINS = floatArrayOf(2f, 1f, 0.5f, 0.25f) // pixels painted for each one of the screen, along a side
private const val WORK_MOVING = 6e6f // what one frame may cost, a pixel of a flat side being 1
private const val WORK_STILL = 30e6f
private const val BALL_WORK = 8f // of a pixel of a ball
private const val LINE_WORK = 3f // of a line: it is round, and the ends of its stretches lie over it

private const val SAME = 0.05f // pixels: of two things as near to you as this, the later one is seen
private const val MIN_THIN = 1f // pixels: a line that is less falls between them
private const val OVERLAP = 0.02f // pixels, so that rounding leaves no gap between two sides that touch

/** From -1 to 1, by how much a side that looks [right], [up] and [near] is turned to the light: that is on the left, above and behind you. */
private fun lightOn(right: Float, up: Float, near: Float) = -0.40f * right + 0.75f * up + 0.53f * near

/**
 * Paints a scene in 3D, pixel by pixel: each one keeps how near to you it is, and only what is nearer
 * goes over it. So it is right in any order, and where things go through each other. [thin] is the
 * width of the thinnest line. What would take too long is painted coarser: that is what keeps a
 * scene of 200 shapes that each fill the screen from stopping the watch.
 */
internal class ScenePainter(private val scene: Scene, private val extent: Extent, private val thin: Float) {
    val cells = if (scene.bars.isEmpty()) null else Cells(scene)
    private val legs = scene.nodes.associateWith { it.legs() }
    private val areas = scene.nodes.flatMap { it.areas() }
    private var faces = IntArray(0)
    private var facesFor: Pair<Int, Int>? = null

    // Red and blue change places: that is how a bitmap has them.
    private val colors = IntArray(Hue.entries.size) { i -> Hue.entries[i].color.toArgb().let { (it and 0xFF00FF00.toInt()) or (it shr 16 and 255) or (it and 255 shl 16) } }

    var pixels = IntArray(0)
        private set
    private var nearness = FloatArray(0) // of each pixel
    internal var width = 0
        private set
    private var height = 0
    private var grain = 1f
    private var thinnest = 1f

    // The origin of the scene, and a step along each of its axes: to the right, down and towards you, in pixels.
    private var originX = 0f
    private var originY = 0f
    private val right = FloatArray(3)
    private val down = FloatArray(3)
    private val near = FloatArray(3)
    private var scale = 1f
    private lateinit var eye: Eye

    /** The middle of the scene in the middle of the screen, a unit being [scale] pixels. Only the layers up to [layer], if there is one. If it [isStill], there is time to make each pixel of four. */
    fun render(eye: Eye, width: Int, height: Int, scale: Float, layer: Int? = null, isStill: Boolean = false) {
        this.eye = eye
        fun fits(grain: Float) = (grain <= 1 || isStill) && work(scale * grain, width * grain, height * grain) <= if (isStill) WORK_STILL else WORK_MOVING
        val grain = GRAINS.firstOrNull(::fits) ?: GRAINS.last()
        this.width = (width * grain).toInt()
        this.height = (height * grain).toInt()
        thinnest = maxOf(thin * grain, minOf(thin, MIN_THIN))
        this.scale = scale * grain
        this.grain = grain
        val size = this.width * this.height
        if (pixels.size < size) {
            pixels = IntArray(size)
            nearness = FloatArray(size)
        }
        pixels.fill(0, 0, size)
        nearness.fill(Float.NEGATIVE_INFINITY, 0, size)
        for (axis in 0..2) {
            right[axis] = eye.across(AXES[axis]) * this.scale
            down[axis] = -eye.above(AXES[axis]) * this.scale
            near[axis] = eye.nearness(AXES[axis]) * this.scale
        }
        originX = 0f
        originY = 0f
        originX = this.width / 2f - x(extent.middle)
        originY = this.height / 2f - y(extent.middle)

        if (cells != null) paintCells(cells, layer)
        for (node in scene.nodes) {
            val color = colors[node.hue.ordinal]
            if (layer != null && node.shape != Shape.LINE && (node.points.first().z + node.points.last().z) / 2 > layer + 1) continue
            if (node.shape == Shape.BALL) paintBall(node, color)
            else if (node.isSolid) paintBox(node, color)
            else legs.getValue(node).let { all ->
                all.forEachIndexed { i, (a, b) -> if (layer == null || (a.z + b.z) / 2 <= layer + 1) paintLeg(node, a, b, color, isEnd = all.getOrNull(i + 1)?.first != b) }
            }
        }
    }

    /** Something that is painted in one go: how large it is, how far it goes from its [middle], and what a pixel of it costs. */
    private class Area(val size: Float, val middle: Point, val reach: Float, val cost: Float = 1f)

    private fun Node.areas(): List<Area> {
        val wide = width ?: 0f
        return when {
            shape == Shape.BALL -> (radius + if (hollow) wide / 2 else 0f).let { listOf(Area((PI * it * it).toFloat(), points[0], it, if (hollow) 1f else BALL_WORK)) }
            isSolid -> (points[1] - points[0]).let { side -> listOf(side.x * side.y, side.y * side.z, side.x * side.z).map { Area(it, points[0] + side * 0.5f, side.length / 2) } }
            else -> legs.getValue(this).map { (a, b) -> (b - a).length.let { Area(wide * (it + wide), (a + b) * 0.5f, (it + wide) / 2, if (shape == Shape.LINE) LINE_WORK else 1f) } }
        }
    }

    /** What a frame costs, more or less: each area fills the screen at the most, and one that is not on it costs nothing. */
    private fun work(scale: Float, width: Float, height: Float): Float {
        var all = 2 * width * height
        for (area in areas) {
            val from = area.middle - extent.middle
            if ((abs(eye.across(from)) - area.reach) * scale > width / 2 || (abs(eye.above(from)) - area.reach) * scale > height / 2) continue
            all += minOf(area.size * scale * scale, width * height) * area.cost
        }
        return all
    }

    private val bitmaps = mutableMapOf<Float, Bitmap>() // by grain
    private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

    /** What was made last. */
    fun paint(canvas: Canvas) {
        if (width == 0 || height == 0) return
        val bitmap = bitmaps[grain]?.takeIf { it.width == width && it.height == height }
            ?: Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { bitmaps[grain] = it }
        bitmap.copyPixelsFromBuffer(IntBuffer.wrap(pixels, 0, width * height))
        canvas.drawBitmap(bitmap, null, Rect(0, 0, (width / grain).roundToInt(), (height / grain).roundToInt()), smooth)
    }

    /** Where a point is on the screen. */
    fun screenX(p: Point) = x(p) / grain
    fun screenY(p: Point) = y(p) / grain

    /** Whether something else is in front of the middle [at] of a node. What is hollow is all round what is in it, so never behind. */
    fun isBehind(node: Node, at: Point): Boolean {
        val x = x(at).toInt()
        val y = y(at).toInt()
        if (node.hollow || node.shape == Shape.RING || x !in 0 until width || y !in 0 until height) return false
        val front = when (node.shape) { // how much nearer its own surface is
            Shape.BOX -> (node.points[1] - node.points[0]).let { minOf(it.x / abs(eye.near.x), it.y / abs(eye.near.y), it.z / abs(eye.near.z)) } / 2 * scale
            Shape.BALL -> maxOf(node.radius * scale, thinnest)
            else -> lineWidth(node) / 2
        }
        return nearness[y * width + x] > near(at) + front + 2 * thinnest
    }

    /** The side of a box to write its name on: its middle, and how long a line there can be. */
    class Side(val at: Point, val size: Float, val room: Float)

    /** The largest side of a solid box with its middle on the round screen and nothing in front of it, or null if there is none. */
    fun openSide(box: Node): Side? {
        val middle = (box.points[0] + box.points[1]) * 0.5f
        val long = (box.points[1] - box.points[0]).let { floatArrayOf(it.x, it.y, it.z) }
        return AXES.indices.mapNotNull { axis ->
            if (abs(near[axis]) < EDGE_ON * scale) return@mapNotNull null
            val at = middle + AXES[axis] * (eye.side(axis) * long[axis] / 2)
            val x = x(at).toInt()
            val y = y(at).toInt()
            if (x !in 0 until width || y !in 0 until height || hypot(x - width / 2f, y - height / 2f) > minOf(width, height) / 2f) return@mapNotNull null
            val own = near(at) - (right[axis] * (x + 0.5f - x(at)) + down[axis] * (y + 0.5f - y(at))) / near[axis] // of the side, in the middle of that pixel
            if (nearness[y * width + x] > own + 2 * SAME) return@mapNotNull null
            val (a, b) = AXES.indices - axis
            val size = abs(right[a] * down[b] - right[b] * down[a]) * long[a] * long[b]
            if (size == 0f) null else Side(at, size, size / maxOf(abs(down[a]) * long[a], abs(down[b]) * long[b]) / grain)
        }.maxByOrNull { it.size }
    }

    private fun x(p: Point) = originX + p.x * right[0] + p.y * right[1] + p.z * right[2]
    private fun y(p: Point) = originY + p.x * down[0] + p.y * down[1] + p.z * down[2]
    private fun near(p: Point) = p.x * near[0] + p.y * near[1] + p.z * near[2]

    private fun lineWidth(node: Node) = maxOf((node.width ?: 0f) * scale, thinnest)
    private fun shade(axis: Int) = AMBIENT + DIRECT * eye.side(axis) * lightOn(eye.across(AXES[axis]), eye.above(AXES[axis]), eye.nearness(AXES[axis]))

    private fun brightness(near: Float): Float {
        val away = ((1 - (near - near(extent.middle)) / (extent.reach * scale)) / 2).coerceIn(0f, 1f)
        return 1 - FAR * away * away
    }

    private fun paintCells(cells: Cells, layer: Int?) {
        val top = layer ?: cells.layers.last
        if (facesFor != eye.octant to top) {
            faces = cells.faces(eye, top)
            facesFor = eye.octant to top
        }
        val shades = FloatArray(3) { shade(it) }
        val seam = 1 - SEAM * minOf(1f, scale / grain / SEAM_WHOLE)
        for (face in faces) {
            val axis = Cells.axis(face)
            val z = Cells.z(face)
            val color = colors[Cells.hue(face)] lit (if (layer != null && z < layer) shades[axis] * LOWER_LAYERS else shades[axis])
            val out = if (eye.side(axis) > 0) 1 else 0
            val x = (Cells.x(face) + if (axis == 0) out else 0).toFloat()
            val y = (Cells.y(face) + if (axis == 1) out else 0).toFloat()
            val up = (z + if (axis == 2) out else 0).toFloat()
            val a = if (axis == 0) 1 else 0
            val b = if (axis == 2) 1 else 2
            paintSide(
                originX + x * right[0] + y * right[1] + up * right[2], originY + x * down[0] + y * down[1] + up * down[2], x * near[0] + y * near[1] + up * near[2],
                right[a], down[a], near[a], right[b], down[b], near[b], color, color lit seam, edge = grain,
            )
        }
    }

    /** The three sides of a box that can be seen, and a line along their edges: that is what is left of a flat one from its side. */
    private fun paintBox(node: Node, color: Int) {
        val (low, high) = node.points
        val size = floatArrayOf(high.x - low.x, high.y - low.y, high.z - low.z)
        for (axis in 0..2) {
            val by = if (eye.side(axis) > 0) size[axis] else 0f
            val x = x(low) + by * right[axis]
            val y = y(low) + by * down[axis]
            val d = near(low) + by * near[axis]
            val a = if (axis == 0) 1 else 0
            val b = if (axis == 2) 1 else 2
            val (ax, ay, ad) = Triple(size[a] * right[a], size[a] * down[a], size[a] * near[a])
            val (bx, by1, bd) = Triple(size[b] * right[b], size[b] * down[b], size[b] * near[b])
            val lit = color lit shade(axis)
            paintSide(x, y, d, ax, ay, ad, bx, by1, bd, lit, lit, edge = 0f)
            val edge = lit lit BOX_EDGE
            val line = thinnest / 2
            paintLine(x, y, d, ax, ay, ad, line, edge)
            paintLine(x, y, d, bx, by1, bd, line, edge)
            paintLine(x + ax, y + ay, d + ad, bx, by1, bd, line, edge)
            paintLine(x + bx, y + by1, d + bd, ax, ay, ad, line, edge)
        }
    }

    /** A stretch of a line, darker towards the far end, with round ends that also fill the bends. If it is not the [isEnd], the next one has that. */
    private fun paintLeg(node: Node, a: Point, b: Point, color: Int, isEnd: Boolean) {
        val width = lineWidth(node)
        val (x, y, d) = Triple(x(a), y(a), near(a))
        val dx = x(b) - x
        val dy = y(b) - y
        val dd = near(b) - d
        val steps = 1 + (abs(dd) / (2 * extent.reach * scale) * FAR_STEPS).toInt()
        for (i in 0 until steps) {
            val at = i.toFloat() / steps
            paintLine(x + dx * at, y + dy * at, d + dd * at, dx / steps, dy / steps, dd / steps, width, color lit brightness(d + dd * (at + 0.5f / steps)))
        }
        val isRound = node.shape == Shape.LINE || grain >= 1 // the many of a ring are only worth it at full size
        paintDisc(x, y, d + inFront(width), width / 2, 0f, color lit brightness(d), isRound)
        if (isEnd) paintDisc(x + dx, y + dy, d + dd + inFront(width), width / 2, 0f, color lit brightness(d + dd), isRound)
    }

    /** How much nearer than its middle a line is at the least, even at its sides: one that runs along a side is seen. */
    private fun inFront(width: Float) = minOf(width / 2, thinnest)

    private fun paintLine(x: Float, y: Float, d: Float, dx: Float, dy: Float, dd: Float, width: Float, color: Int) {
        val length = hypot(dx, dy)
        if (length == 0f) return
        val acrossX = -dy / length * width
        val acrossY = dx / length * width
        paintSide(x - acrossX / 2, y - acrossY / 2, d, dx, dy, dd, acrossX, acrossY, 0f, color, color, edge = 0f, round = width)
    }

    /** A flat side from [x],[y], as near as [d], along a and b, with an [edge] of so many pixels in a color of its own. Or, if [round] is its width along b, a pipe. */
    private fun paintSide(
        x: Float, y: Float, d: Float, ax: Float, ay: Float, ad: Float, bx: Float, by: Float, bd: Float, color: Int, edgeColor: Int, edge: Float, round: Float = 0f,
    ) {
        val area = ax * by - ay * bx
        if (abs(area) < 1e-3f) return // seen from its edge
        // How far a pixel is along a and along b: from 0 to 1 on the side.
        val aPerX = by / area
        val aPerY = -bx / area
        val bPerX = -ay / area
        val bPerY = ax / area
        val aPixel = hypot(aPerX, aPerY)
        val bPixel = hypot(bPerX, bPerY)
        val dPerX = ad * aPerX + bd * bPerX
        val dPerY = ad * aPerY + bd * bPerY
        val pixels = pixels
        val nearness = nearness
        val inFront = inFront(round)
        val first = firstPixel(y + minOf(0f, ay) + minOf(0f, by) - OVERLAP, height)
        val end = firstPixel(y + maxOf(0f, ay) + maxOf(0f, by) + OVERLAP, height)
        for (row in first until end) {
            val downBy = row + 0.5f - y
            val a0 = aPerY * downBy
            val b0 = bPerY * downBy
            val left = maxOf(entry(a0, aPerX, aPixel), entry(b0, bPerX, bPixel))
            val rightEnd = minOf(exit(a0, aPerX, aPixel), exit(b0, bPerX, bPixel))
            if (left >= rightEnd) continue
            val from = firstPixel(x + left, width)
            val until = firstPixel(x + rightEnd, width)
            val across = from + 0.5f - x
            var a = a0 + aPerX * across
            var b = b0 + bPerX * across
            var n = d + dPerY * downBy + dPerX * across
            for (i in row * width + from until row * width + until) {
                val at = if (round == 0f) n else n + maxOf(inFront, round * sqrt((b * (1 - b)).coerceAtLeast(0f)))
                if (at >= nearness[i] - SAME) {
                    nearness[i] = at
                    pixels[i] = if (a < edge * aPixel || b < edge * bPixel || a > 1 - edge * aPixel || b > 1 - edge * bPixel) edgeColor else color
                }
                a += aPerX
                b += bPerX
                n += dPerX
            }
        }
    }

    /** The first pixel whose middle is at [at] or after it, on a screen of [size]. */
    private fun firstPixel(at: Float, size: Int) = ceil(at - 0.5f).toInt().coerceIn(0, size)

    /** Where a row, to the right from [start] by [per] for each pixel, comes into 0 to 1, and where it goes out. */
    private fun entry(start: Float, per: Float, pixel: Float) = crossing(start, per, pixel, isEntry = true)
    private fun exit(start: Float, per: Float, pixel: Float) = crossing(start, per, pixel, isEntry = false)
    private fun crossing(start: Float, per: Float, pixel: Float, isEntry: Boolean): Float {
        val over = OVERLAP * pixel
        if (abs(per) < 1e-9f) return if ((start >= -over && start <= 1 + over) == isEntry) Float.NEGATIVE_INFINITY else Float.POSITIVE_INFINITY
        return ((if (per > 0 == isEntry) -over else 1 + over) - start) / per
    }

    private fun paintBall(node: Node, color: Int) {
        val at = node.points[0]
        val x = x(at)
        val y = y(at)
        val d = near(at)
        val r = maxOf(node.radius * scale, thinnest)
        val bright = brightness(d)
        if (node.hollow) return lineWidth(node).let { paintDisc(x, y, d, r + it / 2, r - it / 2, color lit bright) }
        for (row in firstPixel(y - r, height) until firstPixel(y + r, height)) {
            val downBy = row + 0.5f - y
            val half = sqrt((r * r - downBy * downBy).coerceAtLeast(0f))
            for (column in firstPixel(x - half, width) until firstPixel(x + half, width)) {
                val across = column + 0.5f - x
                val out = sqrt((half * half - across * across).coerceAtLeast(0f))
                val i = row * width + column
                if (d + out < nearness[i] - SAME) continue
                nearness[i] = d + out
                val light = lightOn(across / r, -downBy / r, out / r)
                val fourth = light.coerceAtLeast(0f).let { it * it * it * it }
                pixels[i] = color.lit((BALL_AMBIENT + DIRECT * light).coerceIn(0f, 1f) * bright, white = SHINE * fourth * fourth * fourth, bright)
            }
        }
    }

    /** Facing you, all of it as near as [d], with a hole as wide as [inner]. Or, if it [isRound], nearer towards its middle. */
    private fun paintDisc(x: Float, y: Float, d: Float, r: Float, inner: Float, color: Int, isRound: Boolean = false) {
        for (row in firstPixel(y - r, height) until firstPixel(y + r, height)) {
            val downBy = row + 0.5f - y
            val half = sqrt((r * r - downBy * downBy).coerceAtLeast(0f))
            for (column in firstPixel(x - half, width) until firstPixel(x + half, width)) {
                val across = column + 0.5f - x
                val i = row * width + column
                val out = across * across + downBy * downBy
                val at = if (isRound) maxOf(d, d - inFront(2 * r) + sqrt((r * r - out).coerceAtLeast(0f))) else d
                if (at < nearness[i] - SAME || out < inner * inner) continue
                nearness[i] = at
                pixels[i] = color
            }
        }
    }
}

private val AXES = listOf(Point(1f, 0f, 0f), Point(0f, 1f, 0f), Point(0f, 0f, 1f))

/** A color, brighter or darker, with some [white] over it, itself as [bright] as that. */
private fun Int.lit(by: Float, white: Float, bright: Float): Int {
    fun part(shift: Int) = ((this shr shift and 255) * by * (1 - white) + 255 * bright * white).toInt().coerceAtMost(255) shl shift
    return (255 shl 24) or part(16) or part(8) or part(0)
}

private infix fun Int.lit(by: Float) = lit(by, white = 0f, bright = 0f)
