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
 *        chipsanswer (the chips under the answer; both take --es labels "'Ramen | Pizza | Tacos'")
 *        schedule | event (its detail) | schedulechat | scheduleanswer (the chips that open it)
 *        card | progress | countdown | ended (the screens behind a chip)
 *        route | places
 *        table | table2 (two columns) | longtable (five, long cells) | tablechat
 *        graph | biggraph (over several lines, with a way back) | chain
 *        rooms | house | water | orbits | lattice | heart | pixels (16 by 16) | tree (voxels, with a label) | cube (8 by 8 by 8, hollow) |
 *        lost (a part did not come) | maxshapes | maxpixels | maxvoxels (at the caps) | spacechat (the chips that open them)
 *        q12 | q40 | q40late (12- and 40-word questions) | a2 | a6 (2- and 6-line answers)
 */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val demo = intent.getStringExtra("demo") ?: "conversation"
        val chips = chipMessages(intent.getStringExtra("labels") ?: "Tuesday | Thursday | Send it")
        setContent {
            DuetTheme {
                AppScaffold {
                    when (demo) {
                        "conversation" -> ConversationScreen(sampleMessages(), {}, {}, {}, {}, onLockPhone = {})
                        "tall" -> ConversationScreen(sampleMessages().dropLast(2) + tallNewest(), {}, {}, {}, {}, onLockPhone = null)
                        "cut" -> ConversationScreen(sampleMessages().dropLast(2) + cutNewest(), {}, {}, {}, {}, onLockPhone = null)
                        "links" -> ConversationScreen(linkMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "attached" -> ConversationScreen(attachedMessages(), {}, {}, {}, {}, onLockPhone = null)
                        "chips" -> ConversationScreen(chips, {}, {}, {}, {}, onLockPhone = null)
                        "oldchips" -> ConversationScreen(chips + laterMessage(), {}, {}, {}, {}, onLockPhone = null)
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
                        "spacechat" -> ConversationScreen(messages(SCENES.getValue("heart") + SCENES.getValue("tree")), {}, {}, {}, {}, onLockPhone = null)
                        in SCENES -> BlockScreen("space", messages(SCENES.getValue(demo)).drawing("0", "space")!!)
                        "chipsanswer" -> VoiceScreen(UiState.Answer(chips.drop(1)), muted = false, {}, {}, {}, {}, {}, {}, thread = chips)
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
    "attachedanswer" -> UiState.Answer(attachedMessages().drop(1).take(1))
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
private fun chipMessages(labels: String) = listOf(
    ChatMessage("1", "When should we meet?", true, System.currentTimeMillis() - 60_000L, Status.SENT),
    ChatMessage("2", "Sam is free on two days. Which one?\n[[chips: $labels]]", false, System.currentTimeMillis() - 30_000L, Status.RECEIVED),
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

private fun graphMessages(vararg blocks: String) = messages(blocks.toList()).drawing("0", "graph")!!

private fun messages(blocks: List<String>) = blocks.mapIndexed { i, text -> ChatMessage("$i", text, false, System.currentTimeMillis(), Status.RECEIVED) }

/** The blocks of each scene, as Duet would write them. */
private val SCENES = mapOf(
    "rooms" to listOf(
        "[[space 2d 1/3: box 0,0>5,4 yellow = Living room | box 5,0>9,2.5 orange = Kitchen | box 5,2.5>9,4 teal = Bath | box 0,4>4,7 blue = Bed]]",
        "[[space 2d 2/3: box 4,4>9,7 hollow w0.1 = Terrace | dot 8.4,6.4 r0.4 green | dot 4.6,6.4 r0.4 green | ring 1,3.2 r0.5 w0.12 brown]]",
        "[[space 2d 3/3: line 2.2,4>3.4,4 w0.25 red | line 5,1>5,2 w0.25 red]]",
    ),
    "house" to listOf(
        "[[space 3d 1/4: box 0,0,-0.1 9x7x0.2 green | box 0,0,1.2 5x4x2.4 | box 0,0,2.6 5.6x4.6x0.4 red | box 0,0,3 4x3x0.4 red | box 0,0,3.4 2.4x1.6x0.4 red]]",
        "[[space 3d 2/4: box 1.6,-0.4,3.6 0.5x0.5x1.6 brown = Chimney | box 0,-2.05,0.7 0.8x0.1x1.4 brown = Door | box 0,-2.75,0.02 0.8x1.5x0.04 gray]]",
        "[[space 3d 3/4: box -1.6,-2.05,1.4 1x0.1x0.8 blue | box 1.6,-2.05,1.4 1x0.1x0.8 blue | box 2.55,0,1.4 0.1x1.4x0.8 blue]]",
        "[[space 3d 4/4: line 3.7,-2,0>3.7,-2,1.2 w0.3 brown | sphere 3.7,-2,1.9 r0.9 green = Oak]]",
    ),
    "water" to listOf(
        "[[space 3d: sphere 0,0,0 r0.8 red = O | sphere 1.2,0,0.9 r0.5 = H | sphere -1.2,0,0.9 r0.5 = H | line -1.2,0,0.9>0,0,0>1.2,0,0.9 w0.25 gray]]",
    ),
    "orbits" to listOf(
        "[[space 3d 1/2: sphere 0,0,0 r0.6 yellow = Sun | ring 0,0,0 r1.1 gray | ring 0,0,0 r2 gray | ring 0,0,0 r3.2 gray]]",
        "[[space 3d 2/2: sphere 1.05,0.33,0 r0.18 orange = Mercury | sphere 0.6,1.9,0 r0.28 blue = Earth | sphere -2.2,-2.3,0 r0.4 red = Mars]]",
    ),
    "lattice" to lattice(),
    "heart" to listOf("[[pixels 8x8 red w=white: 1.2#2.2# | #w6# | 8# | 1.6# | 2.4# | 3.2#]]"),
    "pixels" to listOf(
        "[[pixels 16x16 1/2 k=black o=orange w=white: 4.k6.k | 3.kok4.kok | 3.k2o4k2ok | 3.k8ok | 2.k10ok | 2.k2owk2okw2ok | 2.k2o2k2o2k2ok | 2.k10ok]]",
        "[[pixels 16x16 2/2 row9 k=black o=orange w=white p=pink: 2.k4o2p4ok | 3.k3o2w3ok | 4.k6ok | 3.k8ok | k.k3o4w3ok | kok3o4w3ok | .k4o4w3ok | 2.11k]]",
    ),
    "tree" to listOf(
        "[[voxels 8x8 1/4 z0 white n=brown: .6#|8#|8#|8#|8#|8#|8#|.6#|z1-2|.|.|.|3.2n|3.2n]]",
        "[[voxels 8x8 2/4 z3-4 green r=red: 2.4#|.6#|8#|8#|7#r|8#|.r5#|2.4#]]",
        "[[voxels 8x8 3/4 z5-6 green r=red: .|2.4#|.6#|.5#r|.6#|.6#|2.r3#|z7-8|.|.|2.4#|2.4#|2.4#|2.r2#|z9|.|.|.|3.2#|3.2#]]",
        "[[space 3d 4/4: sphere 4,4,10.7 r0.7 yellow = Star]]",
    ),
    "cube" to listOf(
        "[[voxels 8x8x8 z0 orange: 8#|8#|8#|8#|8#|8#|8#|8#|z7|8#|8#|8#|8#|8#|8#|8#|8#]]",
        "[[voxels 8x8x8 z1-2 yellow r=red: 8#|#6.#|#6.#|#2.2r2.#|#2.2r2.#|#6.#|#6.#|8#]]",
        "[[voxels 8x8x8 z3-4 teal r=red: 8#|#6.#|#.4r.#|#.4r.#|#.4r.#|#.4r.#|#6.#|8#]]",
        "[[voxels 8x8x8 z5-6 blue r=red: 8#|#6.#|#6.#|#2.2r2.#|#2.2r2.#|#6.#|#6.#|8#]]",
    ),
    "lost" to listOf(
        "[[voxels 8x8x8 1/4 z0-1 orange: 8#|8#|8#|8#|8#|8#|8#|8#]]",
        "[[voxels 8x8x8 3/4 z4-5 blue: 8#|8#|8#|8#|8#|8#|8#|8#]]",
    ),
    // Two hundred shapes, half of them boxes; all cells of a picture; and 4,096 voxels of which none touches another.
    "maxshapes" to List(5) { z ->
        "[[space 3d: " + List(40) { i ->
            val at = "${i % 8 * 2},${i / 8 * 2},${z * 2}"
            when (i % 4) { 0 -> "ball $at red"; 1 -> "box $at blue"; 2 -> "box $at 1.5x1x0.5 yellow = $at"; else -> "ring $at r0.8 w0.2 green" }
        }.joinToString(" | ") + "]]"
    },
    "maxpixels" to listOf("[[pixels 32x32 red o=teal: " + List(32) { if (it % 2 == 0) "#o".repeat(16) else "o#".repeat(16) }.joinToString("|") + "]]"),
    "maxvoxels" to List(16) { z -> "[[voxels 32x16 z$z ${listOf("red", "yellow", "teal", "blue")[z % 4]}: " + List(16) { y -> if ((y + z) % 2 == 0) "#.".repeat(16) else ".#".repeat(16) }.joinToString("|") + "]]" },
)

/** Salt: two kinds of balls in turn, three to a side, and the lines between them. */
private fun lattice(): List<String> {
    val balls = List(27) { i -> Triple(i % 3 * 2, i / 3 % 3 * 2, i / 9 * 2).let { (x, y, z) -> "sphere $x,$y,$z " + if (i % 2 == 0) "r0.55 green" else "r0.4 white" } }
    val ends = listOf(0, 2, 4).flatMap { a -> listOf(0, 2, 4).flatMap { b -> listOf("0,$a,$b>4,$a,$b", "$a,0,$b>$a,4,$b", "$a,$b,0>$a,$b,4") } }
    return (balls.chunked(5) + ends.map { "line $it w0.1 gray" }.chunked(5)).map { "[[space 3d: ${it.joinToString(" | ")}]]" }
}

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
