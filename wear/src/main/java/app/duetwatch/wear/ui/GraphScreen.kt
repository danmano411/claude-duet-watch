package app.duetwatch.wear.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.timeTextCurvedText
import app.duetwatch.shared.Graph
import app.duetwatch.shared.GraphLayout
import app.duetwatch.shared.Route
import app.duetwatch.shared.Spot
import app.duetwatch.shared.layout
import app.duetwatch.shared.spoken
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

// Tune on the watch.
private val ZOOMS = listOf(0.5f, 0.75f, 1f, 1.5f, 2f)
private const val SAME_ZOOM = 0.1f // nearer to each other, the zoom that fits takes the place of a step
private const val READABLE_ZOOM = 0.7f
private const val ROOT_UP_FRACTION = 0.29f // of the screen: from the top of the first box to the middle, when not all of a graph fits
private const val ARRIVED_SWEEP = 110f
private val TOP_MARGIN = 26.dp // of a graph that fits: the line at the top edge
private val BOTTOM_MARGIN = 8.dp
private const val TEXT_MAX_EMS = 6.4f // the width of a text
private val BOX_RADIUS = 5.dp
private val BOX_PADDING_H = 8.dp
private val BOX_PADDING_V = 5.dp
private val LABEL_PADDING_H = 3.dp
private val GAP_X = 12.dp
private val GAP_Y = 13.dp
private val LINE = 1.25.dp
private val ARROW = 5.dp

/** The whole graph if its text can be read then, or its first box. A drag moves it, the bezel zooms, a double tap shows all of it. */
@Composable
fun GraphScreen(graph: Graph, arrived: String) {
    val density = LocalDensity.current
    val config = LocalConfiguration.current
    val boxStyle = MaterialTheme.typography.labelMedium.copy(textAlign = TextAlign.Center)
    val labelStyle = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer(cacheSize = 100)
    fun measured(text: String, onLine: Boolean) = with(density) {
        measurer.measure(text, if (onLine) labelStyle else boxStyle, constraints = Constraints(maxWidth = (boxStyle.fontSize.toPx() * TEXT_MAX_EMS).roundToInt()))
    }
    val drawing = remember(graph, density, boxStyle, labelStyle) {
        with(density) {
            layout(graph.edges, GAP_X.toPx(), GAP_Y.toPx()) { text, onLine ->
                val t = measured(text, onLine)
                val width = (0 until t.lineCount).maxOf { t.getLineRight(it) - t.getLineLeft(it) }
                if (onLine) width + 2 * LABEL_PADDING_H.toPx() to t.size.height.toFloat()
                else width + 2 * BOX_PADDING_H.toPx() to t.size.height + 2 * BOX_PADDING_V.toPx()
            }
        }
    }

    val screen = with(density) { config.screenWidthDp.dp.toPx() }
    val center = Offset(drawing.width / 2, drawing.height / 2)
    val fit = with(density) { minOf(1f, (screen - (TOP_MARGIN + BOTTOM_MARGIN).toPx()) / 2 / drawing.reach(center)) }
    val fitMiddle = with(density) { center - Offset(0f, (TOP_MARGIN - BOTTOM_MARGIN).toPx() / 2 / fit) }
    val root = drawing.boxes.values.first()
    val (firstZoom, firstMiddle) = if (fit >= READABLE_ZOOM) fit to fitMiddle else 1f to Offset(root.x, minOf(root.top + screen * ROOT_UP_FRACTION, drawing.height))
    val zoom = remember(drawing) { Animatable(firstZoom) }
    val middle = remember(drawing) { // the point of the graph in the middle of the screen
        Animatable(firstMiddle, Offset.VectorConverter)
            .apply { updateBounds(Offset(0f, minOf(fitMiddle.y, 0f)), Offset(drawing.width, drawing.height)) } // some of it stays on screen
    }
    val scope = rememberCoroutineScope()
    val stops = remember(fit) { (ZOOMS.filter { abs(it - fit) > SAME_ZOOM } + fit).sorted() }
    val steps = rememberSteps(stops.lastIndex, position = { stops.indexOfFirst { it >= zoom.value }.toFloat() }) { zoom.animateTo(stops[it]) }

    // Only where there is room for it: once the graph is moved or zoomed in, it goes under the top edge.
    val showArrived by remember(drawing) {
        derivedStateOf { (zoom.value == firstZoom && middle.value == firstMiddle) || (zoom.value == fit && middle.value == fitMiddle) }
    }
    val style = TimeTextDefaults.timeTextStyle(color = DuetColors.TextSecondary)
    ScreenScaffold(timeText = { if (showArrived) TimeText(maxSweepAngle = ARRIVED_SWEEP) { timeTextCurvedText(arrived, style) } }) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = graph.spoken() }
                .requestFocusOnHierarchyActive()
                .rotaryScrollable(steps, remember { FocusRequester() })
                .pointerInput(drawing) {
                    var lastTap = 0L
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        if (down.position.x < size.width * SWIPE_BACK_FRACTION) return@awaitEachGesture // the system's
                        down.consume()
                        var moved = Offset.Zero
                        drag(down.id) {
                            val by = it.positionChange()
                            it.consume()
                            moved += by
                            scope.launch { middle.snapTo(middle.value - by / zoom.value) }
                        }
                        if (moved.getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                        if (down.uptimeMillis - lastTap < viewConfiguration.doubleTapTimeoutMillis) {
                            scope.launch { middle.animateTo(fitMiddle) }
                            scope.launch { zoom.animateTo(fit) }
                        }
                        lastTap = down.uptimeMillis
                    }
                },
        ) {
            withTransform({
                translate(size.width / 2, size.height / 2)
                scale(zoom.value, zoom.value, Offset.Zero)
                translate(-middle.value.x, -middle.value.y)
            }) {
                for (r in drawing.routes) line(r)
                for (label in drawing.routes.mapNotNull { it.label }) {
                    drawRect(DuetColors.Background, Offset(label.x - label.width / 2, label.top), Size(label.width, label.height))
                    text(label, measured(label.text!!, onLine = true), DuetColors.TextSecondary)
                }
                for (box in drawing.boxes.values) {
                    drawRoundRect(DuetColors.AccentMuted, Offset(box.x - box.width / 2, box.top), Size(box.width, box.height), CornerRadius(BOX_RADIUS.toPx()))
                    text(box, measured(box.text!!, onLine = false), DuetColors.Text)
                }
            }
        }
    }
}

