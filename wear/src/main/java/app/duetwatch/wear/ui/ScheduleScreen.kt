package app.duetwatch.wear.ui

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.GestureInclusion
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.HorizontalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.RotaryScrollableDefaults
import androidx.wear.compose.foundation.rotary.RotarySnapLayoutInfoProvider
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.HorizontalPageIndicator
import androidx.wear.compose.material3.HorizontalPagerScaffold
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import app.duetwatch.shared.Day
import app.duetwatch.shared.Event
import app.duetwatch.shared.Lane
import app.duetwatch.shared.SHORTEST_MINUTES
import app.duetwatch.shared.drawnEnd
import app.duetwatch.shared.lanes
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.temporal.ChronoUnit
import java.util.Formatter
import java.util.TimeZone
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

// Tune on the watch.
private const val HEADER_TOP_FRACTION = 0.06f
private const val HOURS_MARGIN_FRACTION = 0.11f // hour labels clear of the round edge over most of the height
private const val BOTTOM_FRACTION = 0.3f // room below the last hour, so it scrolls up to where the screen is wide
private const val FADE_FROM = 0.72f // of the timeline: below, the round edge cuts it, so it fades out
private const val FADE_TO = 0.93f
private val FADE_TOP = 6.dp
private val HOURS_GAP = 6.dp // hour labels to boxes
private val BOX_GAP = 2.dp // between two events, one after the other or side by side
private val BOX_RADIUS = 5.dp
private val BOX_PADDING_H = 5.dp
private val BOX_PADDING_V = 3.dp
private val HOUR_LINE = 1.dp
private val NOW_LINE = 1.5.dp
private val NOW_DOT = 3.dp // radius
private const val SWIPE_BACK_FRACTION = 0.15f
private const val MINUTE_MS = 60_000L

/**
 * One page per day, opening at [openAt]: hours down the left, events as boxes, a line at the
 * present. The bezel moves an hour per detent, a swipe changes the day. [arrived]: when Duet sent it.
 */
@Composable
fun ScheduleScreen(days: List<Day>, openAt: LocalDate, arrived: String) {
    val pager = rememberPagerState(days.indexOfFirst { it.date == openAt }) { days.size }
    val now by rememberNow()
    var event by remember { mutableStateOf<Event?>(null) }
    var showEvent by remember { mutableStateOf(false) } // apart from event, which stays while the dialog closes

    HorizontalPagerScaffold(pager, pageIndicator = if (days.size > 1) ({ HorizontalPageIndicator(pager) }) else null) {
        HorizontalPager(pager, gestureInclusion = SwipeBackAtTheEdge, key = { days[it].date }) { page ->
            AnimatedPage(page, pager) {
                DayPage(days[page], arrived, now) {
                    event = it
                    showEvent = true
                }
            }
        }
    }
    Dialog(visible = showEvent, onDismissRequest = { showEvent = false }) { event?.let { EventScreen(it) } }
}

/** A swipe from the left edge leaves the screen, on any day and not only the first. */
private object SwipeBackAtTheEdge : GestureInclusion {
    override fun ignoreGestureStart(offset: Offset, layoutCoordinates: LayoutCoordinates) =
        offset.x < layoutCoordinates.size.width * SWIPE_BACK_FRACTION
}

