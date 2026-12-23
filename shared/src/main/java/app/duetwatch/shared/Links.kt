package app.duetwatch.shared

import java.net.IDN

/** [url] as it is opened, [label]: the host it opens, short enough for a chip. */
data class Link(val url: String, val label: String)

private const val MAX_LINKS = 3
private const val MAX_LABEL = 24
private const val TRAILING = ".,;:!?)"

// Only at the start or after a space, bracket or quote, so a URL inside another one is not picked out.
private val HTTPS = Regex("""(?<![^\s(\[<"'])https://[^\s<>"]+""")

/** Without the punctuation of the sentence around it. A closing bracket stays when the URL opened it. */
private fun trimmed(url: String): String {
    var end = url.length
    while (url[end - 1] in TRAILING && !(url[end - 1] == ')' && url.take(end).let { u -> u.count { it == '(' } >= u.count { it == ')' } })) end--
    return url.take(end)
}

/** Who the URL goes to, or null when that cannot be said for certain. */
private fun host(url: String): String? {
    // A browser reads "\" as "/", other code does not: such a URL is no link.
    if ('\\' in url) return null
    val name = url.removePrefix("https://").takeWhile { it !in "/?#" }.substringAfterLast('@').substringBefore(':')
    // Look-alike letters are shown encoded.
    val ascii = runCatching { IDN.toASCII(name).lowercase() }.getOrNull() ?: return null
    return ascii.removePrefix("www.").takeIf { h -> h.any { it.isLetterOrDigit() } && h.all { it.isLetterOrDigit() || it in ".-_" } }
}

/** The https links in [text], each once, at most [MAX_LINKS]. */
fun links(text: String): List<Link> = HTTPS.findAll(text)
    .map { trimmed(it.value) }
    .distinct()
    .mapNotNull { url ->
        // A long host loses its start: its end says whose it is.
        host(url)?.let { Link(url, if (it.length <= MAX_LABEL) it else "…" + it.takeLast(MAX_LABEL - 1)) }
    }
    .take(MAX_LINKS)
    .toList()

/** [text] as it is read aloud: a link is its host. */
fun spoken(text: String): String = HTTPS.replace(text) { m ->
    val url = trimmed(m.value)
    (host(url) ?: url) + m.value.substring(url.length)
}
