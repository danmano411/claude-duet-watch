package app.duetwatch.wear

import app.duetwatch.shared.Block
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.SceneLine
import app.duetwatch.shared.Shape
import app.duetwatch.shared.parseSpace
import app.duetwatch.shared.parseVoxels
import app.duetwatch.wear.ui.Cells
import app.duetwatch.wear.ui.Extent
import app.duetwatch.wear.ui.Eye
import app.duetwatch.wear.ui.Faces
import app.duetwatch.wear.ui.Order
import app.duetwatch.wear.ui.isBehind
import app.duetwatch.wear.ui.pieces
import app.duetwatch.wear.ui.plus
import app.duetwatch.wear.ui.times
import kotlin.math.abs
import kotlin.math.floor
import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SceneGeometryTest {
    private fun scene(vararg items: String) = Scene(listOf(parseSpace(Block("space", "3d", items.toList()))!!))
    private fun Random.eye() = Eye(nextFloat() * 6.3f, (nextFloat() - 0.5f) * 3.1f)

    /** The point [at] of the scene, moved towards the eye until it is out of the scene, and then back by [i] small steps. */
    private fun ray(at: Point, eye: Eye, i: Int) = at + eye.near * (12f - i * 0.05f)

    // Whatever is painted last where two boxes meet on the screen is the nearer one, a wide floor and a small box alike.
    @Test fun theNearerBoxIsPaintedLater() {
        val random = Random(1)
        repeat(200) {
            // Boxes that touch and never overlap: a block cut in two again and again.
            var boxes = listOf(Point(0f, 0f, 0f) to Point(6f, 6f, 6f))
            repeat(4) {
                boxes = boxes.flatMap { (a, b) ->
                    val cut = random.nextFloat() * 0.8f + 0.1f
                    when (random.nextInt(3)) {
                        0 -> (a.x + (b.x - a.x) * cut).let { listOf(a to b.copy(x = it), a.copy(x = it) to b) }
                        1 -> (a.y + (b.y - a.y) * cut).let { listOf(a to b.copy(y = it), a.copy(y = it) to b) }
                        else -> (a.z + (b.z - a.z) * cut).let { listOf(a to b.copy(z = it), a.copy(z = it) to b) }
                    }
                }
            }
            val nodes = boxes.filter { random.nextInt(3) > 0 }.map { (a, b) -> Node(Shape.BOX, listOf(a, b)) }.ifEmpty { return@repeat }
            val pieces = pieces(Scene(listOf(SceneLine(true, nodes))), reach = 6f)
            val eye = random.eye()
            val order = Order(pieces).from(eye).toList()
            assertEquals(pieces.indices.toList(), order.sorted())
            repeat(20) {
                val at = Point(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6)
                val hits = (0..480).map { ray(at, eye, it) }.mapNotNull { p -> pieces.indices.firstOrNull { i -> pieces[i].let { p.x > it.a.x && p.x < it.b.x && p.y > it.a.y && p.y < it.b.y && p.z > it.a.z && p.z < it.b.z } } }.distinct()
                assertEquals(hits, hits.sortedByDescending { order.indexOf(it) })
            }
        }
    }

    @Test fun theSidesOfCellsAreInOrderAndHiddenOnesLeftOut() {
        val solid = Cells(Scene(listOf(parseVoxels(Block("voxels", "8x8 z0-7", List(8) { "8#" }))!!)))
        assertEquals(3 * 64, Faces(solid, top = 7).from(7).size)
        assertEquals(64 + 2 * 8 * 3, Faces(solid, top = 2).from(7).size) // with the layers above taken off
        val random = Random(2)
        repeat(100) {
            val layers = (0..5).flatMap { z -> listOf("z$z") + List(6) { List(6) { if (random.nextInt(3) == 0) "#" else "." }.joinToString("") } }
            val cells = Cells(Scene(listOf(parseVoxels(Block("voxels", "6x6", layers)) ?: return@repeat)))
            val eye = random.eye()
            val order = Faces(cells, top = 5).from(eye.octant).map { Triple(Faces.x(it), Faces.y(it), Faces.z(it)) }.distinct()
            repeat(20) {
                val at = Point(random.nextFloat() * 6, random.nextFloat() * 6, random.nextFloat() * 6)
                val hits = (0..480).map { i -> ray(at, eye, i).let { Triple(floor(it.x).toInt(), floor(it.y).toInt(), floor(it.z).toInt()) } }.distinct().filter { (x, y, z) -> cells[x, y, z] >= 0 }
                assertTrue(hits.isEmpty() || hits.first() in order) // the one that is seen
                val seen = hits.filter { it in order }
                assertEquals(seen, seen.sortedByDescending { order.indexOf(it) })
            }
        }
    }

    @Test fun aLineStopsAtTheSurfaceOfWhatItGoesInto() {
        val bond = pieces(scene("ball 0,0,0 r1", "box 5,0,0 2x2x2", "line 0,0,0>5,0,0"), reach = 4f).filter { it.node.shape == Shape.LINE }
        assertEquals(1f, bond.first().a.x, 0.001f)
        assertEquals(4f, bond.last().b.x, 0.001f)
        assertTrue(bond.size > 3)
        val outline = pieces(scene("box 0,0,0 hollow", "box 0,0,0"), reach = 4f).filter { !it.isBox }
        assertEquals(12f, outline.map { p -> abs(p.a.x - p.b.x) + abs(p.a.y - p.b.y) + abs(p.a.z - p.b.z) }.sum(), 0.001f) // round its own box, all of it is there
    }

    // Whatever the numbers in a reply, there is an end to what they make.
    @Test(timeout = 20_000) fun theLargestScenesStayWithinReason() {
        val random = Random(4)
        val numbers = listOf("0", "0.000001", "-0.5", "1", "2", "7", "-999", "999.999")
        repeat(100) {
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
            val pieces = pieces(scene, extent.reach)
            assertTrue("${pieces.size}", pieces.size <= 4200)
            assertTrue(pieces.all { p -> listOf(p.a, p.b).all { it.x.isFinite() && it.y.isFinite() && it.z.isFinite() } })
            assertEquals(pieces.size, Order(pieces).from(random.eye()).distinct().size)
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
        val all = scene("ball 0,0,0", "box 0,-3,0", "box 9,0,0 hollow")
        val solids = all.nodes.filter { !it.hollow }
        fun behind(yaw: Float, cells: Cells? = null) = isBehind(all.nodes[0], all.nodes[0].points[0], Eye(yaw, 0f), 9f, solids, cells)
        assertEquals(listOf(true, false), listOf(0f, 1.5f).map { behind(it) })
        val cell = Cells(Scene(listOf(parseVoxels(Block("voxels", "8x1", listOf("4.#")))!!)))
        assertEquals(false, behind(1.5f, cell)) // the eye is on the left, the cell on the right
        assertEquals(true, isBehind(all.nodes[0], Point(0.5f, 0.5f, 0.5f), Eye(-1.5708f, 0f), 9f, emptyList(), cell))
    }
}
