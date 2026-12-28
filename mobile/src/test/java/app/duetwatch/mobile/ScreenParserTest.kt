package app.duetwatch.mobile

import app.duetwatch.shared.Attachment
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.Status
import org.junit.Assert.assertEquals
import org.junit.Test

class ScreenParserTest {
    // Lists start at the top of the screen (0); everything else sits below that unless a test says otherwise.
    private fun node(
        text: String? = null, left: Int = 0, right: Int = 1216, editable: Boolean = false, scrollable: Boolean = false,
        vararg kids: ScreenNode, moreBelow: Boolean = false, top: Int = if (scrollable) 0 else 100, moreAbove: Boolean = false,
        bottom: Int = 2200, button: Boolean = false, description: String? = null,
    ) = ScreenNode(text, left, right, editable, scrollable, kids.toList(), moreBelow, top, bottom, moreAbove, button, description)

    private fun bubble(left: Int, right: Int, vararg texts: ScreenNode, top: Int = 100) =
        node(top = top, kids = arrayOf(node(kids = arrayOf(node(left = left, right = right, kids = texts)))))

    private fun parse(root: ScreenNode) = ScreenParser.parse(root, density = 3.25f)

    private val box = node(editable = true, left = 247, right = 852)

    // Positions as measured on a 1216 px wide phone.
    @Test fun readsBubblesSkipsDateLinesAndTellsTheSidesApart() {
        val list = node(scrollable = true, kids = arrayOf(
            node("Today 1:08 PM", left = 506, right = 710),
            bubble(543, 1184, node("What time is it?", left = 589, right = 1119)),
            bubble(52, 1110, node("It is three.", left = 98, right = 400), node("Anything else?", left = 98, right = 1064)),
            node(left = 52, right = 1164), // a divider
            bubble(780, 1184, node("Thanks a lot", left = 826, right = 1119), node("!", left = 1049, right = 1093)),
        ))
        val lines = parse(node(kids = arrayOf(node("Session title", left = 100, right = 500), list, box)))
        assertEquals(
            listOf(ScreenLine("What time is it?", true), ScreenLine("It is three.\nAnything else?", false), ScreenLine("Thanks a lot", true)),
            lines.lines,
        )
        assertEquals(true, lines.atEnd)
    }

    // Duet's screen puts a word joiner before the last word, which here is the watch sign.
    @Test fun theWatchSignIsTakenOffTheUsersBubblesOnly() {
        val lines = linesOf(
            bubble(700, 1184, node("thanks \u2060\u231A", left = 746, right = 1119), top = 300),
            bubble(52, 600, node("Nice \u231A", left = 98, right = 400), top = 900),
            moreAbove = false,
        )
        assertEquals(listOf("thanks", "Nice \u231A"), lines.map { it.text })
    }

    @Test fun aListThatCanStillScrollDownIsNotAtItsNewestMessage() {
        val list = node(scrollable = true, moreBelow = true, kids = arrayOf(bubble(52, 600, node("An old answer", left = 98, right = 400))))
        assertEquals(Screen(listOf(ScreenLine("An old answer", false)), atEnd = false), parse(node(kids = arrayOf(list, box))))
    }

    private fun channelOf(vararg header: ScreenNode, row: ScreenNode = bubble(52, 600, node("hi", left = 98, right = 400))) =
        parse(node(kids = arrayOf(node(scrollable = true, kids = arrayOf(row)), box, *header))).channel

    private fun button(description: String) = node(button = true, description = description)

    @Test fun theHeaderSaysWhichChannelIsOpen() {
        val others = arrayOf(button("Account"), button("Channels"), button("Add to chat"))
        assertEquals("ai-news", channelOf(button("ai-news channel"), *others))
        assertEquals(MAIN, channelOf(button("Claude"), *others))
        // A project or a session: neither. Duet's label for the whole screen can be of the channel before.
        assertEquals(null, channelOf(button("Go back"), button("More options"), node(description = "Everything")))
        assertEquals("ai-news", channelOf(button("ai-news channel"), node(description = "Everything")))
    }

    @Test fun aButtonInAMessageDoesNotNameTheChannel() {
        val message = bubble(52, 600, node("hi", left = 98, right = 400), button("ai-news channel"), button("Claude"))
        assertEquals(null, channelOf(button("Go back"), row = message))
        assertEquals(MAIN, channelOf(button("Claude"), row = message))
    }

