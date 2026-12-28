package app.duetwatch.wear.ui

import android.graphics.Canvas
import androidx.compose.ui.graphics.toArgb
import app.duetwatch.shared.Hue
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.Shape
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// Tune on the watch.
internal const val AMBIENT = 0.62f // the brightness of a side that is edge on to the light
internal const val DIRECT = 0.38f
private const val FAR = 0.5f // of the brightness: what the farthest balls and lines lose
private const val LOWER_LAYERS = 0.5f // of the brightness, below the layer that is looked at
private const val BOX_EDGE = 0.82f
private const val OUTLINE_LEGS = 40

/** From -1 to 1, by how much a side that looks [right], [up] and [near] is turned to the light: that is on the left, above and behind you. */
internal fun lightOn(right: Float, up: Float, near: Float) = -0.40f * right + 0.75f * up + 0.53f * near

/** Paints a scene in 3D: [thin] is the width of the thinnest line. All that does not change with the view is made once. */
internal class ScenePainter(scene: Scene, private val extent: Extent, private val thin: Float) {
    private val pieces = pieces(scene, extent.reach)
    private val order = Order(pieces)
    val cells = if (scene.bars.isEmpty()) null else Cells(scene)

    /** All cells as one box, to tell what is all before or all behind them. */
    private val block = cells?.let {
        val all = Extent(scene.copy(lines = scene.lines.filter { it.grid != null }))
        Piece(Node(Shape.BOX, listOf(all.low, all.high)), all.low, all.high)
    }
    private var faces: Faces? = null
    private var facesUpTo = -1

    private val colors = IntArray(Hue.entries.size) { Hue.entries[it].color.toArgb() }
    private val quads = Quads()

    // What is on the screen: the origin of the scene, and a step along each of its axes, to the right and down.
    private var originX = 0f
    private var originY = 0f
    private val right = FloatArray(3)
    private val down = FloatArray(3)
    private val shades = FloatArray(3) // of the three sides that can be seen
    private var scale = 1f
    private lateinit var eye: Eye

    /** The middle of the scene at [x],[y], a unit being [scale] pixels. Only the layers up to [layer], if there is one. */
    fun paint(canvas: Canvas, eye: Eye, x: Float, y: Float, scale: Float, layer: Int?) {
        this.eye = eye
        this.scale = scale
        for (axis in 0..2) {
            val unit = AXES[axis]
            right[axis] = eye.across(unit) * scale
            down[axis] = -eye.above(unit) * scale
            val out = if (eye.octant shr axis and 1 == 1) 1 else -1
            shades[axis] = AMBIENT + DIRECT * out * lightOn(eye.across(unit), eye.above(unit), eye.nearness(unit))
        }
        originX = 0f
        originY = 0f
        originX = x - screenX(extent.middle)
        originY = y - screenY(extent.middle)

        val sides = sides(layer)
        var next = 0
        quads.paint(canvas) {
            for (i in order.from(eye)) {
                val piece = pieces[i]
                if (layer != null && piece.middle.z > layer + 1) continue
                if (sides != null) next = addSides(sides, next, until = stepOf(piece), layer)
                when {
                    piece.isBox -> addBox(piece)
                    piece.isBall -> addBall(piece)
                    else -> addStretch(piece)
                }
            }
            if (sides != null) addSides(sides, next, until = Float.POSITIVE_INFINITY, layer)
        }
    }

    fun screenX(p: Point) = originX + p.x * right[0] + p.y * right[1] + p.z * right[2]
    fun screenY(p: Point) = originY + p.x * down[0] + p.y * down[1] + p.z * down[2]

    private fun sides(layer: Int?): IntArray? {
        if (cells == null) return null
        val upTo = layer ?: cells.layers.last
        if (upTo != facesUpTo) {
            faces = Faces(cells, upTo)
            facesUpTo = upTo
        }
        return faces!!.from(eye.octant)
    }

    // ponytail: a box as large as several cells and in among them goes by its middle. Boxes beside, under or over the cells are right.
    private fun stepOf(piece: Piece) = when {
        piece.hides(block!!, eye.octant) -> Float.POSITIVE_INFINITY
        block.hides(piece, eye.octant) -> Float.NEGATIVE_INFINITY
        else -> piece.middle.let { step(eye.octant, it.x - 0.5f, it.y - 0.5f, it.z - 0.5f) }
    }

    /** The sides of cells from the place [from] in [sides] to the first that is [until] steps near or more. Returns that place. */
    private fun addSides(sides: IntArray, from: Int, until: Float, layer: Int?): Int {
        val octant = eye.octant
        var at = from
        while (at < sides.size) {
            val side = sides[at]
            val x = Faces.x(side)
            val y = Faces.y(side)
            val z = Faces.z(side)
            if (step(octant, x.toFloat(), y.toFloat(), z.toFloat()) >= until) break
            val axis = Faces.axis(side)
            val color = colors[Faces.hue(side)] lit (if (layer != null && z < layer) shades[axis] * LOWER_LAYERS else shades[axis])
            val cornerX = x + (octant and 1)
            val cornerY = y + (octant shr 1 and 1)
            val cornerZ = z + (octant shr 2 and 1)
            val a = if (axis == 0) 1 else 0
            val b = if (axis == 2) 1 else 2
            val outA = if (octant shr a and 1 == 1) -1 else 1 // from the corner nearest to you to the next one
            val outB = if (octant shr b and 1 == 1) -1 else 1
            quads.add(
                Tile.CELL, scale, color,
                originX + cornerX * right[0] + cornerY * right[1] + cornerZ * right[2], originY + cornerX * down[0] + cornerY * down[1] + cornerZ * down[2],
                outA * right[a], outA * down[a], outB * right[b], outB * down[b],
            )
            at++
        }
        return at
    }

