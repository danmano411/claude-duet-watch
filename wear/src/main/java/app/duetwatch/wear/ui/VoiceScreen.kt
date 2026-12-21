package app.duetwatch.wear.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import androidx.wear.compose.material3.ScreenScaffoldDefaults
import androidx.wear.compose.material3.Text
import app.duetwatch.wear.R
import app.duetwatch.wear.UiState

// Tune on the watch.
private const val STATUS_EXTRA_MARGIN_FRACTION = 0.03f // on top of the list margin: centered lines sit high on the curve
private const val ANSWER_TOP_FRACTION = 0.08f // first answer line clear of the top curve
private const val FADE_TOP = 0.14f // a scrolling answer fades out over the top 14% of the screen
private val TRANSCRIPT_SIZE = 18.sp
private val TRANSCRIPT_LINE_HEIGHT = 22.sp
private val ANSWER_LINE_HEIGHT = 21.sp
private const val DIM_MS = 450
private const val ANSWER_FADE_MS = 500
private const val EDGE_COLOR_MS = 600
private const val EDGE_GLASS_ALPHA = 0.22f // edge button over the glow: dark glass the glow shows through
private val CONTROL_SIZE = 36.dp
private val CONTROL_ROW_HEIGHT = 48.dp // touch targets are taller than the drawn buttons
private val CONTROL_ICON_SIZE = 20.dp
private val CONTROL_GAP = 6.dp
private val HINT_GAP = 4.dp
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
) {
    val answer = (state as? UiState.Answer)?.text
    val answering = answer != null
    val listening = state is UiState.Listening
    // A fresh list per answer, so a new answer opens at its first line (a streaming update keeps the position).
    val listState = remember(answering) { TransformingLazyColumnState() }
    val haptics = LocalHapticFeedback.current
    LaunchedEffect(listening, answering) { if (listening || answering) haptics.performHapticFeedback(TICK) }

    val config = LocalConfiguration.current
    val screenHeight = config.screenHeightDp.dp
    val screenWidth = config.screenWidthDp.dp
    // The list ends above the edge button, which is placed by hand so it never shrinks on scroll.
    val bottomSpace = EDGE_BUTTON_HEIGHT + ScreenScaffoldDefaults.EdgeButtonSpacing
    val padding = PaddingValues(
        start = screenWidth * CONTENT_MARGIN_FRACTION,
        end = screenWidth * CONTENT_MARGIN_FRACTION,
        top = screenHeight * VERTICAL_MARGIN_FRACTION,
        bottom = bottomSpace,
    )
    // Exactly the room above the controls, so short states never scroll.
    val statusHeight = screenHeight * (1 - VERTICAL_MARGIN_FRACTION) - bottomSpace - CONTROL_ROW_HEIGHT - CONTROL_GAP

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
        ScreenScaffold(scrollState = listState, contentPadding = padding) { contentPadding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = contentPadding,
                verticalArrangement = Arrangement.spacedBy(CONTROL_GAP, Alignment.Bottom),
                modifier = if (answering) Modifier.fadingEdges() else Modifier,
            ) {
                if (answer != null) {
                    item(key = "answer") {
                        AnswerText(answer, Modifier.heightIn(min = statusHeight).padding(top = screenHeight * ANSWER_TOP_FRACTION))
                    }
                } else {
                    item(key = "status") {
                        StatusBlock(state, Modifier.height(statusHeight).padding(horizontal = screenWidth * STATUS_EXTRA_MARGIN_FRACTION))
                    }
                }
                item(key = "controls") {
                    Row(Modifier.height(CONTROL_ROW_HEIGHT), horizontalArrangement = Arrangement.spacedBy(CONTROL_GAP), verticalAlignment = Alignment.CenterVertically) {
                        Control(R.drawable.ic_keyboard, "Type", onKeyboard)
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
            buttonSize = EDGE_BUTTON_SIZE,
            colors = ButtonDefaults.buttonColors(containerColor = edgeContainer, contentColor = edgeContent),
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
 * never runs into it. The controls, when scrolled to the end, sit just above that gap.
 */
private fun Modifier.fadingEdges() = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    val end = (size.height - EDGE_BUTTON_HEIGHT.toPx()) / size.height
    val start = end - ScreenScaffoldDefaults.EdgeButtonSpacing.toPx() / size.height
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, FADE_TOP to Color.Black, start to Color.Black, end to Color.Transparent),
        blendMode = BlendMode.DstIn,
    )
}

/** Main line(s) bottom-anchored so a growing transcript pushes upward, then a one-line hint. */
@Composable
private fun StatusBlock(state: UiState, modifier: Modifier) {
    val (main, hint) = state.words()
    val dim = state is UiState.Sending || state is UiState.Waiting
    val color by animateColorAsState(if (dim) DuetColors.TextSecondary else DuetColors.Text, tween(DIM_MS), label = "dim")
    val spoken = dim || (state is UiState.Listening && state.partial.isNotEmpty())
    val style = if (spoken) {
        MaterialTheme.typography.bodyLarge.copy(fontSize = TRANSCRIPT_SIZE, lineHeight = TRANSCRIPT_LINE_HEIGHT)
    } else {
        MaterialTheme.typography.titleMedium
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.weight(1f).fillMaxWidth().clipToBounds(), contentAlignment = Alignment.BottomCenter) {
            Text(
                main,
                color = color,
                style = style,
                textAlign = TextAlign.Center,
                modifier = Modifier.wrapContentHeight(Alignment.Bottom, unbounded = true),
            )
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
internal fun Control(icon: Int, label: String, onClick: () -> Unit, size: Dp = CONTROL_SIZE) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(size),
        colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = DuetColors.Surface, contentColor = DuetColors.Text),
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
    get() = this == UiState.PhoneNotConnected || this == UiState.SetupNeeded ||
        this == UiState.SendFailed || this == UiState.NoSpeech

/** Title and hint. Both must stay on one line each on a small round screen. */
private fun UiState.words(): Pair<String, String> = when (this) {
    UiState.Idle -> "Ask Duet" to ""
    is UiState.Listening -> partial.ifEmpty { "Ask Duet" } to "Listening…"
    is UiState.Sending -> text to "Sending…"
    is UiState.Waiting -> text to if (late) "Duet will reply in Messages" else "Waiting for Duet…"
    is UiState.Answer -> text to ""
    UiState.PhoneNotConnected -> "Phone not connected" to "Check Bluetooth"
    UiState.SetupNeeded -> "Set up your phone" to "Open Duet Watch there"
    UiState.SendFailed -> "Not sent" to "Phone couldn't deliver it"
    UiState.NeedsPhone -> "Finish on phone" to "Tap send in Duet"
    UiState.NoSpeech -> "Didn't catch that" to "Try again"
}
