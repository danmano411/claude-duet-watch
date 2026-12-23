package app.duetwatch.shared

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChipsTest {
    private fun chips(vararg labels: String) = chips(Block("chips", "", labels.toList()))

    private fun dropped(vararg labels: String) =
        assertEquals(emptyList<String>(), labels.filterNot(::isGoAhead))

    @Test fun oneToThreeShortLabels() {
        assertEquals(Chips(listOf("a"), openOnPhone = false), chips("a"))
        assertEquals(Chips(listOf("a", "b", "x".repeat(25)), openOnPhone = false), chips("a", "b", "x".repeat(25)))
        assertEquals(null, chips())
        assertEquals(null, chips("a", "b", "c", "d"))
        assertEquals(null, chips("x".repeat(26)))
        assertEquals(null, chips(Block("chips", "head", listOf("a"))))
    }

    @Test fun droppedLabelsLeaveOneWayToThePhone() {
        assertEquals(Chips(listOf("Neither"), openOnPhone = true), chips("Send it", "YES!", "Neither"))
        assertEquals(Chips(emptyList(), openOnPhone = true), chips("Yes"))
    }

    @Test fun thePlansGoAheadsAreDropped() = dropped(
        "yes", "yep", "yeah", "y", "ok", "okay", "sure", "confirm", "go", "go ahead", "do it", "proceed", "approve",
        "approved", "accept", "agreed", "sounds good", "looks good",
        "send", "pay", "buy", "order", "book", "purchase", "delete", "remove", "erase", "cancel", "share", "post",
        "publish", "submit", "transfer", "enable", "disable", "allow", "turn on lights", "turn off Wi-Fi", "yes do",
        "Send it", "YES!", "Pay $20", "yes please",
    )

    @Test fun dressedUpGoAheadsAreDropped() = dropped(
        "Yes, do it", "ok \uD83D\uDC4D", "\u2705 Send", "  (Okay.)  ", "Go-ahead!", "go ahead and send", "Do it now",
        "Please send it", "Just do it", "Let's do it", "Let\u2019s go", "Can you delete it?", "Sure thing", "OK, send it",
        "Sounds good to me", "Please do", "Please",
    )

    @Test fun anActionOrAYesAnywhereIsDropped() = dropped(
        "Tuesday, send it", "Make the payment, pay", "Reply yes", "Don't send", "Fine", "That's fine", "Now", "Go on",
        "Si", "S\u00ED", "Oui", "Ja", "Da", "Hai", "Sim", "Tuesday ok", "Then go ahead", "Please go",
    )

    @Test fun anOrderIsDropped() = dropped(
        "Turn it off", "Turn off the alarm", "Sounds great", "Looks right", "Works for me", "Do that", "Continue", "Authorize",
        "Make the payment", "Charge my card", "Check out", "Discard it", "Trash it", "Clear all", "Forward it", "Unsubscribe",
        "Shut it off", "Get rid of it", "I'll take it", "Go with it", "Of course", "Grant access", "Good idea", "Count me in",
        "That's right", "Wipe it", "Donate $20", "Save changes", "Get tickets", "Why not", "Make it so", "Tell Sam",
        "Call Sam", "Move lunch", "Please reply to Sam", "Set it for 6",
    )

    @Test fun lookAlikesAreDropped() = dropped(
        "\uFF39\uFF45\uFF53", // full width
        "s\u200Bend", "yes\u200Bplease", "se\u00ADnd it", "\u2060ok",
        "No\uDB40\uDC59\uDB40\uDC45\uDB40\uDC53", // "YES" in tag characters, which no font draws
        "S\u00E9nd", "Y\u0435s", // an accent, a Cyrillic e
        "\u0443\u0435\u0455", // all Cyrillic
        "\uD835\uDC18\uD835\uDC1E\uD835\uDC2C", // mathematical bold
        "O.K.", "y e s", "0K", "Yesss", "Yup", "K", "Alright", "LGTM", "Confirmed", "Ship it",
    )

    // Nothing to read, so nothing says it is not a yes.
    @Test fun aLabelWithoutWordsIsDropped() = dropped("\uD83D\uDC4D", "\u2705", "!", "\u200B")

    // Reads backwards on screen, so what is seen is not what is sent.
    @Test fun aLabelThatTurnsTheTextAroundIsDropped() = dropped("\u202Eti dnes")

    @Test fun choicesAreKept() {
        val kept = listOf(
            "Tuesday", "Yesterday", "Neither", "Okra", "No", "Not now", "Thursday \uD83D\uDC4D", "Go back", "3 pm",
            "Caf\u00E9", "The second one", "Postpone", "Keep it", "Phone call", "Morning run", "Take the train", "Left", "Right",
            "Not sure", "I'm not sure", "Tell me more", "Skip it", "Leave it", "This weekend", "Later this week", "Not this one", "Both",
            "Later", "Never mind", "Something else", "No thanks", "Ramen",
        )
        assertTrue(kept.filter(::isGoAhead).toString(), kept.none(::isGoAhead))
    }
}
