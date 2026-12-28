package app.duetwatch.wear

import androidx.compose.ui.graphics.toArgb
import app.duetwatch.shared.Block
import app.duetwatch.shared.Hue
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.SceneLine
import app.duetwatch.shared.Shape
import app.duetwatch.shared.parseSpace
import app.duetwatch.shared.parseVoxels
import app.duetwatch.wear.ui.Cells
import app.duetwatch.wear.ui.Extent
import app.duetwatch.wear.ui.Eye
import app.duetwatch.wear.ui.ScenePainter
import app.duetwatch.wear.ui.color
import app.duetwatch.wear.ui.legs
import app.duetwatch.wear.ui.length
import app.duetwatch.wear.ui.minus
import app.duetwatch.wear.ui.plus
import app.duetwatch.wear.ui.times
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SIZE = 160

class SceneGeometryTest {
    private fun space(vararg items: String) = parseSpace(Block("space", "3d", items.toList()))!!
    private fun voxels(head: String, vararg items: String) = parseVoxels(Block("voxels", head, items.toList()))!!
    private fun scene(vararg items: String) = Scene(listOf(space(*items)))
    private fun Random.eye() = Eye(nextFloat() * 6.3f, (nextFloat() - 0.5f) * 3.1f)

    /** The hue a lit color comes from, by how it is mixed once the gray in it, and so any shine, is taken out. */
    private fun hue(pixel: Int, hues: List<Hue>): Hue? {
        if (pixel == 0) return null
        fun mix(c: Int) = listOf(c shr 16 and 255, c shr 8 and 255, c and 255).let { p -> p.map { (it - p.average()).toFloat() } }.let { p -> sqrt(p.sumOf { (it * it).toDouble() }).toFloat().let { length -> p.map { it / length } } }
        val seen = mix((pixel and 0xFF00 or (pixel shr 16 and 255) or (pixel and 255 shl 16))) // red and blue are the other way round
        return hues.maxBy { h -> mix(h.color.toArgb()).zip(seen) { a, b -> a * b }.sum() }
    }

    /** The hues of what a straight look from the eye meets first at a place on the screen, worked out without the painter: more than one if they are as good as equally near. */
    private fun truth(scene: Scene, eye: Eye, from: Point, equal: Float): Set<Hue?> {
        fun ball(at: Point, radius: Float) = (at - from).let { c ->
            val along = eye.nearness(c)
            val left = radius * radius - (c.x * c.x + c.y * c.y + c.z * c.z - along * along)
            if (left < 0) null else along + sqrt(left)
        }
        val hits = scene.nodes.mapNotNull { n ->
            if (n.shape == Shape.BALL) ball(n.points[0], n.radius)?.let { it to n.hue }
            else if (n.width != null) n.legs().flatMap { (a, b) -> // a pipe is a row of balls
                val steps = ((b - a).length * 15).toInt() + 1
                (0..steps).mapNotNull { ball(a + (b - a) * (it.toFloat() / steps), n.width!! / 2) }
            }.maxOrNull()?.let { it to n.hue }
            else out(n.points[0], n.points[1], from, eye.near)?.let { it to n.hue }
        } + scene.bars.mapNotNull { b ->
            out(Point(b.columns.first.toFloat(), b.y.toFloat(), b.layers.first.toFloat()), Point(b.columns.last + 1f, b.y + 1f, b.layers.last + 1f), from, eye.near)?.let { it to b.hue }
        }
        val nearest = hits.maxOfOrNull { it.first } ?: return setOf(null)
        return hits.filter { it.first >= nearest - equal }.map { it.second }.toSet()
    }

    /** How far along [way] the line through [from] leaves a box, or null if it misses. */
    private fun out(low: Point, high: Point, from: Point, way: Point): Float? {
        var enter = Float.NEGATIVE_INFINITY
        var leave = Float.POSITIVE_INFINITY
        for (axis in listOf(Point::x, Point::y, Point::z)) {
            val a = (axis(low) - axis(from)) / axis(way)
            val b = (axis(high) - axis(from)) / axis(way)
            enter = maxOf(enter, minOf(a, b))
            leave = minOf(leave, maxOf(a, b))
        }
        return leave.takeIf { enter < it }
    }

    /** Every pixel shows what is in front there. Where two things meet, a pixel may be of either. */
    private fun assertSeenRight(scene: Scene, eye: Eye, isStill: Boolean = false) = assertEquals("$scene ${eye.near}", 0, wrong(scene, eye, isStill))

