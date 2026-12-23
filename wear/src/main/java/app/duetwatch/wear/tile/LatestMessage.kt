package app.duetwatch.wear.tile

import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.prose
import app.duetwatch.shared.proseText
import app.duetwatch.shared.replyChips

/** Characters kept for the tile; the layout ellipsizes to 3 lines, this only keeps the proto small. */
const val TILE_MAX_CHARS = 160

/** Newest message from Duet (not from the user, nor only reply chips), cut to [TILE_MAX_CHARS], or null if there is none. */
fun PhoneState.latestDuetText(): String? {
    val text = messages.lastOrNull { !it.fromUser && (it.replyChips == null || it.prose.isNotBlank()) }?.proseText?.trim().orEmpty()
    if (text.isEmpty()) return null
    if (text.length <= TILE_MAX_CHARS) return text
    // Do not split a surrogate pair.
    val end = if (Character.isHighSurrogate(text[TILE_MAX_CHARS - 1])) TILE_MAX_CHARS - 1 else TILE_MAX_CHARS
    return text.substring(0, end) + "…"
}

/** What the tile shows. [notice] lines are not messages and are drawn dimmer. */
data class TileLine(val text: String, val notice: Boolean)

/** [state] is null when the phone never wrote one; [readFailed] when the Data Layer could not be read. */
fun tileLine(state: PhoneState?, readFailed: Boolean): TileLine = when {
    readFailed -> TileLine("Can't reach phone", true)
    state == null -> TileLine("No messages yet", true)
    !state.listenerEnabled || !state.duetPackageSet -> TileLine("Finish setup on phone", true)
    else -> state.latestDuetText()?.let { TileLine(it, false) } ?: TileLine("No messages yet", true)
}
