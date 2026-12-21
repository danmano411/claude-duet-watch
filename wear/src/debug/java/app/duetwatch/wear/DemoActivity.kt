package app.duetwatch.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.wear.compose.material3.AppScaffold
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Status
import app.duetwatch.wear.ui.ConversationScreen
import app.duetwatch.wear.ui.DuetTheme
import app.duetwatch.wear.ui.VoiceScreen

/**
 * Debug builds only: shows one screen with fixed sample data, no phone needed.
 *
 *     adb shell am start -n app.duetwatch/app.duetwatch.wear.DemoActivity --es demo answer
 *
 * demo = prompt | listening | sending | waiting | late | answer | long | phone | setup | failed |
 *        finish | nospeech | conversation | empty
 */
class DemoActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val demo = intent.getStringExtra("demo") ?: "conversation"
        setContent {
            DuetTheme {
                AppScaffold {
                    when (demo) {
                        "conversation" -> ConversationScreen(sampleMessages(), {}, {}, {}, {})
                        "empty" -> ConversationScreen(emptyList(), {}, {}, {}, {})
                        else -> VoiceScreen(sampleState(demo), muted = demo == "late", {}, {}, {}, {}, {}, {})
                    }
                }
            }
        }
    }
}

private const val ASKED = "What's on my calendar this afternoon?"

private fun sampleState(demo: String): UiState = when (demo) {
    "listening" -> UiState.Listening("What's on my calendar this", 0.7f)
    "sending" -> UiState.Sending(ASKED)
    "waiting" -> UiState.Waiting(ASKED)
    "late" -> UiState.Waiting(ASKED, late = true)
    "answer" -> UiState.Answer("You have two things: a design review at 2:30 and a call with Sam at 4.")
    "long" -> UiState.Answer(LONG_ANSWER)
    "phone" -> UiState.PhoneNotConnected
    "setup" -> UiState.SetupNeeded
    "failed" -> UiState.SendFailed
    "finish" -> UiState.NeedsPhone
    "nospeech" -> UiState.NoSpeech
    else -> UiState.Idle
}

private val LONG_ANSWER = """
    Here's the short version of your afternoon.

    2:30 to 3:15, design review with the platform team in room 4B. Bring the updated onboarding flow; Priya asked for the before and after screenshots.

    4:00 to 4:30, call with Sam about the contract renewal. The draft is in your email from this morning.

    Nothing after 5, so the evening is free. Want me to block time for the gym?
""".trimIndent()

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
