package app.duetwatch.mobile

import android.content.Context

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

    var lastUpdateCheck: Long
        get() = prefs.getLong(KEY_UPDATE_CHECK, 0)
        set(value) = prefs.edit().putLong(KEY_UPDATE_CHECK, value).apply()

    private companion object {
        const val KEY_PACKAGE = "duetPackage"
        const val KEY_UPDATE_CHECK = "lastUpdateCheck"
        const val KEY_WATCH_REPLIES = "watchReplies"
        const val KEY_INSTRUCTIONS_SENT = "instructionsSent"
    }
}
