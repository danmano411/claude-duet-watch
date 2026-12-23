package app.duetwatch.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class LinksTest {
    private fun labels(text: String) = links(text).map { it.label }

    @Test fun aBareHttpsUrlWithoutItsPunctuation() {
        assertEquals(
            listOf(Link("https://www.example.com/a?b=1", "example.com")),
            links("See (https://www.example.com/a?b=1)."),
        )
        assertEquals(listOf("https://a.io", "https://b.io/x"), links("https://a.io, then https://b.io/x!? done").map { it.url })
        assertEquals(listOf("https://a.io/Duet_(music)"), links("(see https://a.io/Duet_(music)).").map { it.url })
    }

    @Test fun theLabelIsWhereTheLinkOpens() {
        assertEquals(listOf("evil.com"), labels("https://user@evil.com/"))
        assertEquals(listOf("evil.com"), labels("https://bank.com:pw@EVIL.com:8443/login"))
        assertEquals(listOf("evil.com"), labels("https://evil.com#@bank.com"))
        // A browser reads a backslash as a slash, other code does not: no chip rather than a wrong name.
        assertEquals(emptyList<String>(), labels("https://evil.com\\@bank.com"))
        // Look-alike letters show as what they really are.
        assertEquals(listOf("xn--pple-43d.com"), labels("https://\u0430pple.com"))
        // A long host keeps its end, which says whose it is.
        assertEquals(listOf("\u2026ccount.evil-example.net"), labels("https://paypal.com.login.account.evil-example.net/"))
    }

    @Test fun otherSchemesNeverMatch() {
        assertEquals(emptyList<Link>(), links("http://a.com javascript:alert(1) intent://scan/#Intent;S.u=https://a.com;end https:// https://."))
    }

    @Test fun duplicatesOnceAndAtMostThree() {
        assertEquals(listOf("a.io", "b.io", "c.io"), labels("https://a.io https://a.io https://b.io https://c.io https://d.io"))
    }

    @Test fun speechSaysTheHostInPlaceOfTheUrl() {
        assertEquals("Read docs.example.com. Then stop.", spoken("Read https://www.docs.example.com/a/b?c=d. Then stop."))
        assertEquals("http://a.com stays", spoken("http://a.com stays"))
    }
}
