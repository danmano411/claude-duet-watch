package app.duetwatch.mobile

import app.duetwatch.shared.KINDS
import app.duetwatch.shared.Part
import app.duetwatch.shared.parts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchInstructionsTest {
    @Test fun theNoteStaysShortAndNamesTheSign() {
        assertTrue(WatchInstructions.TEXT.length < 2_200)
        assertTrue("\u231A" in WatchInstructions.TEXT)
        // It is sent as it is, so it must not look like a marked watch message itself.
        assertTrue(!WatchInstructions.TEXT.trimEnd().endsWith("\u231A"))
    }

    // Duet copies the form of the examples, so each has to be one the watch draws, and one that reaches it whole.
    @Test fun everyExampleInTheNoteParses() {
        val examples = Regex("""\[\[.*?\]\]""").findAll(WatchInstructions.TEXT).map { it.value }.toList()
        assertEquals(KINDS.keys, examples.map { (parts(it).single() as Part.Drawn).block.kind }.toSet())
        examples.forEach { assertTrue(it, it.length < 160) }
    }
}
