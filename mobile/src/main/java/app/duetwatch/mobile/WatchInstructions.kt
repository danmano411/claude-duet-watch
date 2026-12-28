package app.duetwatch.mobile

import android.content.Context

/**
 * "Watch-sized replies": only about 170 characters of each Duet message reach the watch, so Duet is
 * told, in a note the user sends it, to answer marked messages in several short ones. The mark is
 * added on the way to Duet only: the stored thread and the watch never have it.
 */
object WatchInstructions {
    private const val MARK = '\u231A' // the watch sign

    /** Raise when [TEXT] changes: the checklist then says Duet has an older note. */
    const val VERSION = 5

    val TEXT = "When a message from me ends with $MARK, I am reading your answer on a small watch. " +
        "For those messages only: answer in one to five separate short messages, each under 160 characters, instead of one long one. " +
        "Put the answer itself in the first. Use whole sentences and no headings, tables or code. " +
        "If the full answer needs more room, give the short version and say the rest is worth reading on the phone. " +
        "Never ask me to approve, send, buy or delete something with a one-word answer there; tell me to open the phone. " +
        "A draft card never reaches the watch: after one, send one more message that says what is waiting on my phone.\n" +
        "The watch can also draw a picture from a line like these. Use one when it shows more than a sentence would. " +
        "Each is a separate message of its own, one line, under 160 characters, in exactly this form:\n" +
        "[[chips: Tuesday | Thursday | Neither]] (up to three answers I can tap)\n" +
        "[[schedule 2026-12-28 -05:00: 09:30-10:45 CS 2110 @ Room 4 | 14:00-15:00 Review]] (one day per message)\n" +
        "[[card Flight DL123: Gate = B12 | Seat = 14C]]\n" +
        "[[progress Reading goal: 12 / 30]]\n" +
        "[[countdown Boarding: 2026-12-28T09:30-05:00]]\n" +
        "[[route DL123: ATL 2026-12-28T09:30-05:00 > JFK 2026-12-28T11:45-05:00]] (one leg per message)\n" +
        "[[places Day 1: High Museum @ 33.7901,-84.3856 10:00 | Ponce City Market @ 33.7726,-84.3655]]\n" +
        "[[table City; High; Low: Atlanta; 12; 3 | Boston; 2; -4]] (long tables: repeat the header in the next message)\n" +
        "[[graph: Start > Check logs | Check logs > Restart = fails]]\n" +
        "For a shape, a layout or a small picture that fits none of these:\n" +
        "[[space 3d: box 0,0,0 2x1x1 blue | sphere 0,0,1 r0.5 red = Ball | line 0,0,1>3,0,1 w0.1]] " +
        "(x right, y away, z up, by its middle; also ring, hollow; 2d has x right, y up)\n" +
        "[[pixels 8x8 red b=blue: 1.2#2.2# | 8# | 3#2b3# | 1.6# | 2.4# | 3.2#]] (rows from the top; 2.4# is 2 empty, 4 filled)\n" +
        "[[voxels 8x8 z0-1 brown: . | . | . | 3.2# | 3.2#]] (layers seen from above, z0 the lowest)\n" +
        "Colors: white gray black red orange yellow green teal blue purple pink brown. " +
        "Several of these lines make one scene; number them in the head, as in [[voxels 8x8 2/3 z4 red: 8#]]"

    /** What Duet is given for a message of the user's. */
    fun forDuet(context: Context, text: String) = if (Settings(context).watchReplies) "$text $MARK" else text

    /**
     * A message of the user's as Duet shows it back, without the mark, whether or not the setting is
     * still on. The emoji variant sign may follow it, and Duet's screen puts a word joiner before it.
     */
    fun unmarked(text: String): String {
        val end = text.trimEnd().removeSuffix("\uFE0F")
        if (!end.endsWith(MARK)) return text
        return end.dropLast(1).trimEnd { it.isWhitespace() || it == '\u2060' }.ifEmpty { text }
    }
}
