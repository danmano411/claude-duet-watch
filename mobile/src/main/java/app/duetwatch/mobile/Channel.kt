package app.duetwatch.mobile

/** The name of Duet's main channel, which Duet calls Everything. No other channel has an empty name. */
const val MAIN = ""

/** One of Duet's channels, as its notifications name it. */
data class Channel(val id: String, val name: String) {
    val title get() = name.ifEmpty { "Everything" }
}