    private fun linesOf(vararg rows: ScreenNode, moreAbove: Boolean = true) =
        parse(node(kids = arrayOf(node(scrollable = true, moreAbove = moreAbove, kids = rows), box))).lines

    @Test fun aRowCutOffByTheTopEdgeIsSkippedMidListAndMarkedWhenItIsTheNewest() {
        val cut = bubble(52, 600, node("the end of a long answer", left = 98, right = 400), top = 0)
        val whole = bubble(700, 1184, node("thanks", left = 746, right = 1119))
        val footer = node(top = 2100) // a row without text after the newest message
        assertEquals(listOf(ScreenLine("thanks", true)), linesOf(cut, whole))
        assertEquals(listOf(ScreenLine("the end of a long answer", false, cutTop = true)), linesOf(cut, footer))
        // A list that cannot be scrolled up has nothing above: the row at its top edge is whole.
        assertEquals(listOf(ScreenLine("the end of a long answer", false), ScreenLine("thanks", true)), linesOf(cut, whole, moreAbove = false))
    }

    @Test fun rowsAreReadTopToBottomWhateverOrderTheListGivesThem() {
        val first = bubble(700, 1184, node("first", left = 746, right = 1119), top = 300)
        val second = bubble(52, 600, node("second", left = 98, right = 400), top = 900)
        assertEquals(listOf(ScreenLine("first", true), ScreenLine("second", false)), linesOf(second, first))
    }

    // As measured while Duet works on a task: its name and state, under a button, then the reply so far
    // and a line on what it is doing, which is only a description.
    @Test fun theTaskAReplyBelongsToIsNotPartOfTheReply() {
        val task = node(
            left = 153, right = 945, top = 1380, bottom = 1536,
            kids = arrayOf(
                node(left = 153, right = 945, top = 1380, bottom = 1536, description = "Tidy up the garage, Working"),
                node(left = 153, right = 945, top = 1408, bottom = 1564, kids = arrayOf(text("Tidy up the garage", 221, 1458), text("\u00b7", 774, 1458, right = 785), text("Working", 798, 1458))),
                node(left = 153, right = 945, top = 1380, bottom = 1536, button = true),
            ),
        )
        val reply = node(top = 1399, kids = arrayOf(node(left = 52, right = 945, top = 1396, kids = arrayOf(task)), text("On it.", 98, 1574, right = 1118)))
        val doing = node(top = 1970, kids = arrayOf(node(left = 52, right = 1164, top = 1999, description = "Searching, 1 min")))
        assertEquals(listOf(ScreenLine("On it.", false)), linesOf(reply, doing))
    }

    // One rich reply as measured: a heading row with a list, numbers, a code block and a table, then a last paragraph.
    private fun text(text: String, left: Int, top: Int, right: Int = left + 100, bottom: Int = top + 60) =
        node(text, left, right, top = top, bottom = bottom)

    private fun button(label: String, left: Int, right: Int, top: Int, bottom: Int) =
        node(left = left, right = right, top = top, bottom = bottom, button = true, description = label)

    // A rich row has containers that start left of its text, though not as far left as a plain bubble.
    private fun row(top: Int, vararg kids: ScreenNode) = node(top = top, kids = arrayOf(node(left = 65, right = 850, top = top, kids = kids)))

    private val listRow = row(
        1219,
        text("Colors", 98, 1302, right = 268), text("\u2022", 159, 1392, right = 160), text("red", 160, 1392, right = 228),
        text("\u2022", 159, 1469, right = 160), text("blue", 160, 1469, right = 250),
        text("1", 159, 1869, right = 160), text("one", 160, 1869, right = 235),
    )
    private val codeRow = row(
        1224,
        text("Plain text", 150, 1275, right = 852, bottom = 1329),
        button("Copy code", 852, 964, 1224, 1380), button("Expand code", 964, 1076, 1224, 1380),
        text("line1\nline2", 150, 1367, right = 495, bottom = 1457),
    )
    private val tableRow = row(
        1542,
        text("Table", 98, 1579, right = 1026, bottom = 1631), button("Copy table", 1026, 1182, 1528, 1684),
        text("City", 99, 1665), text("High", 533, 1665), text("Low", 868, 1665),
        text("Atlanta", 99, 1791), text("12", 533, 1791), text("3", 868, 1791),
    )
    private val lastRow = row(1996, text("That is\u2060 all, \u2068Sam\u2069.", 98, 2043, right = 1013))
    private val divider = node(left = 52, right = 1164, top = 1540, description = "New replies")

