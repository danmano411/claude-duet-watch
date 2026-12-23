package app.duetwatch.mobile

import org.junit.Assert.assertTrue
import org.junit.Test

class WatchInstructionsTest {
    @Test fun theNoteStaysShortAndNamesTheSign() {
        assertTrue(WatchInstructions.TEXT.length < 900)
        assertTrue("\u231A" in WatchInstructions.TEXT)
        // It is sent as it is, so it must not look like a marked watch message itself.
        assertTrue(!WatchInstructions.TEXT.trimEnd().endsWith("\u231A"))
    }
}