    private fun wrong(scene: Scene, eye: Eye, isStill: Boolean = false): Int {
        val extent = Extent(scene)
        val scale = SIZE / 2 / extent.reach
        val painter = ScenePainter(scene, extent, thin = 0.01f)
        painter.render(eye, SIZE, SIZE, scale, isStill = isStill)
        val grain = if (isStill) 2 else 1
        val hues = (scene.nodes.map { it.hue } + scene.bars.map { it.hue }).distinct()
        val side = SIZE * grain
        val truth = List(side * side) { i ->
            val across = (i % side + 0.5f) / grain - SIZE / 2
            val above = SIZE / 2 - (i / side + 0.5f) / grain
            truth(scene, eye, extent.middle + eye.right * (across / scale) + eye.up * (above / scale), equal = 0.1f / scale)
        }
        var wrong = 0
        for (y in 1 until side - 1) for (x in 1 until side - 1) {
            val i = y * side + x
            if (listOf(i - 1, i + 1, i - side, i + side).any { truth[it] != truth[i] }) continue
            if (hue(painter.pixels[i], hues) !in truth[i]) wrong++
        }
        return wrong
    }

    @Test fun aWideLineIsAPipe() {
        val road = "line -3,-2,0.1>3,-2,0.1>3,2,0.1 w0.8 red"
        val lines = listOf(
            scene("box 0,0,0 8x8x0.2 green", road),
            scene("box 0,0,0.1 8x8x0.2 green", road),
            scene("box 0,0,0 8x0.4x6 green", "line -3,0.2,0>3,0.2,0 w0.8 red"),
            scene("box 0,0,0 2 green", "line -3,0,0>3,0,0 w0.8 red"),
            scene("box 0,0,0 8x8x0.2 green", "ring 0,0,0.1 r3 w0.8 red"),
            scene("box 0,0,0 8x8x0.01 green", "line -3,0,-0.5>3,0,-0.5 w0.8 red"),
        )
        for (scene in lines) for (eye in views) assertTrue("$scene ${eye.near}", wrong(scene, eye) < 20) // of 25,600
    }

    private val views = listOf(-0.55f to 0.5f, 0.6f to 0.15f, 2.3f to 0.9f, 4f to -0.6f, 1.2f to 1.5f).map { (yaw, pitch) -> Eye(yaw, pitch) }

    @Test fun whatIsHalfInSomethingElseIsSeenAsFarAsItSticksOut() {
        val die = scene("box 0,0,0 2 yellow", "dot -0.5,0.5,1 r0.2 red", "dot 0.5,0.5,1 r0.2 red", "dot 0,0,1 r0.2 red", "dot 1,0.5,-0.5 r0.2 blue", "dot 1,-0.5,0.5 r0.2 blue", "dot 0,-1,0 r0.2 green")
        val car = scene("box 0,0,1 4x2x1 red", "box 0,0,1.8 2x1.6x0.8 blue", "ball -1.2,-1,0.5 r0.5 green", "ball 1.2,-1,0.5 r0.5 green", "ball -1.2,1,0.5 r0.5 green", "ball 1.2,1,0.5 r0.5 green")
        val house = scene("box 0,0,1 4x3x2 yellow", "box 0,0,2.2 4.4x3.4x0.4 red", "box -1,-1.5,0.7 0.8x0.1x1.4 green", "box 2,0,1.2 0.1x0.8x0.8 blue")
        for (scene in listOf(die, car, house)) for (eye in views) assertSeenRight(scene, eye)
        assertSeenRight(die, views[0], isStill = true)
    }

    @Test fun whatStandsInUnderAndOverCellsIsSeenRight() {
        val floor = voxels("8x8 z0 green", *Array(8) { "8#" })
        val tower = voxels("8x8 z1-3 red", "3#", "3#", "3#")
        val inAmong = Scene(listOf(floor, tower, space("box 4,4,1.5 2x2x1 yellow", "box 6,2,1.5 blue", "dot 6,5,1.5 blue")))
        val table = Scene(listOf(voxels("8x8 z3 green", *Array(8) { "8#" }), space("box 1,1,1.5 1x1x3 red", "box 7,1,1.5 1x1x3 red", "box 1,7,1.5 1x1x3 red", "box 7,7,1.5 1x1x3 red", "ball 4,6,5 r1 yellow", "ball 4,3,1 r1 blue")))
        for (scene in listOf(inAmong, table)) for (eye in views) assertSeenRight(scene, eye)
    }