    private val rich = "PROBEC\nColors\n\u2022 red\n\u2022 blue\n1. one\n" +
        "\u2063Code:\n\u2063line1\n\u2063line2\n" +
        "[[table City; High; Low: Atlanta; 12; 3]]\nThat is all, Sam."

    private fun richRows() = arrayOf(row(1068, text("PROBEC", 98, 1145, right = 274)), listRow, codeRow, divider, tableRow, lastRow)

    @Test fun theRowsOfOneRichReplyAreOneMessage() {
        val line = linesOf(*richRows(), moreAbove = false).single()
        assertEquals(rich to false, line.text to line.fromUser)
        assertEquals(listOf("PROBEC", "Colors", "Code:", "table", "That"), line.rows.map { it.trimStart('\u2063', '[').takeWhile { c -> c.isLetter() || c == ':' } })
    }

    @Test fun aLongCodeLineDoesNotMakeTheReplyLookLikeTheUsers() {
        val wide = row(100, text("Plain text", 150, 120), button("Copy code", 852, 964, 100, 200), text("a long line", 150, 260, right = 1150))
        assertEquals(listOf(ScreenLine("\u2063Code:\n\u2063a long line", false)), linesOf(wide, moreAbove = false))
    }

    @Test fun aUserRowADateLineAndAPlainBubbleEndTheReply() {
        val part = { text: String, top: Int -> row(top, text(text, 98, top)) }
        val user = node(
            top = 300, description = "You: thanks",
            kids = arrayOf(text("thanks", 280, 320, right = 1080), node(left = 964, right = 1080, button = true, kids = arrayOf(text("Show more", 964, 400)))),
        )
        val plain = bubble(52, 787, node("plain", left = 98, right = 741), top = 500)
        val date = node("Today 1:08 PM", left = 506, right = 710, top = 700)
        val lines = linesOf(part("a", 100), user, part("b", 400), plain, part("c", 600), date, part("d", 800), moreAbove = false)
        assertEquals(listOf("a", "thanks", "b", "plain", "c", "d"), lines.map { it.text })
    }

    // The user's row as measured, with a read receipt below the bubble. Its description has the whole
    // message between isolate marks, in any language.
    @Test fun theUsersMessageIsReadFromItsDescriptionWithoutSeenOrShowMore() {
        fun user(description: String?) = node(
            top = 314, description = description,
            kids = arrayOf(
                text("How many leap", 280, 441, right = 1080),
                node(left = 964, right = 1080, button = true, kids = arrayOf(text("Show more", 964, 955))),
                text("Seen", 1100, 1010, right = 1180),
            ),
        )
        assertEquals(
            listOf(ScreenLine("How many leap years?", true)),
            linesOf(user("T\u00fa: \u2068How many leap years?\u2069"), moreAbove = false),
        )
        // Without such a description the row's text is read as before.
        assertEquals(listOf(ScreenLine("How many leap\nSeen", true)), linesOf(user(null), moreAbove = false))
    }

    @Test fun aRichReplyCutOffAtItsFirstRowIsMarkedOrSkippedWhole() {
        val first = row(0, text("end of one", 98, 10))
        val second = row(200, text("and more", 98, 220))
        val whole = bubble(700, 1184, node("thanks", left = 746, right = 1119), top = 900)
        assertEquals(listOf(ScreenLine("end of one\nand more", false, cutTop = true, rows = listOf("end of one", "and more"))), linesOf(first, second))
        assertEquals(listOf(ScreenLine("thanks", true)), linesOf(first, second, whole))
    }

