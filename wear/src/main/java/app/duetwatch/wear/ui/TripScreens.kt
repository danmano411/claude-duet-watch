package app.duetwatch.wear.ui

import android.text.format.DateFormat
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import app.duetwatch.shared.Leg
import app.duetwatch.shared.StopDay
import app.duetwatch.shared.clock
import app.duetwatch.shared.daysLater
import app.duetwatch.shared.mapUrl
import app.duetwatch.shared.remaining
import app.duetwatch.shared.spoken
import java.time.OffsetDateTime

/** The legs top to bottom, under the time left to the next departure. [openAt]: the leg to open at. */
@Composable
fun RouteScreen(legs: List<Leg>, openAt: Int, arrived: String) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    val awake = isAwake()
    val now by secondsNow(legs, awake) { at -> legs.firstOrNull { it.departs.toInstant() > at }?.departs?.toInstant() }
    val next = legs.firstOrNull { it.departs.toInstant() > now }
    val listState = rememberTransformingLazyColumnState(if (openAt > 0 && next != null) openAt + 1 else openAt)
    val spec = rememberTransformationSpec()
    ScreenScaffold(listState, contentPadding = screenPadding()) { padding ->
        TransformingLazyColumn(
            state = listState,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterVertically),
        ) {
            if (next != null) {
                row(spec) {
                    // Dozing, a time left would stand still and mislead: the time itself stays.
                    val left = if (awake) "in " + remaining(next.departs.toInstant(), now).replace(' ', '\u00A0') else "at " + next.departs.clock(is24Hour)
                    Text("Leaves $left", Modifier.padding(start = 8.dp, top = 12.dp, end = 8.dp), color = DuetColors.Accent, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleSmall)
                }
            }
            for (leg in legs) row(spec) { LegRow(leg, is24Hour) }
            row(spec) { Muted(arrived) }
        }
    }
}

private fun OffsetDateTime.clock(is24Hour: Boolean) = toLocalTime().clock(is24Hour)

/** Two places with a line between them, and each one's local time under it. */
@Composable
private fun LegRow(leg: Leg, is24Hour: Boolean) {
    val between = 20.dp
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics { contentDescription = leg.spoken(is24Hour) },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        leg.carrier?.let { Muted(it) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Place(leg.from, Modifier.weight(1f))
            Box(Modifier.padding(horizontal = 4.dp).width(between - 8.dp).height(1.dp).background(DuetColors.TextSecondary))
            Place(leg.to, Modifier.weight(1f))
        }
        Row {
            val days = leg.daysLater
            Time(leg.departs.clock(is24Hour), Modifier.weight(1f))
            Box(Modifier.width(between))
            Time(leg.arrives.clock(is24Hour), Modifier.weight(1f), if (days == 0L) null else "%+d".format(days))
        }
    }
}

/** Smaller when the longest word would not fit the column: a name breaks between words, never inside one. */
@Composable
private fun Place(name: String, modifier: Modifier) = BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
    val measurer = rememberTextMeasurer()
    val words = name.split(' ')
    // Stepped down and measured each time: a large font setting does not scale all sizes alike.
    val style = generateSequence(MaterialTheme.typography.titleLarge) { it.copy(fontSize = it.fontSize * 0.9f, lineHeight = it.lineHeight * 0.9f) }
        .first { s -> s.fontSize.value < 11 || words.all { measurer.measure(it, s, softWrap = false).size.width <= constraints.maxWidth } }
    Text(name, textAlign = TextAlign.Center, style = style)
}

/** [days] goes under the time where there is no room beside it. */
@Composable
private fun Time(time: String, modifier: Modifier, days: String? = null) = FlowRow(modifier, horizontalArrangement = Arrangement.Center) {
    Text(time, maxLines = 1, style = MaterialTheme.typography.labelMedium)
    days?.let { Text(" $it", color = DuetColors.TextSecondary, style = MaterialTheme.typography.labelMedium) }
}

/** The places by day, opening at the day [openAt]. A tap opens the map on the phone. */
@Composable
fun PlacesScreen(days: List<StopDay>, openAt: Int, arrived: String, onOpenLink: (String) -> Unit) {
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    // Before a day's header: the headers and places of the days above it.
    val listState = rememberTransformingLazyColumnState(days.take(openAt).sumOf { it.stops.size + 1 })
    val spec = rememberTransformationSpec()
    ScreenScaffold(listState, contentPadding = screenPadding()) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (day in days) {
                row(spec) { ListHeader { Text(day.title, textAlign = TextAlign.Center) } }
                for (stop in day.stops) item {
                    val time = stop.time?.clock(is24Hour)
                    Button(
                        onClick = { onOpenLink(stop.mapUrl) },
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec)
                            .semantics { contentDescription = listOfNotNull(stop.name, time, "Open map on phone").joinToString() },
                        transformation = SurfaceTransformation(spec), // the texts are silent: the description says it all
                        colors = ButtonDefaults.filledTonalButtonColors(),
                        secondaryLabel = time?.let { { Text(it, Modifier.clearAndSetSemantics {}, color = DuetColors.TextSecondary) } },
                    ) { Text(stop.name, Modifier.fillMaxWidth().clearAndSetSemantics {}, textAlign = TextAlign.Start, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                }
            }
            row(spec) { Muted(arrived) }
        }
    }
}
