package app.duetwatch.wear.ui

import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import app.duetwatch.shared.Card
import app.duetwatch.shared.Countdown
import app.duetwatch.shared.Day
import app.duetwatch.shared.Drawing
import app.duetwatch.shared.Graph
import app.duetwatch.shared.Progress
import app.duetwatch.shared.Route
import app.duetwatch.shared.SceneLine
import app.duetwatch.shared.StopDay
import app.duetwatch.shared.Table
import app.duetwatch.shared.mergeDays
import app.duetwatch.shared.mergeGraphs
import app.duetwatch.shared.mergeLegs
import app.duetwatch.shared.mergeScenes
import app.duetwatch.shared.mergeStops
import app.duetwatch.shared.mergeTables
import java.util.Collections

/** The screen behind a chip: all blocks of one [kind], as `Part.Drawn.screen` has it, in a turn, drawn together. */
@Composable
fun BlockScreen(kind: String, drawing: Drawing, onOpenLink: (String) -> Unit = {}) {
    val context = LocalContext.current
    // What is drawn may be old by now. Only the day once it is not today's: the line is short.
    val flags = if (DateUtils.isToday(drawing.arrivedAt)) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_ABBREV_MONTH
    val arrived = "Received " + DateUtils.formatDateTime(context, drawing.arrivedAt, flags)
    when (kind) {
        "schedule" -> {
            val days = drawing.values.filterIsInstance<Day>()
            ScheduleScreen(mergeDays(days), openAt = days[drawing.tapped].date, arrived)
        }
        "card" -> CardScreen(drawing.values.filterIsInstance<Card>(), openAt = drawing.tapped, arrived)
        "progress" -> ProgressScreen(drawing.values.filterIsInstance<Progress>(), openAt = drawing.tapped, arrived)
        "countdown" -> CountdownScreen(drawing.values.filterIsInstance<Countdown>(), openAt = drawing.tapped, arrived)
        "route" -> {
            val routes = drawing.values.filterIsInstance<Route>()
            val legs = mergeLegs(routes)
            RouteScreen(legs, openAt = legs.indexOf(routes[drawing.tapped].legs.first()), arrived)
        }
        "places" -> {
            val days = drawing.values.filterIsInstance<StopDay>()
            val merged = mergeStops(days)
            PlacesScreen(merged, openAt = merged.indexOfFirst { it.title == days[drawing.tapped].title }, arrived, onOpenLink)
        }
        "table" -> {
            val tables = drawing.values.filterIsInstance<Table>()
            val tapped = tables[drawing.tapped]
            fun Table.at() = if (headers == tapped.headers) Collections.indexOfSubList(rows, tapped.rows) else -1
            val table = mergeTables(tables).first { it.at() >= 0 }
            TableScreen(table, openAt = table.at(), arrived)
        }
        "graph" -> GraphScreen(mergeGraphs(drawing.values.filterIsInstance<Graph>(), drawing.tapped), arrived)
        "space" -> SpaceScreen(mergeScenes(drawing.values.filterIsInstance<SceneLine>(), drawing.tapped), arrived)
    }
}