    @Test fun aRichReplyWithOnlyThePaddingOfItsFirstRowLeftIsNotTakenForAWholeOne() {
        val padding = node(top = 0)
        val table = row(200, text("Atlanta", 98, 220), text("12", 533, 220))
        val whole = bubble(700, 1184, node("thanks", left = 746, right = 1119), top = 900)
        assertEquals(listOf(ScreenLine("thanks", true)), linesOf(padding, table, whole))
        assertEquals(true, linesOf(padding, table).single().cutTop)
        // Padding of the user's own message says nothing about the reply after it.
        val mine = node(top = 0, description = "You: \u2068hi\u2069")
        assertEquals(listOf("Atlanta, 12", "thanks"), linesOf(mine, table, whole).map { it.text })
        assertEquals(listOf("thanks"), linesOf(padding, whole).map { it.text })
    }

    // The same reply as Duet's notification words it: no bullets, no code, no headers.
    private val notified = "PROBEC\nColors\nred\nblue\n1. one\nCity, High, Low\nAtlanta, 12, 3\nThat is all, Sam."

    @Test fun aRichReplyFromBothPathsIsOneMessage() {
        val screen = linesOf(*richRows(), moreAbove = false)
        val fromNotification = listOf(ChatMessage("n1", notified, false, 100L, Status.RECEIVED))
        // The screen's wording, with the table as a block, is kept in either order, and when posted again.
        for (s in listOf(
            PhoneState().withScreen(screen, now = 90L).withIncoming(fromNotification),
            PhoneState().withIncoming(fromNotification).withScreen(screen, now = 110L),
        )) {
            assertEquals(listOf("n1" to rich), s.messages.map { it.id to it.text })
            assertEquals(s, s.withIncoming(fromNotification).withScreen(screen, now = 120L))
        }
    }

    /** A table as measured, its columns starting at 99, 533 and 868; null: Duet has no text node for an empty cell. */
    private fun tableOf(vararg cells: List<String?>, lefts: List<Int> = listOf(99, 533, 868)) = row(
        100,
        text("Table", 98, 137, right = 1026, bottom = 189), button("Copy table", 1026, 1182, 86, 242),
        *cells.flatMapIndexed { i, line -> line.mapIndexedNotNull { c, t -> t?.let { text(it, lefts[c], 223 + 126 * i) } } }.toTypedArray(),
    )

    private fun read(table: ScreenNode) = linesOf(table, moreAbove = false).single().text

    @Test fun aCellIsPutInItsColumnByWhereItStarts() {
        assertEquals("[[table City; High: Atlanta; 12]]", read(tableOf(listOf("City", "High"), listOf("Atlanta", "\u206012"))))
        assertEquals("[[table City; High; Low: Atlanta; ; 3]]", read(tableOf(listOf("City", "High", "Low"), listOf("Atlanta", null, "3"))))
        assertEquals("[[table ; Plan A; Plan B: Price; 5; 8]]", read(tableOf(listOf(null, "Plan A", "Plan B"), listOf("Price", "5", "8"))))
        // Beside a cell of two lines the others may stand lower.
        val tall = row(
            100, button("Copy table", 1026, 1182, 86, 242), text("City", 99, 223), text("High", 533, 223),
            text("San Francisco", 99, 349, bottom = 469), text("15", 533, 379), text("Boston", 99, 535), text("2", 533, 535),
        )
        assertEquals("[[table City; High: San Francisco; 15 | Boston; 2]]", read(tall))
    }

    @Test fun aTableTheBlockCannotHoldStaysText() {
        for (cell in listOf("a; b", "a | b", "a ]] b", "[[a", "two\nlines")) {
            assertEquals("City, High\nAtlanta, $cell", read(tableOf(listOf("City", "High"), listOf("Atlanta", cell))))
        }
        assertEquals("City: main, High\nAtlanta, 12", read(tableOf(listOf("City: main", "High"), listOf("Atlanta", "12"))))
        assertEquals("City, High", read(tableOf(listOf("City", "High")))) // its rows are still to come
        // Cells that do not stand under their headers, and a line that may be the rest of the one above.
        assertEquals("City, High\nAtlanta, 12", read(row(100, button("Copy table", 1026, 1182, 86, 242), text("City", 99, 223), text("High", 533, 223), text("Atlanta", 99, 349), text("12", 560, 349))))
        assertEquals("City, High\nAtlanta, 12\nor so", read(tableOf(listOf("City", "High"), listOf("Atlanta", "12"), listOf(null, "or so"))))
    }