@Composable
private fun DayPage(day: Day, arrived: String, now: Instant, onEvent: (Event) -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val screenWidth = config.screenWidthDp.dp
    val screenHeight = config.screenHeightDp.dp
    val style = MaterialTheme.typography.labelSmall

    val midnight = day.date.atStartOfDay()
    fun minutes(t: LocalDateTime) = ChronoUnit.MINUTES.between(midnight, t).toInt()
    // The present where the events are, whatever zone the watch is in.
    val first = day.events.first()
    val nowMinutes = minutes(now.atOffset(first.start.offset).toLocalDateTime())
    val hours = maxOf(24, (day.events.maxOf { minutes(it.drawnEnd) } + 59) / 60) // the last event may run past midnight
    val isNow = nowMinutes in 0 until hours * 60

    // The shortest event holds one line of text, at any font size.
    val line = with(density) { style.lineHeight.toDp() }
    val hour = with(density) { ((line + BOX_GAP) * (60 / SHORTEST_MINUTES.toInt())).roundToPx().toDp() }
    val top = line / 2 + FADE_TOP // of midnight's line, so its label is whole
    val firstHour = (if (isNow) nowMinutes else minutes(first.start.toLocalDateTime())) / 60
    val scroll = rememberScrollState(with(density) { hour.roundToPx() } * firstHour)

    val measurer = rememberTextMeasurer()
    val labels = remember(context, style, day.date, hours) {
        List(hours + 1) { h ->
            val t = midnight.plusHours(h.toLong()).atOffset(first.start.offset)
            measurer.measure(context.time(t, flags = DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_TIME), style)
        }
    }
    val boxesLeft = screenWidth * HOURS_MARGIN_FRACTION + with(density) { labels.maxOf { it.size.width }.toDp() } + HOURS_GAP
    val boxesWidth = screenWidth * (1 - CONTENT_MARGIN_FRACTION) - boxesLeft

    ScreenScaffold(scroll, timeText = {}) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(top = screenHeight * HEADER_TOP_FRACTION), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(context.day(first.start), style = MaterialTheme.typography.titleSmall)
                Text(arrived, color = DuetColors.TextSecondary, style = style, maxLines = 1)
            }
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .fadingEnds()
                    .requestFocusOnHierarchyActive()
                    .rotaryScrollable(hourSnap(scroll, with(density) { hour.toPx() }), remember { FocusRequester() })
                    .verticalScroll(scroll),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(top + hour * hours + screenHeight * BOTTOM_FRACTION)
                        .drawBehind {
                            val left = boxesLeft.toPx()
                            labels.forEachIndexed { h, label ->
                                val y = (top + hour * h).toPx()
                                drawLine(DuetColors.Surface, Offset(left, y), Offset(size.width, y), HOUR_LINE.toPx())
                                drawText(label, DuetColors.TextSecondary, Offset(left - HOURS_GAP.toPx() - label.size.width, y - label.size.height / 2))
                            }
                        },
                ) {
                    val lanes = remember(day) { lanes(day.events) }
                    fun y(minutes: Int) = top + hour * minutes / 60
                    fun Modifier.place(l: Lane): Modifier {
                        val from = y(minutes(l.event.start.toLocalDateTime()))
                        val width = boxesWidth / l.lanes
                        return offset(boxesLeft + width * l.lane, from + BOX_GAP / 2)
                            .size(width - BOX_GAP, y(minutes(l.event.drawnEnd)) - from - BOX_GAP)
                            .clip(RoundedCornerShape(BOX_RADIUS))
                    }
                    // The line at the present lies on the boxes but under their text.
                    for (l in lanes) Box(Modifier.place(l).background(DuetColors.AccentMuted))
                    if (isNow) NowLine(Modifier.padding(start = boxesLeft).offset(y = y(nowMinutes)))
                    for (l in lanes) {
                        val from = y(minutes(l.event.start.toLocalDateTime()))
                        EventText(l, above = { scroll.value - with(density) { from.roundToPx() } }, onClick = { onEvent(l.event) }, Modifier.place(l))
                    }
                }
            }
        }
    }
}

@Composable
private fun NowLine(modifier: Modifier) = Canvas(modifier.fillMaxWidth()) {
    drawLine(DuetColors.Accent, Offset.Zero, Offset(size.width, 0f), NOW_LINE.toPx())
    drawCircle(DuetColors.Accent, NOW_DOT.toPx(), Offset.Zero)
}

/**
 * Title, time and place, as many as fit as whole lines, the title first. They stay in view while a
 * long event scrolls: [above] is how much of the box, in pixels, is over the top of the timeline.
 */
