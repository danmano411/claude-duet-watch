package app.duetwatch.wear.ui

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.itemsIndexed
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.CompactButton
import androidx.wear.compose.material3.EdgeButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import app.duetwatch.shared.Attachment
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.Chips
import app.duetwatch.shared.Part
import app.duetwatch.shared.Status
import app.duetwatch.shared.blockLabel
import app.duetwatch.shared.drawings
import app.duetwatch.shared.isLive
import app.duetwatch.shared.prose
import app.duetwatch.shared.replyChips
import app.duetwatch.shared.links
import app.duetwatch.wear.R

// Tune on the watch.
private const val BUBBLE_MAX_WIDTH_FRACTION = 0.82f
private val BUBBLE_RADIUS = 16.dp
private val BUBBLE_SENDER_CORNER = 4.dp // the top corner on the sender's side
private val BUBBLE_PADDING_H = 12.dp
private val BUBBLE_PADDING_V = 8.dp
private val ITEM_GAP = 4.dp
private val REPLY_GAP = 4.dp
private val REPLY_PADDING = 6.dp // three short words fit beside each other on the smaller watch
private val META_GAP = 2.dp // timestamp/status to bubble
private val STATUS_TOUCH_PADDING = 10.dp // makes a small tappable label a usable target
private const val TIME_GAP_MS = 10 * 60 * 1000L // show a timestamp when messages are further apart
private val IncomingColor = DuetColors.Surface
private val OutgoingColor = DuetColors.AccentMuted

/** Samsung Messages style thread, oldest at the top, opening on the newest message. */
@Composable
fun ConversationScreen(
    messages: List<ChatMessage>,
    onMic: () -> Unit,
    onKeyboard: () -> Unit,
    onOpenPhone: () -> Unit,
    onFinishOnPhone: (messageId: String) -> Unit,
    onLockPhone: (() -> Unit)?, // null: the phone app is not set up to lock
    onOpenLink: (url: String) -> Unit = {},
    onReply: (messageId: String, label: String) -> Unit = { _, _ -> },
    onOpenBlock: (messageId: String, kind: String, nth: Int) -> Unit = { _, _, _ -> },
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val screenWidth = LocalConfiguration.current.screenWidthDp.dp
    val newestId = messages.lastOrNull()?.id
    LaunchedEffect(newestId) {
        listState.scrollToItem(maxOf(messages.size, 1)) // the controls, after the newest message
        // A newest message taller than the screen opens at its first line, not its last.
        val info = listState.layoutInfo
        val newest = info.visibleItems.firstOrNull { it.key == newestId } ?: return@LaunchedEffect
        if (newest.offset < info.beforeContentPadding) {
            listState.scrollToItem(newest.index, info.viewportSize.height / 2 - info.beforeContentPadding - newest.measuredHeight / 2)
        }
    }
    // Opening on the newest message is not a scroll, so the clock would stay over the rows above it.
    val atTop by remember { derivedStateOf { !listState.canScrollBackward } }

    ScreenScaffold(
        scrollState = listState,
        contentPadding = screenPadding(),
        timeText = if (atTop) null else ({}),
        edgeButton = {
            EdgeButton(onClick = onMic, buttonSize = EDGE_BUTTON_SIZE) {
                Icon(painterResource(R.drawable.ic_mic), contentDescription = "Speak")
            }
        },
    ) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(ITEM_GAP, Alignment.Bottom),
        ) {
            if (messages.isEmpty()) {
                item(key = "empty") {
                    Text("No messages yet", color = DuetColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
                }
            }
            itemsIndexed(messages, key = { _, m -> m.id }) { i, m ->
                val previous = messages.getOrNull(i - 1)
                MessageItem(
                    m,
                    showTime = previous == null || m.timeMillis - previous.timeMillis > TIME_GAP_MS,
                    maxBubbleWidth = screenWidth * BUBBLE_MAX_WIDTH_FRACTION,
                    onFinishOnPhone = { onFinishOnPhone(m.id) },
                    onOpenPhone = onOpenPhone,
                    onOpenLink = onOpenLink,
                    chipsLive = messages.isLive(m.id),
                    onReply = { label -> onReply(m.id, label) },
                    onOpenBlock = { kind, nth -> onOpenBlock(m.id, kind, nth) },
                    modifier = Modifier
                        .transformedHeight(this, spec)
                        .graphicsLayer { with(spec) { applyContainerTransformation(scrollProgress) } },
                )
            }
            item(key = "controls") {
                Row(Modifier.padding(top = ITEM_GAP), horizontalArrangement = Arrangement.spacedBy(ITEM_GAP * 2)) {
                    Control(R.drawable.ic_keyboard, "Type", onKeyboard)
                    Control(R.drawable.ic_phone, "Open on phone", onOpenPhone)
                    if (onLockPhone != null) Control(R.drawable.ic_lock, "Lock phone", onLockPhone)
                }
            }
        }
    }
}

