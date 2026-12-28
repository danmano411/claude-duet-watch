package app.duetwatch.wear.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitDragOrCancellation
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.AwaitPointerEventScope
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.CurvedDirection
import androidx.wear.compose.foundation.CurvedLayout
import androidx.wear.compose.foundation.requestFocusOnHierarchyActive
import androidx.wear.compose.foundation.rotary.RotaryScrollableBehavior
import androidx.wear.compose.foundation.rotary.rotaryScrollable
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.curvedText
import androidx.wear.compose.material3.timeTextCurvedText
import kotlin.math.abs
import kotlinx.coroutines.launch

// Tune on the watch.
private const val SAME_ZOOM = 1.15f // times: nearer to each other, the zoom that fits takes the place of a step
private const val ARRIVED_SWEEP = 110f
private const val NOTE_SWEEP = 150f
private val TOP_MARGIN = 26.dp // of a drawing that fits: the line at the top edge
private val BOTTOM_MARGIN = 8.dp

/** The zoom that brings all within [reach] of the middle of a flat drawing into the round screen. */
@Composable
internal fun fitZoom(reach: Float) = with(LocalDensity.current) {
    (LocalConfiguration.current.screenWidthDp.dp - TOP_MARGIN - BOTTOM_MARGIN).toPx() / 2 / reach
}

/** A drawing as large as the screen, moved by [gestures] and the bezel. [arrived]: when it came, while there is room for that. [note]: along the bottom edge. */
@Composable
internal fun DrawingCanvas(
    description: String,
    arrived: String?,
    steps: RotaryScrollableBehavior,
    gestures: Modifier,
    note: String? = null,
    noteColor: Color = DuetColors.TextSecondary,
    draw: DrawScope.() -> Unit,
) {
    val style = TimeTextDefaults.timeTextStyle(color = DuetColors.TextSecondary)
    ScreenScaffold(timeText = { if (arrived != null) TimeText(maxSweepAngle = ARRIVED_SWEEP) { timeTextCurvedText(arrived, style) } }) {
        Canvas(
            Modifier
                .fillMaxSize()
                .semantics { contentDescription = description }
                .requestFocusOnHierarchyActive()
                .rotaryScrollable(steps, remember { FocusRequester() })
                .then(gestures),
            draw,
        )
        if (note != null) CurvedLayout(anchor = 90f, angularDirection = CurvedDirection.Angular.Reversed) {
            curvedText(note, color = noteColor, maxSweepAngle = NOTE_SWEEP, style = style)
        }
    }
}

/**
 * A flat drawing, from 0,0 to [width],[height]. A drag moves it, the bezel zooms, a double tap shows
 * all of it, which is at the zoom [fit]. [start]: another zoom and middle to open at. [draw] gets the
 * zoom and the point of the drawing in the middle of the screen. All is kept as long as [key] is the same.
 */
@Composable
internal fun PanZoomCanvas(
    key: Any,
    width: Float,
    height: Float,
    fit: Float,
    zooms: List<Float>,
    description: String,
    arrived: String,
    start: Pair<Float, Offset>? = null,
    note: String? = null,
    draw: DrawScope.(zoom: Float, middle: Offset) -> Unit,
) {
    val fitMiddle = with(LocalDensity.current) { Offset(width / 2, height / 2 - (TOP_MARGIN - BOTTOM_MARGIN).toPx() / 2 / fit) }
    val (firstZoom, firstMiddle) = start ?: (fit to fitMiddle)
    val zoom = remember(key) { Animatable(firstZoom) }
    val middle = remember(key) {
        Animatable(firstMiddle, Offset.VectorConverter)
            .apply { updateBounds(Offset(0f, minOf(fitMiddle.y, 0f)), Offset(width, height)) } // some of it stays on screen
    }
    val scope = rememberCoroutineScope()
    val stops = remember(fit, zooms) { (zooms.filter { maxOf(it / fit, fit / it) > SAME_ZOOM } + fit).sorted() }
    val steps = rememberSteps(stops.lastIndex, position = { stops.indexOfFirst { it >= zoom.value }.toFloat() }) { zoom.animateTo(stops[it]) }
    // Only where there is room for it: once the drawing is moved or zoomed in, it goes under the top edge.
    val showArrived by remember(key) {
        derivedStateOf { (zoom.value == firstZoom && middle.value == firstMiddle) || (zoom.value == fit && middle.value == fitMiddle) }
    }
    DrawingCanvas(
        description, arrived.takeIf { showArrived }, steps,
        Modifier.canvasGestures(
            key,
            onDrag = { scope.launch { middle.snapTo(middle.value - it / zoom.value) } },
            onDoubleTap = {
                scope.launch { middle.animateTo(fitMiddle) }
                scope.launch { zoom.animateTo(fit) }
            },
        ),
        note,
    ) { draw(zoom.value, middle.value) }
}

/** Each step of a drag, two taps, and a finger held still. A touch that begins at the left edge is the system's: it goes back. */
internal fun Modifier.canvasGestures(key: Any, onDrag: (Offset) -> Unit, onDoubleTap: () -> Unit, onHold: (() -> Unit)? = null) = pointerInput(key) {
    var lastTap = 0L
    awaitEachGesture {
        val down = awaitFirstDown()
        if (down.position.x < size.width * SWIPE_BACK_FRACTION) return@awaitEachGesture
        down.consume()
        var moved = Offset.Zero
        var isDown = true
        var finger = down.id
        /** Until the finger is up, or has gone far enough to be a drag if [still]. */
        suspend fun AwaitPointerEventScope.follow(still: Boolean) {
            while (isDown && !(still && moved.getDistance() > viewConfiguration.touchSlop)) {
                val change = awaitDragOrCancellation(finger)
                if (change != null) finger = change.id // the one still down, once the first of two is lifted
                isDown = change != null && !change.changedToUpIgnoreConsumed()
                if (change == null || !isDown) continue
                val by = change.positionChange()
                change.consume()
                moved += by
                onDrag(by)
            }
        }
        val held = onHold != null && withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) { follow(still = true) } == null
        if (held) onHold()
        follow(still = false)
        if (held || moved.getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
        if (down.uptimeMillis - lastTap < viewConfiguration.doubleTapTimeoutMillis) onDoubleTap()
        lastTap = down.uptimeMillis
    }
}