    @Test fun anySceneIsSeenRightFromAnywhere() {
        val random = Random(1)
        val hues = listOf("red", "green", "blue", "yellow")
        repeat(60) {
            fun at() = List(3) { (random.nextFloat() * 6).toString().take(5) }.joinToString(",")
            fun side() = (random.nextFloat() * 3 + 0.3f).toString().take(4)
            val shapes = Array(8) { i -> if (i % 2 == 0) "ball ${at()} r${side()} ${hues.random(random)}" else "box ${at()} ${side()}x${side()}x${side()} ${hues.random(random)}" }
            val rows = Array(6) { List(6) { if (random.nextInt(3) == 0) "#" else "." }.joinToString("") }
            assertSeenRight(Scene(listOfNotNull(space(*shapes), parseVoxels(Block("voxels", "6x6 z${it % 5} ${hues[it % 4]}", rows.toList())))), random.eye())
        }
    }

    @Test fun cellsLeaveNoGapsAndHiddenSidesAreLeftOut() {
        val solid = Scene(listOf(voxels("8x8 z0-7", *Array(8) { "8#" })))
        val above = Eye(-0.5f, 0.5f)
        assertEquals(3 * 64, Cells(solid).faces(above, top = 7).size)
        assertEquals(64 + 2 * 8 * 3, Cells(solid).faces(above, top = 2).size) // with the layers above taken off
        for (eye in views) assertSeenRight(solid, eye)
    }

    // On a computer these took 0.6 to 8.6 seconds a frame at full size.
    @Test fun aSceneOfTooMuchIsPaintedCoarser() {
        fun side(line: String, isStill: Boolean, zoom: Float = 1f) = Scene(listOf(space(*line.split("; ").toTypedArray()))).let { scene ->
            val scale = SIZE / 2 / Extent(scene).reach * zoom
            ScenePainter(scene, Extent(scene), thin = 1f).run { render(Eye(0.6f, 0.5f), 454, 454, scale * 454 / SIZE, isStill = isStill); width }
        }
        val rings = List(200) { "ring 0,0,0 r${if (it % 2 == 0) 3 else 4} w6 red" }.joinToString("; ")
        assertEquals(listOf(113, 113), listOf(side(rings, false), side(rings, true)))
        assertEquals(113, side(List(200) { "ball 0,0,0 r3 hollow" }.joinToString("; "), false))
        assertEquals(454, side("ring 0,0,0 r3 w2", false, zoom = 4f)) // most of it is not on the screen
        assertEquals(listOf(454, 908), listOf(side("box 0,0,0 2 red; ball 0,0,2 r1 blue", false), side("box 0,0,0 2 red; ball 0,0,2 r1 blue", true)))
    }

    @Test fun aLineGoesIntoThingsAndAFlatFloorHasAnEdge() {
        val bond = scene("ball -2,0,0 r1 red", "ball 2,0,0 r1 red", "line -2,0,0>2,0,0 w0.4 blue")
        fun hues(scene: Scene, eye: Eye, xs: List<Float>) = ScenePainter(scene, Extent(scene), thin = 2f).run {
            render(eye, SIZE, SIZE, 20f)
            xs.map { hue(pixels[SIZE / 2 * SIZE + screenX(Point(it, 0f, 0f)).toInt()], listOf(Hue.RED, Hue.BLUE)) }
        }
        assertEquals(listOf(Hue.RED, Hue.BLUE, Hue.BLUE, Hue.RED), hues(bond, Eye(0f, 0f), listOf(-1.5f, -0.8f, 0.8f, 1.5f)))
        assertEquals(listOf(Hue.BLUE, null), hues(scene("box 0,0,0 4x4x0 blue"), Eye(0f, 0f), listOf(0f, 2.5f)))
    }

    // Whatever the numbers in a reply, there is an end to what they make.
    @Test(timeout = 30_000) fun theLargestScenesStayWithinReason() {
        val random = Random(4)
        val numbers = listOf("0", "0.000001", "-0.5", "1", "2", "7", "-999", "999.999")
        repeat(40) {
            val kinds = listOf("ball", "box", "box", "line", "ring", "box hollow").shuffled(random).take(random.nextInt(1, 4))
            fun at() = List(3) { numbers.random(random) }.joinToString(",")
            val nodes = List(200) {
                when (val kind = kinds.random(random)) {
                    "line" -> parseSpace(Block("space", "", listOf("line ${at()}>${at()}")))
                    "ball", "ring" -> parseSpace(Block("space", "", listOf("$kind ${at()} r" + numbers.random(random))))
                    else -> parseSpace(Block("space", "", listOf("$kind ${at()} " + numbers.random(random))))
                }?.nodes.orEmpty()
            }.flatten().ifEmpty { return@repeat }
            val scene = Scene(listOf(SceneLine(true, nodes)))
            val extent = Extent(scene)
            assertTrue(extent.reach > 0 && extent.reach < 5000 && extent.fit(random.eye(), 200f, 180f) > 0)
            for (zoom in listOf(1, 4)) ScenePainter(scene, extent, thin = 3f).render(random.eye(), SIZE, SIZE, zoom * SIZE / 2 / extent.reach)
        }
    }