@Composable
private fun MessageItem(
    m: ChatMessage,
    showTime: Boolean,
    maxBubbleWidth: Dp,
    onFinishOnPhone: () -> Unit,
    onOpenPhone: () -> Unit,
    onOpenLink: (String) -> Unit,
    chipsLive: Boolean,
    onReply: (label: String) -> Unit,
    onOpenBlock: (kind: String, nth: Int) -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    // Where a message stops short, its last word may be half a URL, which would open somewhere else.
    val prose = remember(m) { m.prose }
    val chips = remember(m) { m.replyChips }
    val drawings = remember(m) { m.drawings }
    val links = remember(prose, m.cut) { links(if (m.cut) prose.dropLastWhile { !it.isWhitespace() } else prose) }
    val side = if (m.fromUser) Alignment.End else Alignment.Start
    Column(modifier.fillMaxWidth(), horizontalAlignment = side) {
        if (showTime) {
            Text(
                DateUtils.formatDateTime(context, m.timeMillis, timeFlags(m.timeMillis)),
                color = DuetColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(vertical = META_GAP),
            )
        }
        if (prose.isNotBlank() || (chips == null && drawings.isEmpty())) { // a message that is only blocks has no bubble
            Box(
                Modifier
                    .widthIn(max = maxBubbleWidth)
                    .background(if (m.fromUser) OutgoingColor else IncomingColor, bubbleShape(m.fromUser))
                    .padding(horizontal = BUBBLE_PADDING_H, vertical = BUBBLE_PADDING_V),
            ) {
                Text(
                    prose,
                    color = DuetColors.Text,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (m.cut) PhoneLabel("Rest is on the phone", onOpenPhone)
        if (links.isNotEmpty()) ChipRow(links.map { it.label }, R.drawable.ic_phone, TextOverflow.StartEllipsis) { onOpenLink(links[it].url) }
        m.attachments.forEach { AttachmentButton(it, onOpenPhone) }
        DrawingChips(drawings, onOpenBlock)
        if (chips != null) ReplyChips(chips, chipsLive, onReply, onOpenPhone)
        if (m.fromUser && m.status == Status.NEEDS_PHONE) {
            // Opens the hand-off to Duet on the phone again.
            PhoneLabel("Finish on phone", onFinishOnPhone)
        } else if (m.fromUser && (m.status == Status.FAILED || m.status == Status.HELD)) {
            Text(
                if (m.status == Status.HELD) "Sends when phone unlocks" else "Not sent",
                color = DuetColors.TextSecondary,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = META_GAP),
            )
        }
    }
}

/** A file, link or task. It opens the phone and sends nothing. */
@Composable
internal fun AttachmentButton(a: Attachment, onOpenPhone: () -> Unit) {
    Button(
        onClick = onOpenPhone,
        modifier = Modifier.padding(top = META_GAP).fillMaxWidth(),
        colors = ButtonDefaults.filledTonalButtonColors(),
        icon = { Icon(painterResource(R.drawable.ic_phone), contentDescription = "Open on phone", tint = DuetColors.Accent) },
        secondaryLabel = { Text(a.detail, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        label = { Text(a.name, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
    )
}

/** A small tappable line under a bubble that leads to the phone. */
@Composable
private fun PhoneLabel(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = DuetColors.Accent,
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier
            .clickable(onClickLabel = "Open on phone", onClick = onClick)
            .padding(horizontal = STATUS_TOUCH_PADDING, vertical = STATUS_TOUCH_PADDING),
    )
}

/**
 * One-tap replies, greyed out unless [live]. The chip to the phone, where a label was dropped,
 * sends nothing, so it always works.
 */
@Composable
internal fun ReplyChips(chips: Chips, live: Boolean, onReply: (label: String) -> Unit, onOpenPhone: () -> Unit) {
    if (chips.labels.isNotEmpty()) EvenRow {
        chips.labels.forEach { label ->
            CompactButton(
                onClick = { onReply(label) },
                enabled = live,
                colors = ButtonDefaults.filledTonalButtonColors(),
                contentPadding = PaddingValues(horizontal = REPLY_PADDING),
                label = { Text(label, Modifier.fillMaxWidth(), textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            )
        }
    }
    if (chips.openOnPhone) ChipRow(listOf("Open on phone"), R.drawable.ic_phone) { onOpenPhone() }
}

/** Its children all get the same width: beside each other when each fits its share of the line, or else one per line. */
@Composable
private fun EvenRow(content: @Composable () -> Unit) = Layout(content, Modifier.fillMaxWidth().padding(top = META_GAP)) { chips, limits ->
    val gap = REPLY_GAP.roundToPx()
    val share = (limits.maxWidth - gap * (chips.size - 1)) / chips.size
    val oneLine = chips.all { it.maxIntrinsicWidth(limits.maxHeight) <= share }
    val placed = chips.map { it.measure(limits.copy(minWidth = if (oneLine) share else limits.maxWidth, maxWidth = if (oneLine) share else limits.maxWidth, minHeight = 0)) }
    layout(limits.maxWidth, if (oneLine) placed.maxOf { it.height } else placed.sumOf { it.height }) {
        var at = 0
        placed.forEach {
            if (oneLine) it.placeRelative(at, 0) else it.placeRelative(0, at)
            at += if (oneLine) share + gap else it.height
        }
    }
}

/** One chip per drawing of a message. It opens the screen that draws it: the [nth] of its kind in the message. */
@Composable
internal fun DrawingChips(drawings: List<Part.Drawn>, onOpen: (kind: String, nth: Int) -> Unit) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // A label may take two lines; AM or PM does not go to the second one alone.
    val labels = drawings.map { blockLabel(it, is24Hour = is24Hour).replace(" AM", "\u00A0AM").replace(" PM", "\u00A0PM") }
    if (drawings.isNotEmpty()) ChipRow(labels, R.drawable.ic_open, lines = 2) { i ->
        val kind = drawings[i].screen
        onOpen(kind, drawings.take(i).count { it.screen == kind })
    }
}

/** One small button per label, under a bubble; short ones share a line. A host is cut at its start ([overflow]): its end says whose it is. [onClick] gets the label's place in the list. */
@Composable
fun ChipRow(
    labels: List<String>,
    @DrawableRes icon: Int?,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    enabled: Boolean = true,
    lines: Int = 1,
    onClick: (Int) -> Unit,
) {
    FlowRow(Modifier.padding(top = META_GAP), horizontalArrangement = Arrangement.spacedBy(META_GAP)) {
        labels.forEachIndexed { i, label ->
            CompactButton(
                onClick = { onClick(i) },
                enabled = enabled,
                colors = ButtonDefaults.filledTonalButtonColors(),
                icon = icon?.let { { Icon(painterResource(it), contentDescription = null, tint = DuetColors.Accent) } },
                label = { Text(label, maxLines = lines, overflow = overflow) },
            )
        }
    }
}

private fun bubbleShape(fromUser: Boolean) = if (fromUser) {
    RoundedCornerShape(topStart = BUBBLE_RADIUS, topEnd = BUBBLE_SENDER_CORNER, bottomEnd = BUBBLE_RADIUS, bottomStart = BUBBLE_RADIUS)
} else {
    RoundedCornerShape(topStart = BUBBLE_SENDER_CORNER, topEnd = BUBBLE_RADIUS, bottomEnd = BUBBLE_RADIUS, bottomStart = BUBBLE_RADIUS)
}

private fun timeFlags(time: Long) = if (DateUtils.isToday(time)) {
    DateUtils.FORMAT_SHOW_TIME
} else {
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME
}
