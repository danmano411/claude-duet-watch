package app.duetwatch.mobile

import android.net.Uri
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Status
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class RouteTest {
    private val stored = listOf(
        ChatMessage("pending", "finish me", true, 1L, Status.NEEDS_PHONE),
        ChatMessage("done", "sent already", true, 2L, Status.SENT),
        ChatMessage("theirs", "from duet", false, 3L, Status.NEEDS_PHONE),
    )

    private fun r(uri: String?) = route(uri?.let(Uri::parse), stored)

    @Test fun openIsRecognised() = assertEquals(Route.Open, r("duetwatch://open"))

    @Test fun shareOfPendingUserMessageCarriesStoredText() =
        assertEquals(Route.Share("finish me"), r("duetwatch://share?id=pending"))

    @Test fun shareIgnoresUnknownReceivedAndAlreadySentIds() {
        assertEquals(Route.Missing, r("duetwatch://share?id=nope"))
        assertEquals(Route.Missing, r("duetwatch://share?id=done"))
        assertEquals(Route.Missing, r("duetwatch://share?id=theirs"))
        assertEquals(Route.Ignore, r("duetwatch://share"))
    }

    @Test fun otherSchemesAndHostsAreIgnored() {
        assertEquals(Route.Ignore, r(null))
        assertEquals(Route.Ignore, r("https://open"))
        assertEquals(Route.Ignore, r("duetwatch://other"))
        assertEquals(Route.Ignore, r("duetwatch://share?text=hello"))
    }
}