    /** The three sides of a box that can be seen meet at its nearest corner. */
    private fun addBox(piece: Piece) {
        val nearX = if (eye.octant and 1 == 1) piece.b.x else piece.a.x
        val nearY = if (eye.octant and 2 == 2) piece.b.y else piece.a.y
        val nearZ = if (eye.octant and 4 == 4) piece.b.z else piece.a.z
        val sideX = piece.a.x + piece.b.x - 2 * nearX // to the corner across from it
        val sideY = piece.a.y + piece.b.y - 2 * nearY
        val sideZ = piece.a.z + piece.b.z - 2 * nearZ
        val x = originX + nearX * right[0] + nearY * right[1] + nearZ * right[2]
        val y = originY + nearX * down[0] + nearY * down[1] + nearZ * down[2]
        val color = colors[piece.node.hue.ordinal]
        addSide(x, y, sideY * right[1], sideY * down[1], sideZ * right[2], sideZ * down[2], color lit shades[0])
        addSide(x, y, sideX * right[0], sideX * down[0], sideZ * right[2], sideZ * down[2], color lit shades[1])
        addSide(x, y, sideX * right[0], sideX * down[0], sideY * right[1], sideY * down[1], color lit shades[2])
    }

    /** The lines round it are soft, which makes its edges smooth. */
    private fun addSide(x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float, color: Int) {
        quads.add(Tile.FULL, 1f, color, x, y, ax, ay, bx, by)
        val edge = color lit BOX_EDGE
        quads.addLine(edge, x, y, x + ax, y + ay, thin / 2)
        quads.addLine(edge, x, y, x + bx, y + by, thin / 2)
        quads.addLine(edge, x + ax, y + ay, x + ax + bx, y + ay + by, thin / 2)
        quads.addLine(edge, x + bx, y + by, x + ax + bx, y + ay + by, thin / 2)
    }

    private fun addBall(piece: Piece) {
        val x = screenX(piece.a)
        val y = screenY(piece.a)
        val r = maxOf(piece.node.radius * scale, thin)
        val color = colors[piece.node.hue.ordinal] lit brightness(piece.a)
        if (!piece.node.hollow) {
            quads.addRound(Tile.BALL, color, x, y, r)
            quads.addRound(Tile.SHINE, WHITE lit brightness(piece.a), x, y, r)
            return
        }
        for (i in 0 until OUTLINE_LEGS) {
            quads.addLine(color, x + r * COS[i], y + r * SIN[i], x + r * COS[i + 1], y + r * SIN[i + 1], width(piece))
        }
    }

    private fun addStretch(piece: Piece) {
        val color = colors[piece.node.hue.ordinal] lit brightness(piece.middle)
        val fromX = screenX(piece.a)
        val fromY = screenY(piece.a)
        val toX = screenX(piece.b)
        val toY = screenY(piece.b)
        val width = width(piece)
        quads.addLine(color, fromX, fromY, toX, toY, width)
        // Round ends, which also fill the bends.
        if (piece.isStart) quads.addRound(Tile.DISC, color, fromX, fromY, width / 2)
        if (piece.isEnd) quads.addRound(Tile.DISC, color, toX, toY, width / 2)
    }

    private fun width(piece: Piece) = maxOf((piece.node.width ?: 0f) * scale, thin)

    private fun brightness(p: Point): Float {
        val away = ((1 - (eye.nearness(p) - eye.nearness(extent.middle)) / extent.reach) / 2).coerceIn(0f, 1f)
        return 1 - FAR * away * away
    }
}

private const val WHITE = -1
private val AXES = listOf(Point(1f, 0f, 0f), Point(0f, 1f, 0f), Point(0f, 0f, 1f))
private val COS = FloatArray(OUTLINE_LEGS + 1) { cos(2 * PI * it / OUTLINE_LEGS).toFloat() }
private val SIN = FloatArray(OUTLINE_LEGS + 1) { sin(2 * PI * it / OUTLINE_LEGS).toFloat() }

/** A color, brighter or darker. */
private infix fun Int.lit(by: Float): Int {
    val r = ((this shr 16 and 255) * by).toInt().coerceAtMost(255)
    val g = ((this shr 8 and 255) * by).toInt().coerceAtMost(255)
    val b = ((this and 255) * by).toInt().coerceAtMost(255)
    return (255 shl 24) or (r shl 16) or (g shl 8) or b
}
