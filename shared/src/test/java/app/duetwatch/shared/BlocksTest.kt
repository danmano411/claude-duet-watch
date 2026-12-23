package app.duetwatch.shared

import org.junit.Assert.assertEquals
import org.junit.Test

class BlocksTest {
    private fun drawn(vararg items: String) =
        Part.Drawn(Block("chips", "", items.toList()), Chips(items.toList(), openOnPhone = false))

    private fun prose(text: String) = assertEquals(listOf(Part.Prose(text)), parts(text))

    private fun msg(id: String, text: String = id, fromUser: Boolean = false, cut: Boolean = false) =
        ChatMessage(id, text, fromUser, timeMillis = 1L, status = Status.RECEIVED, cut = cut)

    @Test fun aBlockAloneIsOnePart() {
        assertEquals(listOf(drawn("Tuesday", "Thursday", "Neither")), parts("[[chips: Tuesday | Thursday | Neither]]"))
    }

    @Test fun severalBlocksSitBetweenTheProseInOrder() {
        assertEquals(
            listOf(Part.Prose("Pick a day."), drawn("Tuesday"), Part.Prose("Or a time:"), drawn("9", "10"), Part.Prose("Thanks.")),
            parts("Pick a day.\n[[chips: Tuesday]]\nOr a time: [[chips: 9|10]] Thanks."),
        )
    }

    // Duet's notification joins lines with " · ".
    @Test fun theDotWhereALineBrokeIsNotProse() {
        assertEquals(listOf(Part.Prose("Which day?"), drawn("Tuesday"), drawn("Friday")), parts("Which day? · [[chips: Tuesday]] · [[chips: Friday]]"))
    }

    // Duet's screen puts a word joiner before the last word, and isolates around names.
    @Test fun theScreensInvisibleMarksAreNotPartOfABlock() {
        assertEquals(listOf(drawn("Sam", "Neither")), parts("\u2060[[chips: \u2068Sam\u2069 | \u2060Neither]]"))
    }

    @Test fun whatCannotBeDrawnStaysText() {
        prose("[[chart: a | b]]") // unknown kind
        prose("[[chips: a | | b]]") // an empty item
        prose("[[chips: ]]")
        prose("[[chips:a]]")
        prose("[[chips a | b]]")
        prose("[[chips: a | b | c | d]]") // too many for chips
        prose("[[chips: a | b") // no end
        prose("[[chips: a |\nb]]") // a line break inside
        prose("[[Chips: a]]")
    }

    @Test fun bracketsInOrdinaryTextAreLeftAlone() {
        prose("In bash, [[ -f x ]] tests a file.")
        assertEquals(listOf(Part.Prose("Type [[ then:"), drawn("a")), parts("Type [[ then: [[chips: a]]"))
    }

    @Test fun blankTextHasNoParts() {
        assertEquals(emptyList<Part>(), parts(" \n "))
    }

    @Test fun theTurnIsTheRunOfClaudesMessagesAroundOne() {
        val thread = listOf(msg("a"), msg("u", fromUser = true), msg("b"), msg("c"), msg("v", fromUser = true), msg("d"))
        assertEquals(listOf("b", "c"), thread.turnAround("b").map { it.id })
        assertEquals(listOf("b", "c"), thread.turnAround("c").map { it.id })
        assertEquals(listOf("d"), thread.turnAround("d").map { it.id })
        assertEquals(emptyList<ChatMessage>(), thread.turnAround("u"))
        assertEquals(emptyList<ChatMessage>(), thread.turnAround("gone"))
    }

    @Test fun aLabelCountsTheChoicesAsDrawn() {
        fun label(text: String) = blockLabel(parts(text).single() as Part.Drawn)
        assertEquals("1 reply choice", label("[[chips: Tuesday]]"))
        assertEquals("3 reply choices", label("[[chips: Tuesday | Thursday | Neither]]"))
        assertEquals("2 reply choices", label("[[chips: Send it | Yes | Neither]]")) // two dropped, one "Open on phone"
    }

    @Test fun theBubbleShowsTheProseWithoutItsBlocks() {
        assertEquals("Which day?\nTell me.", msg("a", "Which day? [[chips: Tue]] Tell me.").prose)
        assertEquals("", msg("a", "[[chips: Tue]]").prose)
        assertEquals(" as it is ", msg("a", " as it is ").prose)
        assertEquals("[[chips: a]]", msg("a", "[[chips: a]]", fromUser = true).prose)
        assertEquals("Long message", msg("a", NO_PREVIEW, cut = true).prose)
    }

    @Test fun theReplyChipsOfAMessageAreAllItsChipsTogether() {
        assertEquals(Chips(listOf("Tue", "Fri"), openOnPhone = true), msg("a", "[[chips: Tue | Yes]] or [[chips: Fri]]").replyChips)
        assertEquals(null, msg("a", "no chips").replyChips)
        assertEquals(null, msg("a", "[[chips: a]]", fromUser = true).replyChips)
    }

    @Test fun chipsAreLiveOnlyWhileTheirTurnIsTheLast() {
        val thread = listOf(msg("a"), msg("u", fromUser = true), msg("b"), msg("c"))
        assertEquals(listOf(false, false, true, true), thread.map { thread.isLive(it.id) })
        assertEquals(false, (thread + msg("v", fromUser = true)).isLive("b"))
        assertEquals(false, emptyList<ChatMessage>().isLive("b"))
    }

    @Test fun chipsAreNotLiveOnceClaudeWritesAgainMuchLater() {
        fun later(minutes: Long) = listOf(msg("a"), msg("b").copy(timeMillis = msg("a").timeMillis + minutes * 60_000))
        assertEquals(listOf(true, true), listOf(later(10).isLive("a"), later(11).isLive("b")))
        assertEquals(false, later(11).isLive("a"))
    }

    @Test fun aMessageHasAtMostThreeChips() = assertEquals(
        Chips(listOf("a", "b", "c"), openOnPhone = true), msg("m", "[[chips: a | b]] [[chips: b | c | d]]").replyChips,
    )

    @Test fun aBlockStillArrivingIsLeftOff() {
        assertEquals("Which day?", withoutOpenBlock("Which day?\n[[chips: Tue | Th"))
        assertEquals("Which day?", withoutOpenBlock("Which day? · [[chips: Tue]"))
        assertEquals("", withoutOpenBlock("[["))
        for (t in listOf("[[chips: Tue]]", "Type [[ -f x ]] here", "a [ b", "[[chips: a\nmore")) assertEquals(t, withoutOpenBlock(t))
    }

    @Test fun proseTextPutsTheLabelWhereABlockStood() {
        assertEquals("Which day?\n2 reply choices\nTell me.", msg("a", "Which day? · [[chips: Tue | Thu]] · Tell me.").proseText)
        assertEquals("1 reply choice", msg("a", "[[chips: Tue]]").proseText)
    }

    @Test fun proseTextLeavesEverythingElseAlone() {
        assertEquals(" plain · text ", msg("a", " plain · text ").proseText)
        assertEquals("[[chips: a]]", msg("a", "[[chips: a]]", fromUser = true).proseText) // only Claude's are split
        assertEquals("Long message", msg("a", NO_PREVIEW, cut = true).proseText)
    }
}
