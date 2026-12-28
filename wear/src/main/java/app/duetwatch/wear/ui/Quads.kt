package app.duetwatch.wear.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Shader
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sqrt

/** What a quad looks like, in white: its own color comes on top. In sizes of 1, 2, 4 pixels and so on up to 2 to the [largest], as an edge is one pixel at any size. */
internal enum class Tile(val largest: Int) {
    FULL(0),
    CELL(6), // a little darker along its edges, so that cells of one color can be counted
    LINE(6), // soft along both sides
    DISC(6),
    BALL(8), // lit from the upper left
    SHINE(8), // the bright spot on a ball, in white and nothing round it
}

private const val ROOM = 4096 // quads in one call to the canvas
private const val SEAM = 0.28f // of its brightness: what the edge of a cell loses
private const val BALL_AMBIENT = 0.72f // more than a flat side, as most of a ball is turned away
private const val SHINE = 0.38f // how white the brightest spot of a ball is
private const val SHINE_POWER = 12 // how small it is
private const val PICTURE_WIDTH = 520 // two of the largest tiles side by side; it is not as high
private val TRIANGLES = ShortArray(ROOM * 6) { (it / 6 * 4 + intArrayOf(0, 1, 2, 0, 2, 3)[it % 6]).toShort() }

/**
 * All of a 3D scene is four-sided pieces of one picture, each with a color. They go to the canvas in one
 * call, or a few, in the order they are added: a call for each line and side is far too slow.
 */
internal class Quads {
    private val corners = FloatArray(ROOM * 8)
    private val places = FloatArray(ROOM * 8)
    private val colors = IntArray(ROOM * 4)
    private var count = 0
    private lateinit var canvas: Canvas

    /** Paints what [add] is given in [quads]. */
    inline fun paint(canvas: Canvas, quads: () -> Unit) {
        this.canvas = canvas
        quads()
        flush()
    }

    private fun flush() {
        if (count > 0) canvas.drawVertices(Canvas.VertexMode.TRIANGLES, count * 8, corners, 0, places, 0, colors, 0, TRIANGLES, 0, count * 6, Picture.paint)
        count = 0
    }

    /** From [x],[y] along a and b, its sides. [size]: about how many pixels the shorter one has. */
    fun add(tile: Tile, size: Float, color: Int, x: Float, y: Float, ax: Float, ay: Float, bx: Float, by: Float) {
        if (count == ROOM) flush()
        val v = count * 8
        corners[v] = x
        corners[v + 1] = y
        corners[v + 2] = x + ax
        corners[v + 3] = y + ay
        corners[v + 4] = x + ax + bx
        corners[v + 5] = y + ay + by
        corners[v + 6] = x + bx
        corners[v + 7] = y + by
        Picture.places[tile.ordinal][level(tile, size)].copyInto(places, v)
        colors.fill(color, count * 4, count * 4 + 4)
        count++
    }

    /** A line with square ends. */
    fun addLine(color: Int, fromX: Float, fromY: Float, toX: Float, toY: Float, width: Float) {
        val x = toX - fromX
        val y = toY - fromY
        val length = hypot(x, y)
        if (length == 0f) return
        val across = withEdge(Tile.LINE, width) / length
        val acrossX = -y * across
        val acrossY = x * across
        add(Tile.LINE, width, color, fromX - acrossX / 2, fromY - acrossY / 2, x, y, acrossX, acrossY)
    }

    /** A [Tile.DISC] or one of those after it. */
    fun addRound(tile: Tile, color: Int, x: Float, y: Float, radius: Float) {
        val side = withEdge(tile, 2 * radius)
        add(tile, 2 * radius, color, x - side / 2, y - side / 2, side, 0f, 0f, side)
    }

    /** The nearest of the sizes of a tile. */
    private fun level(tile: Tile, size: Float) = (32 - (size * 0.71f).toInt().countLeadingZeroBits()).coerceAtMost(tile.largest)

    /** The size with the soft edge, which is half inside and half outside. */
    private fun withEdge(tile: Tile, size: Float) = size * (1 + 1f / (1 shl level(tile, size)))
}

/** The picture with all tiles in all their sizes, made once. */
private object Picture {
    /** By tile and size: where in the picture its corners are, x and y in turn. */
    val places = Tile.entries.map { Array(it.largest + 1) { FloatArray(8) } }
    val paint = Paint(Paint.FILTER_BITMAP_FLAG)

    init {
        // From the largest to the smallest in rows, each with a pixel to spare all round.
        val pixels = IntArray(PICTURE_WIDTH * PICTURE_WIDTH)
        var left = 0
        var top = 0
        var rowHeight = 0
        for ((tile, level) in Tile.entries.flatMap { t -> (0..t.largest).map { t to it } }.sortedByDescending { it.second }) {
            val size = 1 shl level
            if (left + size + 2 > PICTURE_WIDTH) {
                left = 0
                top += rowHeight
                rowHeight = 0
            }
            for (y in -1..size) for (x in -1..size) pixels[(top + y + 1) * PICTURE_WIDTH + left + x + 1] = pixel(tile, size, x, y)
            val softX = if (tile >= Tile.DISC) 0.5f else 0f
            val softY = if (tile == Tile.LINE) 0.5f else softX
            val (x0, x1) = left + 1 - softX to left + 1 + size + softX
            val (y0, y1) = top + 1 - softY to top + 1 + size + softY
            floatArrayOf(x0, y0, x1, y0, x1, y1, x0, y1).copyInto(places[tile.ordinal][level])
            rowHeight = maxOf(rowHeight, size + 2)
            left += size + 2
        }
        val bitmap = Bitmap.createBitmap(pixels, PICTURE_WIDTH, top + rowHeight, Bitmap.Config.ARGB_8888)
        paint.shader = BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
    }

    private fun pixel(tile: Tile, size: Int, x: Int, y: Int): Int = when (tile) {
        Tile.FULL -> white()
        Tile.CELL -> white(light = if (minOf(x, y) <= 0 || maxOf(x, y) >= size - 1) 1 - SEAM * minOf(1f, size / 32f) else 1f) // of a small one, the edge is more
        Tile.LINE -> white(if (y in 0 until size) 1f else 0f)
        else -> {
            val radius = size / 2f
            val right = x + 0.5f - radius
            val down = y + 0.5f - radius
            val opaque = (radius + 0.5f - hypot(right, down)).coerceIn(0f, 1f)
            val light = light(right / radius, down / radius)
            when (tile) {
                Tile.BALL -> white(opaque, BALL_AMBIENT + DIRECT * light)
                Tile.SHINE -> white(opaque * SHINE * light.coerceAtLeast(0f).pow(SHINE_POWER))
                else -> white(opaque)
            }
        }
    }

    private fun white(opaque: Float = 1f, light: Float = 1f) = ((opaque * 255).toInt() shl 24) or ((light.coerceIn(0f, 1f) * 255).toInt() * 0x010101)

    /** How much the light falls on a ball at a place on it, its radius being 1. */
    private fun light(x: Float, y: Float) = lightOn(x, -y, sqrt((1 - x * x - y * y).coerceAtLeast(0f)))
}