    // Its middle is then level with the header, which would be taken for the button's caption and left out.
    @Test fun aTableWhoseCopyButtonIsCutOffByTheTopEdgeIsReadAsText() {
        val cut = row(0, button("Copy table", 1026, 1182, 0, 42), text("City", 99, 10), text("High", 533, 10), text("Atlanta", 99, 136), text("12", 533, 136), text("Boston", 99, 262), text("2", 533, 262))
        assertEquals(false, "[[table" in linesOf(cut, moreAbove = true).joinToString { it.text })
    }

    @Test fun aReplyWithATableStillGrowsPastTheScreen() {
        fun block(vararg rows: String) = "[[table City; High: ${rows.joinToString(" | ")}]]"
        fun grown(shown: String, known: String = block("Atlanta; 12", "Boston; 2")) = stitched("Highs:\n$known", shown)
        assertEquals("Highs:\n" + block("Atlanta; 12", "Boston; 2", "Miami; 25") + "\nWarm.", grown(block("Atlanta; 12", "Boston; 2", "Miami; 25") + "\nWarm."))
        // Cut off above its header a table is read as text, and the message goes on as text.
        assertEquals("Highs:\nCity, High\nAtlanta, 12\nBoston, 2\nMiami, 25", grown("Boston, 2\nMiami, 25"))
        assertEquals("Highs:\nCity, High\nAtlanta\nBoston, 2\nMiami, 25", grown("Atlanta\nBoston, 2\nMiami, 25", known = block("Atlanta", "Boston; 2")))
        assertEquals(null, grown("Denver, 8\nMiami, 25"))
        // The other way round: text while only the header had arrived.
        assertEquals("Highs:\n" + block("Atlanta; 12"), grown("Highs:\n" + block("Atlanta; 12"), known = "City, High"))
        // Scrolled a little, with nothing new, it stays a table.
        assertEquals("Highs:\n" + block("Atlanta; 12", "Boston; 2"), grown("Atlanta, 12\nBoston, 2"))
    }

    @Test fun twoRepliesThatAreOnlyCodeStayTwoMessages() {
        val one = ScreenLine("\u2063Code:\n\u2063ls", false)
        val two = ScreenLine("\u2063Code:\n\u2063pwd", false)
        val state = PhoneState().withScreen(listOf(one), now = 1L).withScreen(listOf(two), now = 2L)
        assertEquals(listOf(one.text, two.text), state.messages.map { it.text })
    }

    @Test fun aScreenWithoutAMessageBoxIsNotAConversation() {
        val list = node(scrollable = true, kids = arrayOf(bubble(52, 600, node("A session", left = 98, right = 400))))
        assertEquals(emptyList<ScreenLine>(), parse(node(kids = arrayOf(list))).lines)
    }

    // A card as measured: a row described "Made by Claude", a heading, then labels beside values.
    private fun cardRow(vararg texts: ScreenNode) = node(top = 100, kids = arrayOf(node(description = "Made by Claude", kids = texts)))

    private fun pair(label: String, value: String, top: Int) =
        arrayOf(text(label, 98, top, right = 300), text(value, 900, top + 4, right = 1100))

    private fun card(vararg pairs: Pair<String, String>, title: String = "Title") = cardRow(
        text(title, 98, 120, right = 400),
        *pairs.flatMapIndexed { i, (label, value) -> pair(label, value, 200 + 80 * i).toList() }.toTypedArray(),
    )

    private val flight = card("Gate" to "B12", "Seat" to "14C")
    private val flightBlock = "[[card Title: Gate = B12 | Seat = 14C]]"
    private val sentence = "Title: Gate B12, Seat 14C."

    @Test fun aCardIsReadAsACardBlockAndIsClaudes() {
        // The values reach nearer the right edge than the labels do the left.
        assertEquals(listOf(ScreenLine(flightBlock, false)), linesOf(flight, moreAbove = false))
        assertEquals("[[card Title: Row = 3]]", linesOf(card("Row" to "\u20603"), moreAbove = false).single().text)
    }

