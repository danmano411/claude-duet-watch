package app.duetwatch.mobile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class UpdaterTest {
    private val base = "https://github.com/danmano411/claude-duet-watch/releases/download/v0.2.1"

    private fun release(vararg assets: Pair<String, String>) =
        """{"tag_name":"v0.2.1","assets":[${assets.joinToString(",") { """{"name":"${it.first}","browser_download_url":"${it.second}"}""" }}]}"""

    @Test
    fun aReleaseGivesItsVersionAndBothApps() {
        val r = Updater.parse(release(
            "duet-watch-face-0.2.1.apk" to "$base/duet-watch-face-0.2.1.apk", // not an app: left alone
            "duet-watch-watch-0.2.1.apk" to "$base/duet-watch-watch-0.2.1.apk",
            "SHA256SUMS.txt" to "$base/SHA256SUMS.txt",
            "duet-watch-phone-0.2.1.apk" to "$base/duet-watch-phone-0.2.1.apk",
        ))
        assertEquals("0.2.1", r.version)
        assertEquals("$base/duet-watch-phone-0.2.1.apk", r.phoneUrl)
        assertEquals("$base/duet-watch-watch-0.2.1.apk", r.watchUrl)
    }

    @Test
    fun aMissingAppIsNullAndADownloadFromElsewhereIsRefused() {
        assertNull(Updater.parse(release()).phoneUrl)
        assertThrows(IllegalArgumentException::class.java) {
            Updater.parse(release("duet-watch-phone-0.2.1.apk" to "https://example.com/duet-watch-phone-0.2.1.apk"))
        }
        assertThrows(Exception::class.java) { Updater.parse("""{"message":"Not Found"}""") }
    }
}