/** How far the corners of the boxes and labels are from [center]: what has to fit in the round screen. */
private fun GraphLayout.reach(center: Offset) = (boxes.values + routes.flatMap { it.spots })
    .maxOf { hypot(abs(it.x - center.x) + it.width / 2, abs(it.y - center.y) + it.height / 2) }

private fun DrawScope.text(spot: Spot, text: TextLayoutResult, color: Color) =
    drawText(text, color, Offset(spot.x - text.size.width / 2, spot.y - text.size.height / 2))

/** From the side of one box to the arrow head at the other, upright through each spot between them and curved from row to row. */
private fun DrawScope.line(r: Route) {
    val down = r.spots[0].y < r.spots[1].y
    // Lines to the same side of a box end apart where there is room.
    fun port(box: Spot, next: Spot) = box.x + (next.x - box.x).coerceIn(-box.width / 4, box.width / 4)
    fun start(s: Spot) = if (down) s.top else s.bottom // where a line going this way enters
    fun end(s: Spot) = if (down) s.bottom else s.top
    val back = if (down) -ARROW.toPx() else ARROW.toPx() // from the tip of the arrow head to its base
    val path = Path()
    var x = port(r.spots[0], r.spots[1])
    path.moveTo(x, end(r.spots[0]))
    for ((a, b) in r.spots.zipWithNext()) {
        val last = b === r.spots.last()
        val to = if (last) port(b, a) else b.x
        val at = if (last) start(b) + back else start(b)
        val mid = (end(a) + at) / 2
        path.cubicTo(x, mid, to, mid, to, at)
        if (!last) path.lineTo(to, end(b))
        x = to
    }
    drawPath(path, DuetColors.TextSecondary, style = Stroke(LINE.toPx()))
    val tip = start(r.spots.last())
    drawPath(
        Path().apply {
            moveTo(x, tip)
            lineTo(x - ARROW.toPx() / 2, tip + back)
            lineTo(x + ARROW.toPx() / 2, tip + back)
            close()
        },
        DuetColors.TextSecondary,
    )
}