    @Test fun aCardThatCannotBeABlockStaysPlainText() {
        fun plain(row: ScreenNode) = linesOf(row, moreAbove = false).single().text.also { assertEquals(it, false, "[[card" in it) }
        for (value in listOf("a | b", "a = b", "a]] b", "[[a", "two\nlines")) plain(card("Gate" to value))
        plain(card("Gate" to "B12", title = "Re: your flight"))
        plain(card("a" to "11", "b" to "22", "c" to "33", "d" to "44", "e" to "55")) // too many rows
        plain(cardRow(text("Title", 98, 120), *pair("Gate", "B12", 200), text("a note below", 98, 300)))
        plain(cardRow(text("Title", 98, 120), *pair("Gate", "B12", 200), node(left = 98, right = 900, top = 300, bottom = 360, editable = true)))
        plain(cardRow(text("Only a heading", 98, 120)))
    }

    @Test fun aCardAndItsSentenceAreOneMessageInEitherOrder() {
        val line = linesOf(flight, moreAbove = false)
        val note = listOf(ChatMessage("n1", sentence, false, 100L, Status.RECEIVED))
        // The card takes the sentence's place, between the messages around it.
        val around = listOf(ChatMessage("n0", "Here it is", false, 90L, Status.RECEIVED)) + note +
            ChatMessage("w1", "thanks", true, 200L, Status.SENT)
        val replaced = PhoneState(messages = around).withScreen(line, now = 300L)
        assertEquals(listOf("n0" to "Here it is", "n1" to flightBlock, "w1" to "thanks"), replaced.messages.map { it.id to it.text })
        // Posted again, the sentence does not come back.
        assertEquals(replaced, replaced.withIncoming(note))
        val screenFirst = PhoneState().withScreen(line, now = 90L).withIncoming(note).withScreen(line, now = 110L).withIncoming(note)
        assertEquals(listOf("n1" to flightBlock), screenFirst.messages.map { it.id to it.text })
    }

    @Test fun anotherCardsSentenceIsAnotherMessage() {
        val read = PhoneState().withScreen(linesOf(flight, moreAbove = false), now = 90L)
        val s = read.withIncoming(listOf(ChatMessage("n2", "Title: Gate C3, Seat 14C.", false, 100L, Status.RECEIVED)))
        assertEquals(2, s.messages.size)
    }

    // Each choice as measured: a label, and a button laid over it.
    @Test fun theChoicesOfACardArePartOfItsText() {
        fun choice(label: String, top: Int) = node(
            left = 104, right = 1112, top = top, bottom = top + 156,
            kids = arrayOf(node(left = 104, right = 1112, top = top, bottom = top + 156, kids = arrayOf(text(label, 560, top + 48))), node(left = 104, right = 1112, top = top, bottom = top + 156, button = true)),
        )
        val row = cardRow(text("Which color?", 104, 120), choice("Red", 200), choice("Green", 376), choice("Blue", 552))
        assertEquals(listOf(ScreenLine("Which color?\nRed\nGreen\nBlue", false)), linesOf(row, moreAbove = false))
    }

    // A file and a link as measured: two texts with a button laid over them; only the file has a description.
    private fun under(button: String?, vararg texts: String, top: Int = 1862) = node(
        top = top,
        kids = arrayOf(node(
            left = 52, right = 1164, top = top + 13, bottom = top + 247,
            kids = arrayOf(
                *listOfNotNull(button).map { node(left = 52, right = 1164, top = top + 13, bottom = top + 247, description = it) }.toTypedArray(),
                *texts.mapIndexed { i, t -> text(t, 390, top + 72 + 66 * i, right = 785) }.toTypedArray(),
                node(left = 52, right = 1164, top = top + 13, bottom = top + 247, button = true),
            ),
        )),
    )
    private val fileRow = under("Open \u2068Plan.pdf\u2069", "Plan", "Document \u00b7 PDF \u00b7 1.4 kB")
    private val plan = Attachment("Plan.pdf", "Document \u00b7 PDF \u00b7 1.4 kB")
    private val saidRow = bubble(52, 1122, text("Here is the plan.", 98, 1698, right = 1076), top = 1597)

    @Test fun aFileOrALinkBelongsToTheMessageAboveIt() {
        assertEquals(listOf(ScreenLine("Here is the plan.", false, attachments = listOf(plan))), linesOf(saidRow, fileRow, moreAbove = false))
        val link = under(null, "Cleanup report", "example.com", top = 2109)
        assertEquals(listOf(plan, Attachment("Cleanup report", "example.com")), linesOf(saidRow, fileRow, link, moreAbove = false).single().attachments)
    }

