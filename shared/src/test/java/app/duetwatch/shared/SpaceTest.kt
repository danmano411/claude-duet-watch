package app.duetwatch.shared

import kotlin.random.Random
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpaceTest {
    private fun parse(line: String) = (parts(line).single() as? Part.Drawn)?.value as SceneLine?
    private fun node(item: String, dimensions: Int = 2) = parse("[[space ${dimensions}d: $item]]")?.nodes?.single()
    private fun assertText(vararg blocks: String) = blocks.forEach { assertEquals(listOf(Part.Prose(it)), parts(it)) }

    /** The cells of a flat grid as rows from the top, each by the first letter of its color. */
    private fun SceneLine.picture(z: Int = 0) = (grid!!.height - 1 downTo 0).map { y ->
        (0 until grid!!.width).map { x -> bars.lastOrNull { x in it.columns && y == it.y && z in it.layers }?.hue?.name?.first() ?: '.' }.joinToString("")
    }

    @Test fun eachShapeWithItsWords() {
        val low = Point(-1f, -0.5f, -0.5f)
        assertEquals(
            SceneLine(
                is3d = true,
                nodes = listOf(
                    Node(Shape.BOX, listOf(low, Point(1f, 0.5f, 0.5f)), hue = Hue.BLUE),
                    Node(Shape.BALL, listOf(Point(3f, 1f, 0f)), radius = 0.25f, hue = Hue.RED, hollow = true, width = 0.1f),
                    Node(Shape.LINE, listOf(Point(0f, 0f, 0f), Point(3f, 1f, 0f), Point(3f, 1f, -2.5f)), width = 0.1f, label = "x = 3 axis"),
                    Node(Shape.RING, listOf(Point(0f, 0f, 1f)), radius = 2f),
                ),
            ),
            parse("[[space 3d: box 0,0,0 2x1x1 blue | sphere 3,1,0 r0.25 hollow w0.1 red | line 0,0,0>3,1,0>3,1,-2.5 w0.1 = x = 3 axis | ring 0,0,1 r2]]"),
        )
    }

    @Test fun aBoxIsAMiddleAndSidesOrTwoCorners() {
        fun box(vararg xy: Float) = xy.toList().chunked(2) { Point(it[0], it[1]) }
        assertEquals(box(0f, 0f, 4f, 3f), node("box 2,1.5 4x3")!!.points)
        assertEquals(box(0f, 0f, 4f, 3f), node("box 4,0>0,3")!!.points)
        assertEquals(box(0f, 0f, 2f, 2f), node("box 1,1 2")!!.points)
        assertEquals(box(0.5f, 0.5f, 1.5f, 1.5f), node("box 1,1")!!.points)
        assertEquals(Point(1f, 1f, 0f), node("box 0,0,0 2x2x0", 3)!!.points[1]) // a floor
    }

    @Test fun whatIsMeantIsReadHoweverItIsSpaced() {
        val ball = Node(Shape.BALL, listOf(Point(1f, -2f)), radius = 0.5f, hue = Hue.GRAY, label = "Home")
        for (item in listOf("dot 1,-2 gray = Home", "Dot 1, -2 r0.5 grey = Home", "circle (1, −2) r=.5 Gray = Home", "gray ball r 0.5 1,-2 =  Home")) assertEquals(item, ball, node(item))
        assertEquals(node("line 0,0>1,1 w0.2"), node("line 0,0 -> 1,1 w=0.2"))
        assertEquals(node("box 0,0 2x1"), node("box 0,0 2×1"))
        assertEquals(true, parse("[[space: dot 0,0,0]]")!!.is3d) // the numbers say it
    }

    @Test fun aNodeThatMakesNoSenseLeavesItsLineAsText() {
        for (item in listOf(
            "dot", "0,0", "blob 0,0", "dot 0", "dot 0,0,0", "dot 0,0,0,0", "dot 0,0 chartreuse", "dot 0,0 red blue", "dot 0,0 r0", "dot 0,0 r-1", "dot 0,0 r", "dot 0,0 2x2",
            "box 0,0 2x2x2", "box 0,0 0x2", "box 0,0>0,3", "box 0,0>1,1 2x2", "box 0,0 r1", "box 0,0 -1x2", "ring 0,0>1,1", "line 0,0", "line 0,0>0,0", "line 0,0>1,1 hollow",
            "line 0,0>1,1,1", "dot 0,0 =", "dot NaN,0", "dot 1e9,0", "dot Infinity,0", "dot 1000,0", "dot 0,0 hollow w11", "dot 0,0 5",
        )) assertText("[[space 2d: dot 1,1 | $item]]")
        assertText("[[space 3d: dot 0,0]]", "[[space 2d: dot 0,0,0]]", "[[space: dot 0,0 | dot 0,0,0]]", "[[space 4d: dot 0,0]]", "[[space 2d 3/2: dot 0,0]]", "[[space house: dot 0,0]]")
    }

    @Test fun aSceneHasAtMostTwoHundredShapes() {
        fun dots(n: Int) = "[[space 2d: ${List(n) { "dot $it,0" }.joinToString(" | ")}]]"
        assertEquals(MAX_SHAPES, parse(dots(MAX_SHAPES))!!.nodes.size)
        assertText(dots(MAX_SHAPES + 1))
        assertText("[[space 2d: line ${List(MAX_SHAPES + 2) { "$it,0" }.joinToString(">")}]]") // each stretch counts
    }

    @Test fun aPictureIsItsRowsFromTheTop() {
        val heart = listOf(".RR..RR.", "RRRRRRRR", "RRRRRRRR", ".RRRRRR.", "..RRRR..", "...RR...", "........", "........")
        assertEquals(heart, parse("[[pixels 8x8 red: .2#2.2#. | 8# | 8# | 1.6#1. | 2.4#2. | 3.2#3.]]")!!.picture())
        assertEquals(heart, parse("[[pixels 8x8 red: .##..##|8#|8#|.6#|2.4#9.|3.2#|.|.]]")!!.picture()) // empty cells at the end make no difference
        assertEquals(listOf("W."), parse("[[pixels 2x1: #]]")!!.picture())
    }

    @Test fun signsCanStandForColors() {
        assertEquals(listOf("RRO", "OGR"), parse("[[pixels 3x2 red o=orange g=Green: 2#o | og#]]")!!.picture())
        assertText("[[pixels 3x2 o=orange: 2#o]]", "[[pixels 3x2 red blue: #]]", "[[pixels 3x2 o=mauve: o]]", "[[pixels 3x2 .=red: 2.]]", "[[pixels 3x2 red: x]]")
    }

    @Test fun rowsAndLayersSayWhereTheyGo() {
        assertEquals(listOf("...", "...", "R..", "RR."), parse("[[pixels 3x4 row3 red: # | 2#]]")!!.picture())
        val tree = parse("[[voxels 3x3 z0-1 brown g=green: . | .# | z2 | 3g | row3 | g | z=3 row 2 | .g]]")!!
        assertEquals(listOf("...", ".B.", "..."), tree.picture(z = 0))
        assertEquals(tree.picture(z = 0), tree.picture(z = 1))
        assertEquals(listOf("GGG", "...", "G.."), tree.picture(z = 2))
        assertEquals(listOf("...", ".G.", "..."), tree.picture(z = 3))
        assertEquals(tree, parse("[[voxels 3d 3x3 brown g=green: z0-1|.|.#|z2|3g|row3|g|z3 row2 .g]]"))
    }

    @Test fun aGridThatMakesNoSenseStaysText() = assertText(
        "[[pixels red: #]]", "[[pixels 33x8: #]]", "[[pixels 0x8: #]]", "[[pixels 8x8x8: #]]", "[[pixels 8x8 z1: #]]", "[[pixels 8x8 3d: #]]", "[[pixels 8x8 big: #]]",
        "[[pixels 4x4: 5#]]", "[[pixels 4x4: 4.#]]", "[[pixels 4x2: # | # | #]]", "[[pixels 4x4 row5: #]]", "[[pixels 4x4 row0: #]]", "[[pixels 4x4: 3]]", "[[pixels 4x4: #3]]", "[[pixels 4x4: . | .]]",
        "[[voxels 4x4x2 z2: #]]", "[[voxels 4x4 z32: #]]", "[[voxels 4x4 z3-1: #]]", "[[voxels 4x4 z99999999999: #]]",
    )

    // Two emoji can begin with the same half.
    @Test fun aSignIsAllOfAnEmoji() {
        assertEquals(Hue.RED, parse("[[pixels 8x1 \uD83D\uDFE5=red: 2\uD83D\uDFE5]]")!!.bars[0].hue)
        assertText("[[pixels 8x1 \uD83D\uDFE5=red: 2\uD83D\uDFE6]]")
    }

    @Test fun aDrawingHasAtMostFourThousandCells() {
        val layer = List(32) { "32#" }.joinToString("|")
        assertEquals(MAX_CELLS, parse("[[voxels 32x32 z0-3: $layer]]")!!.bars.sumOf { it.size })
        assertText("[[voxels 32x32 z0-4: $layer]]")
    }

    // What comes is not only ours to write: no line may crash, take long, or get past the caps.
    @Test(timeout = 20_000) fun nothingGetsPastTheCaps() {
        val words = listOf(
            "space", "pixels", "voxels", "2d", "3d", ":", ": ", " | ", "|", " ", ",", ">", "x", "r", "w", "z", "row", "box", "line", "dot", "ring", "hollow", "red", "=", " = ", "#", ".", "-", "/",
            "0", "1", "8", "32", "99", "999", "0.5", "NaN", "8x8", "0,0", "1,2,3", "z0-31", "32#", "1/2", "\u2060", "é", "\uD83D\uDFE5",
        )
        val random = Random(1)
        repeat(100_000) {
            val text = "[[" + listOf("space", "pixels", "voxels").random(random) + " " + List(random.nextInt(1, 14)) { words.random(random) }.joinToString("") + "]]"
            val line = (parts(text).first() as? Part.Drawn)?.value as? SceneLine ?: return@repeat
            assertTrue(text, line.nodes.size <= MAX_SHAPES && line.bars.sumOf { it.size } <= MAX_CELLS && line.nodes.size + line.bars.size > 0)
            assertTrue(text, line.nodes.flatMap { it.points }.all { p -> listOf(p.x, p.y, p.z).all { it in -1500f..1500f } })
            assertTrue(text, line.bars.all { it.columns.last < line.grid!!.width && it.y in 0 until line.grid!!.height && it.layers.last < MAX_SIDE })
        }
        for (long in listOf(" ", "0", ",", ">0,0", "r ", "9#", "# ", "z0 ", "- ")) for (kind in listOf("space 2d: line 0,0", "pixels 8x8: ", "pixels ")) parts("[[$kind${long.repeat(20_000)}: x]]")
    }

    private fun part(n: Int, of: Int, shape: String = "dot $n,0") = parse("[[space 2d $n/$of: $shape]]")!!

    @Test fun theLinesOfOneAnswerAreOneScene() {
        val tree = listOf("[[voxels 8x8 z0 brown 1/3: #]]", "[[voxels 8x8x5 z1 green 2/3: #]]", "[[space 3d 3/3: dot 4,4,6 = Star]]").map { parse(it)!! }
        val scene = mergeScenes(tree + tree[0], tapped = 3) // one came twice
        assertEquals(tree, scene.lines)
        assertEquals(Grid(8, 8, 5), scene.grid)
        assertEquals(null, scene.missing)
        assertEquals("8 by 8 by 5 voxel drawing. White, brown, green. Star.", scene.spoken())
        assertEquals("1 of 3 parts", mergeScenes(tree.takeLast(1), tapped = 0).missing)
        assertEquals("2D scene, 1 shape. Incomplete, 1 of 2 parts. White.", mergeScenes(listOf(part(1, 2)), tapped = 0).spoken())
        assertEquals(null, mergeScenes(listOf(parse("[[space: dot 0,0]]")!!), tapped = 0).missing) // nobody said how many
    }

    @Test fun linesThatDoNotAgreeAreScenesOfTheirOwn() {
        val flat = parse("[[pixels 8x8: #]]")!!
        val others = listOf("[[voxels 8x8: #]]", "[[pixels 16x16: #]]", "[[space 3d: dot 0,0,0]]").map { parse(it)!! }
        for (other in others) assertEquals(listOf(listOf(flat), listOf(other)), (0..1).map { mergeScenes(listOf(flat, other), it).lines })
        // Two pictures in one answer, told apart by their numbers.
        val two = listOf(part(1, 2), part(2, 2), part(1, 2, "ring 0,0"), part(2, 2, "ring 5,5"), part(1, 3))
        assertEquals(listOf(two.take(2), two.take(2), two.subList(2, 4), two.subList(2, 4), two.takeLast(1)), two.indices.map { mergeScenes(two, it).lines })
        // Before and after, with the same first part.
        val same = listOf(part(1, 2), part(2, 2), part(1, 2), part(2, 2, "ring 5,5"))
        assertEquals(listOf(same.take(2), same.take(2), same.takeLast(2), same.takeLast(2)), same.indices.map { mergeScenes(same, it).lines })
        // A heart and a smiley without numbers; layers that only stand on each other are one.
        val pictures = listOf("[[pixels 8x8 red: 8#]]", "[[pixels 8x8 yellow: 2.4#]]").map { parse(it)!! }
        assertEquals(pictures.map { listOf(it) }, (0..1).map { mergeScenes(pictures, it).lines })
        val house = listOf("[[voxels 8x8 z0-1 brown: 8#]]", "[[voxels 8x8 z2 red: 8#]]").map { parse(it)!! }
        assertEquals(house, mergeScenes(house, 0).lines)
    }

    @Test fun theCapsHoldForTheWholeScene() {
        fun dots(y: Int) = parse("[[space 2d: ${List(120) { "dot $it,$y" }.joinToString(" | ")}]]")!!
        val lines = listOf(dots(0), dots(1))
        assertEquals(listOf(lines.take(1), lines.takeLast(1)), (0..1).map { mergeScenes(lines, it).lines })
        val layer = List(32) { "32#" }.joinToString("|")
        val slabs = listOf(0, 3, 6).map { parse("[[voxels 32x32 z$it-${it + 1}: $layer]]")!! }
        assertEquals(slabs.takeLast(1), mergeScenes(slabs, tapped = 2).lines)
    }

    @Test fun aLineSaysWhatItIs() {
        fun label(text: String) = blockLabel(parts(text).single() as Part.Drawn)
        assertEquals("3D scene, 2 shapes", label("[[space 3d: dot 0,0,0 | line 0,0,0>1,1,1>2,2,2]]"))
        assertEquals("2D scene, 1 shape, part 2 of 4", label("[[space 2d 2/4: dot 0,0]]"))
        assertEquals("16 by 9 pixel drawing", label("[[pixels 16x9: #]]"))
        assertEquals("8 by 8 by 4 voxel drawing, part 1 of 2", label("[[voxels 1/2 8x8x4: #]]"))
    }

    @Test fun shapesAndGridsOpenOneScreen() {
        val texts = listOf("[[voxels 8x8: #]]", "[[graph: a > b]]", "[[space 3d: dot 4,4,6 = Star]] [[voxels 8x8 z1: #]]")
        val thread = texts.mapIndexed { i, text -> ChatMessage("$i", text, false, 0L, Status.RECEIVED) }
        assertEquals(listOf("space", "space"), thread[2].drawings.map { it.screen })
        val drawing = thread.drawing("2", "space", nth = 1)!!
        assertEquals(3 to 2, drawing.values.size to drawing.tapped)
    }
}
