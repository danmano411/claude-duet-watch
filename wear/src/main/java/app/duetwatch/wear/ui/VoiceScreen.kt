package app.duetwatch.wear.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnState
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.FilledTonalIconButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.IconButtonDefaults
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.drawings
import app.duetwatch.shared.isLive
import app.duetwatch.shared.replyChips
import app.duetwatch.wear.R
import app.duetwatch.wear.UiState

// Tune on the watch.
private const val STATUS_EXTRA_MARGIN_FRACTION = 0.06f // spoken text only, on top of the list margin: its top line sits high on the curve
private const val ANSWER_TOP_FRACTION = 0.08f // first answer line clear of the top curve
private const val FADE_TOP = 0.14f // a scrolling answer fades out over the top 14% of the screen
private val TRANSCRIPT_SIZE = 18.sp
private val TRANSCRIPT_LINE_HEIGHT = 21.sp
private const val TRANSCRIPT_MAX_LINES = 3 // fewer if the font is scaled up: only whole lines are ever shown
private val ANSWER_LINE_HEIGHT = 21.sp
private const val DIM_MS = 450
private const val ANSWER_FADE_MS = 500
private const val EDGE_COLOR_MS = 600
private const val EDGE_GLASS_ALPHA = 0.22f // edge button over the glow: dark glass the glow shows through
private const val DISABLED_ALPHA = 0.38f
private val CONTROL_SIZE = 36.dp
private val CONTROL_ROW_HEIGHT = 44.dp
private val CONTROL_ICON_SIZE = 20.dp
private val CONTROL_GAP = 6.dp
private val HINT_GAP = 3.dp
private val EDGE_GAP = 8.dp // controls row to edge button; the list fades out over this band
private val TICK = HapticFeedbackType.SegmentTick

/**
 * Gemini-style voice screen: text in the middle, glow at the bottom, mic on the bottom edge and
 * four small controls above it. The edge button never moves or shrinks; the controls sit in the
 * same place in every state, and only an answer too long for the screen scrolls them down.
 */