    @Test fun aFileWithoutAMessageIsAMessageUnlessTheOneAboveIsOutOfSight() {
        val asked = bubble(500, 1184, node(description = "You: \u2068The plan?\u2069", left = 540, right = 1119, kids = arrayOf(text("The plan?", 540, 300))))
        assertEquals(listOf(ScreenLine("The plan?", true), ScreenLine("Plan.pdf", false, attachments = listOf(plan))), linesOf(asked, fileRow))
        assertEquals(emptyList<ScreenLine>(), linesOf(fileRow, moreAbove = true))
    }

    // Should Duet lay a button over a whole message one day, the message is still read.
    @Test fun wordsUnderAnyOtherButtonAreStillWords() {
        val line = linesOf(saidRow, under(null, "Two paragraphs.", "Of one message."), moreAbove = false).last()
        assertEquals("Two paragraphs.\nOf one message." to emptyList<Attachment>(), line.text to line.attachments)
        // In a card or a message of yours nothing is a file, however much it looks like one.
        val inCard = node(top = 1862, kids = arrayOf(under(null, "Tickets", "example.com"), node(top = 1862, description = "Made by Claude")))
        assertEquals("Tickets\nexample.com", linesOf(saidRow, inCard, moreAbove = false).last().text)
        assertEquals(ScreenLine("See you there", true), linesOf(saidRow, under("You: \u2068See you there\u2069", "See you there"), moreAbove = false).last())
    }

    @Test fun aFileUnderACardBelongsToTheCard() {
        assertEquals(listOf(ScreenLine(flightBlock, false, attachments = listOf(plan))), linesOf(flight, fileRow, moreAbove = false))
    }

    @Test fun aFileUnderAnAnswerTallerThanTheScreenBelongsToIt() {
        val tail = ScreenLine("The third paragraph.\nThe last paragraph.", false, cutTop = true, attachments = listOf(plan))
        for (id in listOf("s1", "n1")) for (text in listOf("The first.\nThe third paragraph.\nThe last paragraph.", "The first. The third paragraph. The last paragraph.")) {
            val known = PhoneState(messages = listOf(ChatMessage(id, text, false, 100L, Status.RECEIVED)))
            assertEquals(listOf(known.messages[0].copy(attachments = listOf(plan))), known.withScreen(listOf(tail), now = 200L).messages)
        }
        val other = PhoneState(messages = listOf(ChatMessage("n1", "The table is booked, all done.", false, 100L, Status.RECEIVED)))
        for (text in listOf(tail.text, "done.", "\uD83D\uDC4D")) assertEquals(other, other.withScreen(listOf(tail.copy(text = text)), now = 200L))
    }

    // As measured: the icon in front of the task's name is a node under the text, and its description is in the text.
    @Test fun aTaskNamedInAMessageIsReadWithItsState() {
        fun said(text: String, vararg icon: ScreenNode) = linesOf(bubble(52, 1082, node(text, left = 98, right = 1036, top = 1958, kids = icon), top = 1857), moreAbove = false).single()
        val icon = node(left = 98, right = 157, top = 1961, bottom = 2007)
        val text = "Ready for review,\u00A0\u2060Water\u00A0the\u00A0plants is on your Tasks page."
        val read = said(text, icon)
        assertEquals("Water the plants is on your Tasks page.", read.text.replace('\u00A0', ' '))
        assertEquals(listOf(Attachment("Water the plants", "Ready for review")), read.attachments)
        // The same words without an icon are only words.
        assertEquals(emptyList<Attachment>(), said(text).attachments)
    }

    @Test fun whatTheScreenShowsWithAMessageStaysWithIt() {
        val note = listOf(ChatMessage("n1", "Here is the plan.", false, 100L, Status.RECEIVED))
        val read = PhoneState().withIncoming(note).withScreen(linesOf(saidRow, fileRow, moreAbove = false), now = 200L)
        assertEquals(listOf(note[0].copy(attachments = listOf(plan))), read.messages)
        assertEquals(read, read.withIncoming(note))
        assertEquals(read, read.withScreen(linesOf(saidRow, moreAbove = false), now = 300L))
    }
}
