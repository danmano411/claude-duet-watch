package app.duetwatch.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.wear.compose.material3.AppScaffold
import app.duetwatch.shared.Attachment
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Day
import app.duetwatch.shared.Drawing
import app.duetwatch.shared.NO_PREVIEW
import app.duetwatch.shared.Part
import app.duetwatch.shared.Status
import app.duetwatch.shared.drawing
import app.duetwatch.shared.drawings
import app.duetwatch.shared.parts
import app.duetwatch.wear.ui.BlockScreen
import app.duetwatch.wear.ui.ConversationScreen
import app.duetwatch.wear.ui.DuetTheme
import app.duetwatch.wear.ui.EventScreen
import app.duetwatch.wear.ui.VoiceScreen
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit

/**
 * Debug builds only: shows one screen with fixed sample data, no phone needed.
 *
 *     adb shell am start -n app.duetwatch/app.duetwatch.wear.DemoActivity --es demo answer
 *
 * demo = prompt | listening | sending | waiting | late | answer | long | phone | setup | failed |
 *        notconfirmed | finish | nospeech | noinput | conversation | tall | cut | multi | links | chips | oldchips | empty
 *        schedule | event (its detail) | schedulechat | scheduleanswer (the chips that open it)
 *        card | progress | countdown | ended (the screens behind a chip)
 *        route | places
 *        table | table2 (two columns) | longtable (five, long cells) | tablechat
 *        graph | biggraph (over several lines, with a way back) | chain
 *        q12 | q40 | q40late (12- and 40-word questions) | a2 | a6 (2- and 6-line answers)
 */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val demo = intent.getStringExtra("demo") ?: "conversation"
        setContent {
            DuetTheme {
                AppScaffold {
                    when (demo) {
                        "conversation" -> ConversationScreen(sampleMessages(), {}, {}, {}, {}, onLockPhone = {})
                        "tall" -> ConversationScreen(sampleMessages().dropLast(2) + tallNewest(), {}, {}, {}, {}, onLockPhone = null)
                        "cut" -> ConversationScreen(sampleMessages().dropLast(2) + cutNewest(), {}, {}, {}, {}, onLockPhone = null)
                        "links" -> ConversationScreen(linkMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "attached" -> ConversationScreen(attachedMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "chips" -> ConversationScreen(chipMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "oldchips" -> ConversationScreen(chipMessages() + laterMessage(), {}, {}, {}, {}, onLockPhone = null)
                        "card" -> BlockScreen("card", sampleCard())
                        "progress" -> BlockScreen("progress", drawing("[[progress Reading goal: 12 / 30]]", "[[progress Steps: 8200 / 10000]]"))
                        "countdown" -> BlockScreen("countdown", drawing("[[countdown Boarding: ${fromNow(95)}]]"))
                        "ended" -> BlockScreen("countdown", drawing("[[countdown Boarding: ${fromNow(-5)}]]"))
                        "route" -> BlockScreen("route", sampleTrip())
                        "places" -> BlockScreen("places", samplePlaces())
                        "empty" -> ConversationScreen(emptyList(), {}, {}, {}, {}, onLockPhone = null)
                        "schedule" -> BlockScreen("schedule", scheduleMessages().drawing("2", "schedule")!!)
                        "event" -> EventScreen((scheduleMessages()[2].drawings.single().value as Day).events.single())
                        "schedulechat" -> ConversationScreen(scheduleMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "table" -> BlockScreen("table", tableMessages().drawing("2", "table")!!)
                        "table2" -> BlockScreen("table", tableMessages().drawing("4", "table")!!)
                        "longtable" -> BlockScreen("table", tableMessages().drawing("5", "table")!!)
                        "tablechat" -> ConversationScreen(tableMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "graph" -> BlockScreen("graph", graphMessages("[[graph: Start > Check logs | Check logs > Restart = fails | Check logs > Done = works]]"))
                        "biggraph" -> BlockScreen("graph", graphMessages(*BIG_GRAPH))
                        "chain" -> BlockScreen("graph", graphMessages("[[graph: Idea > Plan | Plan > Build | Build > Test = nightly | Test > Build = red | Test > Ship = green | Ship > Rest]]"))
                        else -> VoiceScreen(sampleState(demo), muted = demo == "late", {}, {}, {}, {}, {}, {})
                    }
                }
            }
        }
    }
}

/** What the chips of one turn with these blocks open. */
private fun drawing(vararg blocks: String) =
    Drawing(blocks.map { (parts(it).single() as Part.Drawn).value }, tapped = 0, arrivedAt = System.currentTimeMillis() - 120_000L)

private fun sampleCard() = drawing(
    "[[card Flight DL123: Gate = B12 | Seat = 14C | Terminal = International Terminal F, north security checkpoint]]",
)

private fun sampleTrip() = drawing(
    "[[route DL123: ATL ${fromNow(95)} > JFK ${fromNow(230)}]]",
    "[[route Eurostar: London St Pancras 2027-01-03T21:01Z > Amsterdam Centraal 2027-01-04T01:12+01:00]]",
)

private fun samplePlaces() = drawing(
    "[[places Day 1: High Museum @ 33.7901,-84.3856 10:00 | Ponce City Market @ 33.7726,-84.3655 | Martin Luther King Jr. National Historical Park @ 33.7550,-84.3723 15:30]]",
    "[[places Day 2: Botanical Garden @ 33.7899,-84.3725 9:00]]",
)

private fun fromNow(minutes: Long) = OffsetDateTime.now().plusMinutes(minutes).truncatedTo(ChronoUnit.SECONDS).toString()

private const val ASKED = "What's on my calendar this afternoon?"
private const val Q12 = "Remind me to call Sam about the contract renewal tomorrow at noon"
private const val Q40 = "Can you look at my calendar for tomorrow and move the design review to the afternoon, " +
    "then tell Priya and Sam about the change, and ask Sam whether the contract draft is ready " +
    "before the call on Friday morning please"

private fun sampleState(demo: String): UiState = when (demo) {
    "listening" -> UiState.Listening("What's on my calendar this", 0.7f)
    "sending" -> UiState.Sending(ASKED)
    "waiting" -> UiState.Waiting(ASKED)
    "late" -> UiState.Waiting(ASKED, late = true)
    "q12" -> UiState.Sending(Q12)
    "q40" -> UiState.Listening(Q40, 0.6f)
    "q40late" -> UiState.Waiting(Q40, late = true)
    "a2" -> answer("Your next meeting is at 2:30.")
    "answer" -> answer("You have two things: a design review at 2:30 and a call with Sam at 4.")
    "a6" -> answer("You have two things this afternoon: a design review at 2:30 in room 4B, and a call with Sam at 4 about the renewal.")
    "long" -> answer(LONG_ANSWER)
    "multi" -> answer(MULTI_ANSWER) // several messages, as the view model joins them
    "scheduleanswer" -> UiState.Answer(scheduleMessages().drop(1))
    "phone" -> UiState.PhoneNotConnected
    "setup" -> UiState.SetupNeeded
    "failed" -> UiState.SendFailed
    "notconfirmed" -> UiState.NotConfirmed
    "noinput" -> UiState.NoInput
    "finish" -> UiState.NeedsPhone
    "nospeech" -> UiState.NoSpeech
    else -> UiState.Idle
}

private fun answer(text: String) = UiState.Answer(listOf(ChatMessage("a", text, false, 0L, Status.RECEIVED)))

private val LONG_ANSWER = """
    Here's the short version of your afternoon.

    2:30 to 3:15, design review with the platform team in room 4B. Bring the updated onboarding flow; Priya asked for the before and after screenshots.

    4:00 to 4:30, call with Sam about the contract renewal. The draft is in your email from this morning.

    Nothing after 5, so the evening is free. Want me to block time for the gym?
""".trimIndent()

private fun tallNewest() = listOf(
    ChatMessage("8", "Plan my afternoon", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage("9", LONG_ANSWER, false, System.currentTimeMillis(), Status.RECEIVED),
)

private val MULTI_ANSWER = listOf(
    "Monday: design review at 2:30 in room 4B.",
    "Tuesday: call with Sam at 4 about the renewal.",
    "Wednesday is free.",
).joinToString("\n\n")

// Far shorter than a real cut reply, so the line under it is in the screenshot.
private fun cutNewest() = listOf(
    ChatMessage("7a", "Summarise my inbox", true, System.currentTimeMillis() - 120_000L, Status.SENT),
    ChatMessage("7b", NO_PREVIEW, false, System.currentTimeMillis() - 90_000L, Status.RECEIVED, cut = true),
    ChatMessage("8", "What did the review say?", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage("9", "Three things to fix before Friday. First, the onboarding flow still", false, System.currentTimeMillis(), Status.RECEIVED, cut = true),
)

private fun attachedMessages() = listOf(
    ChatMessage("1", "Send me the plan as a PDF and add the plants to my tasks", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage("2", "Here is the plan.", false, System.currentTimeMillis(), Status.RECEIVED, attachments = listOf(Attachment("Plan for the garden.pdf", "Document \u00b7 PDF \u00b7 1.4 kB"))),
    ChatMessage("3", "Water the plants is on your Tasks page.", false, System.currentTimeMillis(), Status.RECEIVED, attachments = listOf(Attachment("Water the plants", "Ready for review"))),
)

private fun linkMessages() = listOf(
    ChatMessage("1", "Where is the agenda?", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage(
        "2", "The agenda is at https://docs.example.com/agenda and the room map at https://docs.example.com.other-site.net/map.",
        false, System.currentTimeMillis(), Status.RECEIVED,
    ),
)

// "Send it" reads as permission, so it is not offered: "Open on phone" stands in for it.
private fun chipMessages() = listOf(
    ChatMessage("1", "When should we meet?", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage("2", "Sam is free on two days. Which one?\n[[chips: Tuesday | Thursday | Send it]]", false, System.currentTimeMillis() - 30_000L, Status.RECEIVED),
)

/** Today, in two lines, and tomorrow, somewhere where it is past ten: there is always a "now" line among the events. */
private fun scheduleMessages(): List<ChatMessage> {
    val now = OffsetDateTime.now(ZoneOffset.UTC).let { it.withOffsetSameInstant(ZoneOffset.ofHours(10 - it.hour)) }
    val today = now.toLocalDate()
    return listOf(
        "How do my next two days look?",
        "[[schedule $today ${now.offset}: 09:30-10:45 CS 2110 @ Room 4 | 10:30-11:30 Call with Sam | 12:00-12:15 Stand-up | 12:15-12:30 Mail]]",
        "[[schedule $today ${now.offset}: 13:00-15:00 Design review with the platform team and Priya @ Building 2]]",
        "[[schedule ${today.plusDays(1)} ${now.offset}: 08:00-08:50 Gym | 22:30-01:00 Flight to Atlanta @ Gate B12]]",
    ).mapIndexed { i, text -> ChatMessage("${i + 1}", text, fromUser = i == 0, System.currentTimeMillis(), Status.RECEIVED) }
}

private fun tableMessages() = listOf(
    "Compare the weather, what my sport costs and the two phones",
    "[[table City; High; Low: Atlanta; 12; 3 | Boston; 2; -4 | Miami; 25; 19]]",
    "[[table City; High; Low: Chicago; -1; -9 | Denver; 8 | San Francisco; 15, warm for the season; 9, with rain in the night]]",
    "[[table Sport; Cost: Climbing gym; $85 | Tennis; $40 | Swimming; $30 | Running; free | Yoga, twice a week; $120 | Football; $15]]",
    "[[table ; Pixel Watch 5; Battery; Price; Display: Galaxy Watch7 44 mm; yes, with its own app; 30 hours; $299; 1.5 inch, 480 by 480 | Other; no; 24; $349; 1.4]]",
).mapIndexed { i, text -> ChatMessage("${i + 1}", text, fromUser = i == 0, System.currentTimeMillis(), Status.RECEIVED) }

private val BIG_GRAPH = arrayOf(
    "[[graph: Watch does not connect > Bluetooth on? | Bluetooth on? > Turn it on = no | Bluetooth on? > Phone app open? = yes]]",
    "[[graph: Turn it on > Bluetooth on? | Phone app open? > Open it = no | Phone app open? > Restart both = yes | Open it > Works? | Restart both > Works?]]",
    "[[graph: Works? > Done = yes | Works? > Pair again = no | Pair again > Works? = once more | Watch does not connect > Pair again = new phone]]",
)

private fun graphMessages(vararg blocks: String) =
    blocks.mapIndexed { i, text -> ChatMessage("$i", text, false, System.currentTimeMillis(), Status.RECEIVED) }.drawing("0", "graph")!!

private fun laterMessage() = ChatMessage("3", "Never mind", true, System.currentTimeMillis(), Status.SENT)

private fun sampleMessages(): List<ChatMessage> {
    val now = System.currentTimeMillis()
    val min = 60_000L
    return listOf(
        ChatMessage("1", "Remind me what I promised Sam yesterday", true, now - 95 * min, Status.SENT),
        ChatMessage("2", "You said you'd send the revised contract by Friday and loop in legal.", false, now - 94 * min, Status.RECEIVED),
        ChatMessage("3", "Draft the email to Sam", true, now - 40 * min, Status.NEEDS_PHONE),
        ChatMessage("4", LONG_ANSWER, false, now - 38 * min, Status.RECEIVED),
        ChatMessage("5", "Thanks", true, now - 37 * min, Status.FAILED),
        ChatMessage("6", "Anything else today?", true, now - 2 * min, Status.SENT),
        ChatMessage("7", "Just the gym at 6 if you want it.", false, now - min, Status.RECEIVED),
    )
}
