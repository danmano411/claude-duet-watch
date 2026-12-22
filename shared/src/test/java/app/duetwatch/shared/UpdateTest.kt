package app.duetwatch.shared

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateTest {
    @Test
    fun aLaterVersionIsNewerAndNothingElseIs() {
        assertTrue(Update.newer("0.2.1", "0.2.0"))
        assertTrue(Update.newer("v0.10.0", "0.9.9"))
        assertTrue(Update.newer("1.0", "0.9.9"))
        assertFalse(Update.newer("0.2.0", "0.2.0"))
        assertFalse(Update.newer("0.2", "0.2.0"))
        assertFalse(Update.newer("0.1.9", "0.2.0"))
        assertFalse(Update.newer("", "0.2.0"))
        assertFalse(Update.newer("0.3.0-beta", "0.2.0"))
        assertFalse(Update.newer("0.3.0", "unknown"))
    }
}