@Composable
fun VoiceScreen(
    state: UiState,
    muted: Boolean,
    onEdgeButton: () -> Unit,
    onKeyboard: () -> Unit,
    onConversation: () -> Unit,
    onToggleMute: () -> Unit,
    onOpenPhone: () -> Unit,
    onTap: () -> Unit,
    thread: List<ChatMessage> = emptyList(), // the phone's messages: whether the answer's chips are still live
    onReply: (messageId: String, label: String) -> Unit = { _, _ -> },
    onOpenBlock: (messageId: String, kind: String, nth: Int) -> Unit = { _, _, _ -> },
    pauseEnds: Boolean = false, // otherwise the user has to end dictation, and is told how
) {
    val answer = state as? UiState.Answer
    val answering = answer != null
    val listening = state is UiState.Listening
    val sending = state is UiState.Sending // a send in flight always finishes, so new input waits
    // A fresh list per answer, so a new answer opens at its first line (a streaming update keeps the position).
    val listState = remember(answering) { TransformingLazyColumnState() }
    val haptics = LocalHapticFeedback.current
    // Reply chips come into view with their question, not with the controls under them.
    val chipsId = answer?.messages?.lastOrNull { it.replyChips != null }?.id
    val controls = with(LocalDensity.current) { (CONTROL_ROW_HEIGHT + CONTROL_GAP * 2).toPx() }
    LaunchedEffect(chipsId) {
        if (chipsId == null) return@LaunchedEffect
        withFrameNanos {} // laid out by now
        listState.scrollBy(-controls)
    }
    LaunchedEffect(listening, answering) { if (listening || answering) haptics.performHapticFeedback(TICK) }

    val config = LocalConfiguration.current
    val screenHeight = config.screenHeightDp.dp
    val screenWidth = config.screenWidthDp.dp
    // The list ends above the edge button, which is placed by hand so it never shrinks on scroll.
    val top = screenHeight * VERTICAL_MARGIN_FRACTION
    val bottomSpace = EDGE_BUTTON_HEIGHT + EDGE_GAP
    val padding = PaddingValues(start = screenWidth * CONTENT_MARGIN_FRACTION, end = screenWidth * CONTENT_MARGIN_FRACTION, top = top, bottom = bottomSpace)
    // Exactly the room above the controls, so short states never scroll and the controls never move.
    val statusHeight = screenHeight - top - bottomSpace - CONTROL_ROW_HEIGHT - CONTROL_GAP
    // An answer too long for that room fills the screen down to the edge button, so the controls wait below the fold.
    val answerFill = screenHeight - top - EDGE_BUTTON_HEIGHT - CONTROL_GAP

    val glow = state.glowMode
    val edgeContainer by animateColorAsState(
        if (glow == GlowMode.Rim) DuetColors.Accent else Color.Black.copy(alpha = EDGE_GLASS_ALPHA), tween(EDGE_COLOR_MS), label = "edge",
    )
    val edgeContent by animateColorAsState(if (glow == GlowMode.Rim) Color.Black else DuetColors.Text, tween(EDGE_COLOR_MS), label = "edgeIcon")

    Box(
        Modifier
            .fillMaxSize()
            .clickable(interactionSource = null, indication = null, onClickLabel = "Stop speaking", onClick = onTap),
    ) {
        ListeningGlow(glow, (state as? UiState.Listening)?.level ?: 0f, Modifier.fillMaxSize())
        // A long answer scrolled down keeps the clock hidden rather than drawn over its text.
        val atTop by remember(listState) { derivedStateOf { !listState.canScrollBackward } }
        ScreenScaffold(scrollState = listState, contentPadding = padding, timeText = if (atTop) null else ({})) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(CONTROL_GAP, Alignment.Bottom),
                modifier = if (answering) Modifier.fadingEdges() else Modifier,
            ) {
                if (answer != null) {
                    item(key = "answer") {
                        AnswerItem(slot = statusHeight, fill = answerFill) {
                            Column(
                                Modifier.fillMaxWidth().padding(top = screenHeight * ANSWER_TOP_FRACTION),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                val text = answer.text
                                if (text.isNotEmpty()) AnswerText(text, Modifier)
                                for (m in answer.messages) {
                                    m.attachments.forEach { AttachmentButton(it, onOpenPhone) }
                                    DrawingChips(m.drawings) { kind, nth -> onOpenBlock(m.id, kind, nth) }
                                }
                                // Those of the newest message that has any.
                                answer.messages.lastOrNull { it.replyChips != null }?.let { m ->
                                    ReplyChips(m.replyChips!!, thread.isLive(m.id), { onReply(m.id, it) }, onOpenPhone)
                                }
                            }
                        }
                    }
                } else {
                    item(key = "status") {
                        StatusBlock(state, pauseEnds, textMargin = screenWidth * STATUS_EXTRA_MARGIN_FRACTION, Modifier.height(statusHeight))
                    }
                }
                item(key = "controls") {
                    Row(Modifier.height(CONTROL_ROW_HEIGHT), horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP), verticalAlignment = Alignment.CenterVertically) {
                        Control(R.drawable.ic_keyboard, "Type", onKeyboard, enabled = !sending)
                        Control(R.drawable.ic_chat, "Messages", onConversation)
                        Control(if (muted) R.drawable.ic_volume_off else R.drawable.ic_volume_on, if (muted) "Unmute" else "Mute", onToggleMute)
                        Control(R.drawable.ic_phone, "Open on phone", onOpenPhone)
                    }
                }
            }
        }
        EdgeButton(
            onClick = onEdgeButton,
            modifier = Modifier.align(Alignment.BottomCenter),
            enabled = !sending,
            buttonSize = EDGE_BUTTON_SIZE,
            colors = ButtonDefaults.buttonColors(
                containerColor = edgeContainer,
                contentColor = edgeContent,
                disabledContainerColor = edgeContainer,
                disabledContentColor = edgeContent.copy(alpha = DISABLED_ALPHA),
            ),
        ) {
            if (state.offersRetry) {
                Text("Retry")
            } else {
                Icon(painterResource(R.drawable.ic_mic), contentDescription = if (listening) "Done" else "Speak")
            }
        }
    }
}

/**
 * Fades the list (only the list) out near the top, and in the gap above the edge button so text
 * never runs into it; below that it is hidden. The controls, scrolled to the end, sit just above the gap.
 */
private fun Modifier.fadingEdges() = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val end = (size.height - EDGE_BUTTON_HEIGHT.toPx()) / size.height
    val start = end - EDGE_GAP.toPx() / size.height
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, FADE_TOP to Color.Black, start to Color.Black, end to Color.Transparent),
        blendMode = BlendMode.DstIn,
    )
}

/** Main line(s) bottom-anchored so a growing transcript pushes upward, then a one-line hint. */
@Composable
private fun StatusBlock(state: UiState, pauseEnds: Boolean, textMargin: Dp, modifier: Modifier) {
    val measurer = rememberTextMeasurer()
    val (main, hint) = state.words(pauseEnds)
    val dim = state is UiState.Sending || state is UiState.Waiting
    val color by animateColorAsState(if (dim) DuetColors.TextSecondary else DuetColors.Text, tween(DIM_MS), label = "dim")
    val spoken = dim || (state is UiState.Listening && state.partial.isNotEmpty())
    val style = if (spoken) {
        MaterialTheme.typography.bodyLarge.copy(fontSize = TRANSCRIPT_SIZE, lineHeight = TRANSCRIPT_LINE_HEIGHT)
    } else {
        MaterialTheme.typography.titleMedium
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = if (spoken) textMargin else 0.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            val shown = remember(main, style, constraints) { newestWords(measurer, main, style, constraints) }
            Text(shown, color = color, style = style, textAlign = TextAlign.Center)
        }
        Text(
            hint,
            color = DuetColors.TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = HINT_GAP),
        )
    }
}