    @Test fun aSceneFitsFromEverySide() {
        val e = Extent(scene("box 0,0,0>2,2,1", "ball 5,1,0 r1", "line 0,0,0>0,0,4 w0.2"))
        assertEquals(Point(-0.1f, -0.1f, -1f) to Point(6f, 2f, 4.1f), e.low to e.high)
        val random = Random(3)
        repeat(50) { assertTrue(1 / e.fit(random.eye(), round = 1f, ends = 1f) <= e.reach + 0.001f) }
        val ball = Extent(scene("ball 3,3,3 r2"))
        assertEquals(2f, ball.reach, 0.001f)
        assertEquals(5f, ball.fit(Eye(0.3f, 0.4f), round = 20f, ends = 10f), 0.001f) // a line runs over the top of it
    }

    @Test fun whatIsBehindSomethingIsKnown() {
        val ball = space("ball 0,0,0")
        fun behind(yaw: Float, vararg rest: SceneLine, tilt: Float = 0f) = Scene(listOf(ball) + rest).let { all ->
            ScenePainter(all, Extent(all), thin = 1f).run {
                render(Eye(yaw, tilt), SIZE, SIZE, 8f)
                isBehind(all.nodes[0], all.nodes[0].points[0])
            }
        }
        assertEquals(listOf(true, false, false), listOf(0f, 1.5f, 3.1f).map { behind(it, space("box 0,-3,0", "box 0,0,0 3 hollow")) })
        val road = space("line -3,0,0>3,0,0 w1")
        for (yaw in listOf(0f, 0.7f)) for (isHidden in listOf(true, false)) Scene(listOf(road, space(if (isHidden) "box 0,-3,0 9x1x3" else "box 0,3,0 9x1x3"))).let { all ->
            ScenePainter(all, Extent(all), thin = 1f).run {
                render(Eye(yaw, 0.2f), SIZE, SIZE, 12f)
                assertEquals(isHidden, isBehind(all.nodes[0], Point(0f, 0f, 0f)))
            }
        }
        val cell = voxels("8x1 z0", "4.#")
        assertEquals(false, behind(1.5f, cell, tilt = 0.1f)) // the eye is on the left, the cell on the right
        assertEquals(true, behind(-1.65f, cell, tilt = 0.1f))
    }

    @Test fun aNameIsWrittenOnItsOwnBox() {
        val house = Scene(listOf("box 0,0,0.5 4x3x1", "box 0,0,1.5 4x3x1", "box 0,0,2.1 4.4x3.4x0.2", "box 0,-1.5,0.4 0.6x0.1x0.8", "box 0,0,0.5 1x1x0.5").map { space(it) })
        val (ground, upper, roof, door, inside) = house.nodes
        for (yaw in listOf(-0.6f, -0.3f, 0.3f, 0.6f)) for (tilt in listOf(0.2f, 0.5f)) for (isStill in listOf(false, true)) ScenePainter(house, Extent(house), thin = 1f).run {
            render(Eye(yaw, tilt), SIZE, SIZE, 24f, isStill = isStill)
            val names = listOf(roof, upper, ground).map { openSide(it)!!.at }
            assertEquals(names, names.sortedBy { screenY(it) }) // from the top down, each on its own floor
            assertEquals(2.2f, names[0].z, 0.001f)
            assertEquals(listOf(1.5f, 0.5f), names.drop(1).map { it.z })
            assertTrue(names[2].y != -1.5f) // the door is in front of that side
            assertTrue(openSide(door)!!.room < openSide(upper)!!.room)
            assertEquals(null, openSide(inside))
            for (edgeOn in listOf(Eye(yaw, 1.5707964f), Eye(0.001f, tilt), Eye(yaw, 0.001f))) {
                render(edgeOn, SIZE, SIZE, 40f)
                assertEquals(null, openSide(inside))
            }
            render(Eye(yaw, tilt), SIZE, SIZE, 400f) // the walls are off the screen
            for (box in house.nodes) openSide(box)?.let { assertTrue(hypot(screenX(it.at) - SIZE / 2, screenY(it.at) - SIZE / 2) <= SIZE / 2 + 1) }
        }
    }
}
