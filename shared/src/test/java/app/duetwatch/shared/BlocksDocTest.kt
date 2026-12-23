package app.duetwatch.shared

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Test

class BlocksDocTest {
    /** Every example in the public description of the format is drawn as it is written. */
    @Test fun eachKindHasAnExampleThatParses() {
        val examples = File("../docs/blocks.md").readLines().map { it.trim() }.filter { it.startsWith("[[") && "<" !in it }
        val drawn = examples.map { (parts(it).single() as Part.Drawn).block.kind }
        assertEquals(KINDS.keys, drawn.toSet())
    }
}