/**
 * The newest words of [text] that fit in [space] as whole lines (at most [TRANSCRIPT_MAX_LINES]),
 * with a leading ellipsis when the start had to go. Never a line cut in half.
 */
private fun newestWords(measurer: TextMeasurer, text: String, style: TextStyle, space: Constraints): String {
    fun fits(s: String) = measurer.measure(s, style, constraints = Constraints(maxWidth = space.maxWidth))
        .let { it.lineCount <= TRANSCRIPT_MAX_LINES && it.size.height <= space.maxHeight }
    if (fits(text)) return text
    val words = text.split(' ').filter { it.isNotEmpty() }
    var lo = 1 // fewest words to drop, found by bisection: dropping more never makes it taller
    var hi = words.size
    while (lo < hi) {
        val mid = (lo + hi) / 2
        if (fits("…" + words.drop(mid).joinToString(" "))) hi = mid else lo = mid + 1
    }
    return "…" + words.drop(lo).joinToString(" ")
}

/**
 * Exactly [slot] tall when the answer fits there, so the controls below stay where they are in
 * every state. Otherwise at least [fill] tall, so the controls start below the fold, never half
 * visible in the fade.
 */
@Composable
private fun AnswerItem(slot: Dp, fill: Dp, content: @Composable () -> Unit) {
    Layout(content) { measurables, constraints ->
        val p = measurables.single().measure(constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity))
        val height = if (p.height <= slot.roundToPx()) slot.roundToPx() else maxOf(p.height, fill.roundToPx())
        layout(p.width, height) { p.place(0, 0) }
    }
}

@Composable
private fun AnswerText(text: String, modifier: Modifier) {
    val alpha = remember { Animatable(0f) } // fades in once; streamed updates just replace the text
    LaunchedEffect(Unit) { alpha.animateTo(1f, tween(ANSWER_FADE_MS)) }
    Text(
        text,
        color = DuetColors.Text,
        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = ANSWER_LINE_HEIGHT),
        textAlign = TextAlign.Start,
        modifier = modifier.fillMaxWidth().graphicsLayer { this.alpha = alpha.value },
    )
}

@Composable
internal fun Control(icon: Int, label: String, onClick: () -> Unit, size: Dp = CONTROL_SIZE, enabled: Boolean = true) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(size),
        enabled = enabled,
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = DuetColors.Surface,
            contentColor = DuetColors.Text,
            disabledContainerColor = DuetColors.Surface,
            disabledContentColor = DuetColors.Text.copy(alpha = DISABLED_ALPHA),
        ),
    ) {
        Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(CONTROL_ICON_SIZE))
    }
}

private val UiState.glowMode
    get() = when (this) {
        UiState.Idle -> GlowMode.Breathing
        is UiState.Listening -> GlowMode.Voice
        is UiState.Sending -> GlowMode.Drifting
        is UiState.Waiting -> if (late) GlowMode.Rim else GlowMode.Drifting
        else -> GlowMode.Rim
    }

private val UiState.offersRetry
    get() = this == UiState.PhoneNotConnected || this == UiState.SetupNeeded || this == UiState.SendFailed ||
        this == UiState.NotConfirmed || this == UiState.NoSpeech || this == UiState.NoInput

/** Title and hint. Both must stay on one line each on a small round screen. */
private fun UiState.words(pauseEnds: Boolean): Pair<String, String> = when (this) {
    UiState.Idle -> "Ask Duet" to ""
    is UiState.Listening -> partial.ifEmpty { "Ask Duet" } to if (pauseEnds || partial.isEmpty()) "Listening…" else "Tap mic when done"
    is UiState.Sending -> text to "Sending…"
    is UiState.Waiting -> text to if (late) "Duet will reply in Messages" else "Waiting for Duet…"
    is UiState.Answer -> text to ""
    UiState.PhoneNotConnected -> "Phone not connected" to "Check Bluetooth"
    UiState.SetupNeeded -> "Set up your phone" to "Open Duet Watch there"
    UiState.SendFailed -> "Not sent" to "Phone couldn't deliver it"
    UiState.NotConfirmed -> "Not confirmed" to "Check Messages, then retry"
    UiState.NeedsPhone -> "Finish on phone" to "Tap send in Duet"
    UiState.PhoneLocked -> "Phone is locked" to "Sends when you unlock it"
    UiState.NoSpeech -> "Didn't catch that" to "Try again"
    UiState.NoInput -> "Can't take input" to "No voice or keyboard found"
}
