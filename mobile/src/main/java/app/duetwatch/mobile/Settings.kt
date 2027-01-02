package app.duetwatch.mobile

import android.content.Context
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Status

class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var duetPackage: String?
        get() = prefs.getString(KEY_PACKAGE, null)
        set(value) = prefs.edit().putString(KEY_PACKAGE, value).apply()

    /** Messages go to Duet marked as read on the watch, see [WatchInstructions]. */
    var watchReplies: Boolean
        get() = prefs.getBoolean(KEY_WATCH_REPLIES, false)
        set(value) = prefs.edit().putBoolean(KEY_WATCH_REPLIES, value).apply()

    /** The [WatchInstructions.VERSION] Duet's share screen was last opened with; whether it was sent is not known. */
    var instructionsSent: Int
        get() = prefs.getInt(KEY_INSTRUCTIONS_SENT, 0)
        set(value) = prefs.edit().putInt(KEY_INSTRUCTIONS_SENT, value).apply()

    /** The one channel the watch writes to and reads from. Duet's main channel until the user picks another. */
    var channel: Channel
        get() = Channel(prefs.getString(KEY_CHANNEL_ID, null).orEmpty(), prefs.getString(KEY_CHANNEL_NAME, null).orEmpty())
        set(value) = prefs.edit().putString(KEY_CHANNEL_ID, value.id).putString(KEY_CHANNEL_NAME, value.name).apply()

    /** The channels to pick from besides the main one: those that have posted a notification. */
    val channels: List<Channel>
        get() = prefs.getStringSet(KEY_CHANNELS, null).orEmpty()
            .map { Channel(it.substringBefore(' '), it.substringAfter(' ')) }.sortedBy { it.name.lowercase() }

    /** Keeps [seen] to pick from, under the name it has now. */
    fun remember(seen: Channel) {
        if (seen.name == MAIN) return
        if (channel.id == seen.id && channel != seen) channel = seen
        if (seen in channels) return
        val all = channels.filterNot { it.id == seen.id } + seen
        prefs.edit().putStringSet(KEY_CHANNELS, all.mapTo(HashSet()) { "${it.id} ${it.name}" }).apply()
    }

    /** Whether a notification from [from] is for the watch. Null, a notification that does not say, is not. */
    fun isWatched(from: Channel?): Boolean =
        from != null && if (channel.name == MAIN) from.name == MAIN else from.id == channel.id

    /** Another Duet app has other channels. */
    fun forgetChannels() = prefs.edit().remove(KEY_CHANNEL_ID).remove(KEY_CHANNEL_NAME).remove(KEY_CHANNELS).apply()

    /** When each message that went out and has since left the thread was sent, by its id. Ids and times only, no text. */
    val sentBefore: Map<String, Long>
        get() = prefs.getStringSet(KEY_SENT, null).orEmpty().associate { it.substringAfter(' ') to it.substringBefore(' ').toLong() }

    /** Keeps which of the [dropped] messages went out, so a retry of one is not sent again. One that Duet refused may be. */
    fun rememberSent(dropped: List<ChatMessage>) {
        val sent = dropped.filter { it.status == Status.SENT }.associate { it.id to it.timeMillis }
        val all = (sentBefore - dropped.mapTo(HashSet()) { it.id } + sent).entries.sortedBy { it.value }.takeLast(Protocol.MAX_MESSAGES)
        prefs.edit().putStringSet(KEY_SENT, all.mapTo(HashSet()) { "${it.value} ${it.key}" }).apply()
    }

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_UPDATE_CHECK, 0)
        set(value) = prefs.edit().putLong(KEY_UPDATE_CHECK, value).apply()

    private companion object {
        const val KEY_PACKAGE = "duetPackage"
        const val KEY_CHANNEL_ID = "channelId"
        const val KEY_CHANNEL_NAME = "channelName"
        const val KEY_CHANNELS = "channels"
        const val KEY_SENT = "sentBefore"
        const val KEY_UPDATE_CHECK = "lastUpdateCheck"
        const val KEY_WATCH_REPLIES = "watchReplies"
        const val KEY_INSTRUCTIONS_SENT = "instructionsSent"
    }
}