@Composable
private fun EventText(l: Lane, above: () -> Int, onClick: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val e = l.event
    val style = MaterialTheme.typography.labelSmall
    val details = when {
        l.lanes > 2 -> emptyList() // hardly room for the title
        l.lanes == 2 -> listOfNotNull(context.time(e.start).trimEnd { !it.isDigit() }, e.place) // nor for the end, or AM
        e.end.toLocalDate() > e.start.toLocalDate() -> listOfNotNull(context.time(e.start), e.place) // the range would name both days
        else -> listOfNotNull(context.time(e.start, e.end), e.place)
    }
    Layout(
        content = {
            Text(e.title, style = style, overflow = TextOverflow.Ellipsis)
            for (d in details) Text(d, color = DuetColors.TextSecondary, style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        modifier = modifier
            .clickable(onClickLabel = "Show event", onClick = onClick)
            .clearAndSetSemantics { contentDescription = context.spoken(e) } // in place of the texts, not of the click
            .padding(horizontal = BOX_PADDING_H),
    ) { texts, box ->
        val loose = box.copy(minWidth = 0, minHeight = 0)
        val rest = texts.drop(1).map { it.measure(loose) }
        // The title leaves room for the time, but always has a line itself.
        val forTitle = box.maxHeight - (rest.firstOrNull()?.height ?: 0)
        val title = texts[0].measure(loose.copy(maxHeight = maxOf(forTitle, ceil(style.lineHeight.toPx()).toInt())))
        var free = box.maxHeight - title.height
        for (t in rest) if (t.height <= free) free -= t.height
        val margin = (free / 2).coerceIn(0, BOX_PADDING_V.roundToPx())
        layout(box.maxWidth, box.maxHeight) {
            var y = (above() + margin).coerceIn(margin, maxOf(box.maxHeight - title.height - margin, margin))
            title.place(0, y)
            y += title.height
            for (t in rest) {
                if (y + t.height > box.maxHeight) break
                t.place(0, y)
                y += t.height
            }
        }
    }
}

/** The whole of one event. */
@Composable
internal fun EventScreen(e: Event) {
    val context = LocalContext.current
    val listState = rememberTransformingLazyColumnState()
    ScreenScaffold(listState, contentPadding = screenPadding()) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) {
            item { Text(e.title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center) }
            item { Text(context.time(e.start, e.end), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) }
            item { Text(context.day(e.start), color = DuetColors.TextSecondary, style = MaterialTheme.typography.bodyMedium) }
            e.place?.let { item { Text(it, color = DuetColors.TextSecondary, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center) } }
        }
    }
}

/** One detent of the bezel is one hour, from wherever a finger left the timeline to the next full one. */
@Composable
private fun hourSnap(scroll: ScrollState, hour: Float) = RotaryScrollableDefaults.snapBehavior(
    scroll,
    remember(scroll, hour) {
        object : RotarySnapLayoutInfoProvider {
            override val averageItemSize = hour
            override val currentItemIndex get() = (scroll.value / hour).roundToInt()
            override val currentItemOffset get() = scroll.value - currentItemIndex * hour
            override val totalItemCount get() = ceil(scroll.maxValue / hour).toInt() + 1 // the last one stops short, at the end
        }
    },
)

private fun Modifier.fadingEnds() = graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen).drawWithContent {
    drawContent()
    drawRect(
        Brush.verticalGradient(
            0f to Color.Transparent, FADE_TOP.toPx() / size.height to Color.Black, FADE_FROM to Color.Black, FADE_TO to Color.Transparent,
        ),
        blendMode = BlendMode.DstIn,
    )
}

/** The present, each minute and whenever the screen comes back: a timer alone stands still while the watch sleeps. */
@Composable
private fun rememberNow(): State<Instant> {
    val owner = LocalLifecycleOwner.current
    return produceState(Instant.now(), owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                value = Instant.now()
                delay(MINUTE_MS - System.currentTimeMillis() % MINUTE_MS)
            }
        }
    }
}

/** In the wall time of the event's own offset, 12 or 24 hours as set on the watch. */
private fun Context.time(from: OffsetDateTime, to: OffsetDateTime = from, flags: Int = DateUtils.FORMAT_SHOW_TIME) =
    DateUtils.formatDateRange(
        this, Formatter(), from.toInstant().toEpochMilli(), to.toInstant().toEpochMilli(), flags, TimeZone.getTimeZone(from.offset).id,
    ).toString()

private fun Context.day(at: OffsetDateTime) =
    time(at, flags = DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL or DateUtils.FORMAT_NO_YEAR)

private fun Context.spoken(e: Event) = listOfNotNull(e.title, "${time(e.start)} to ${time(e.end)}", e.place).joinToString()
