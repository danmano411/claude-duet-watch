package app.duetwatch.wear.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VectorConverter
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.MaterialTheme
import app.duetwatch.shared.Hue
import app.duetwatch.shared.Node
import app.duetwatch.shared.Point
import app.duetwatch.shared.Scene
import app.duetwatch.shared.Shape
import app.duetwatch.shared.spoken
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

// Tune on the watch.
private val ZOOMS = listOf(1f, 1.5f, 2f, 3f, 4f) // of the size that fits
private val OPENING_TURN = Offset(-0.55f, 0.5f) // yaw and pitch: from the front, a little from the right and from above
private val ROUND_MARGIN = 10.dp // of a scene in 3D, at first
private val LINE_MARGIN = 25.dp // to the top and the bottom, for the curved lines
private const val TURN_SPEED = 1.4f // 1: the outermost point of a scene keeps up with the finger. What is nearer the middle needs more.
private const val STRAIGHT_UP = (PI / 2).toFloat()
private const val FULL_TURN = (2 * PI).toFloat()
private val THINNEST = 1.5.dp // of a line
private const val STILL_MS = 100L
private val BOX_GAP = 1.5.dp // between two flat boxes that touch
private const val CELL = 0.93f // of the room a flat cell has
private const val LABEL_MAX_EMS = 6.4f
private const val LABEL_LINES = 2
private val LABEL_PADDING = 3.dp
private val EDGE_MARGIN = 5.dp // of a label, to the round edge
private val CURVED_LINE = Size(124f, 22f) // in dp, of the line at the top or the bottom edge
private val PLATE = Color.Black.copy(alpha = 0.6f)

/** Shapes and cells: flat, to move and zoom, or in 3D, to turn. */
@Composable
fun SpaceScreen(scene: Scene, arrived: String) {
    val extent = remember(scene) { Extent(scene) }
    val style = MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.Center)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val labels = remember(scene, density, style) {
        val width = with(density) { (style.fontSize.toPx() * LABEL_MAX_EMS).roundToInt() }
        Labels(scene.nodes.filter { it.label != null }.map { it to measurer.measure(it.label!!, style, TextOverflow.Ellipsis, maxLines = LABEL_LINES, constraints = Constraints(maxWidth = width)) })
    }
    if (scene.is3d) TurningScene(scene, extent, labels, arrived) else FlatScene(scene, extent, labels, arrived)
}

private val Scene.note get() = missing?.let { "Incomplete, $it" }

@Composable
private fun FlatScene(scene: Scene, extent: Extent, labels: Labels, arrived: String) {
    val fit = fitZoom(extent.reach)
    val zooms = remember(fit) { ZOOMS.map { it * fit } }
    // From the top left corner, down: y goes up in a scene.
    fun Point.flat() = Offset(x - extent.low.x, extent.high.y - y)
    val cells = remember(scene) {
        val byHue = mutableMapOf<Int, MutableList<Offset>>()
        if (scene.bars.isNotEmpty()) Cells(scene).forEach { x, y, _, hue -> byHue.getOrPut(hue) { mutableListOf() } += Point(x + 0.5f, y + 0.5f).flat() }
        byHue.mapKeys { Hue.entries[it.key].color }
    }
    val bends = remember(scene) { scene.nodes.map { n -> n.points.map { it.flat() } } }
    val size = extent.high - extent.low
    PanZoomCanvas(scene, size.x, size.y, fit, zooms, scene.spoken(), arrived, note = scene.note) { zoom, middle ->
        withTransform({
            translate(this.size.width / 2, this.size.height / 2)
            scale(zoom, zoom, Offset.Zero)
            translate(-middle.x, -middle.y)
        }) {
            for ((color, at) in cells) drawPoints(at, PointMode.Points, color, CELL, StrokeCap.Square)
            scene.nodes.forEachIndexed { i, n -> flat(n, bends[i], zoom) }
        }
        labels.begin(this, arrived = zoom == fit, scene.missing != null)
        labels.all.forEachIndexed { i, (n, text) ->
            val at = (n.anchor.flat() - middle) * zoom + center
            val half = n.half * zoom
            val isInside = n.shape != Shape.LINE && text.size.width < 2 * half.x && text.size.height < 2 * half.y
            val isOnColor = isInside && !n.hollow && n.shape != Shape.RING
            labels.draw(this, i, at, drop = if (isInside || n.shape == Shape.LINE) 0f else half.y, if (isOnColor) n.hue.color.ink else DuetColors.Text, hasPlate = !isOnColor)
        }
    }
}

/** Black or white, whichever can be read on it. */
private val Color.ink get() = if (luminance() > 0.2f) DuetColors.Background else DuetColors.Text

private fun DrawScope.flat(n: Node, at: List<Offset>, zoom: Float) {
    val color = n.hue.color
    val thin = THINNEST.toPx() / zoom
    val width = maxOf(n.width ?: 0f, thin)
    val style = if (n.hollow || n.shape == Shape.RING) Stroke(width) else Fill
    when (n.shape) {
        Shape.LINE -> drawPoints(at, PointMode.Polygon, color, width, StrokeCap.Round)
        Shape.BOX -> {
            val topLeft = Offset(at[0].x, at[1].y)
            val size = Size(at[1].x - at[0].x, at[0].y - at[1].y)
            val gap = if (n.hollow) 0f else minOf(BOX_GAP.toPx() / 2 / zoom, size.minDimension / 10)
            drawRoundRect(color, topLeft + Offset(gap, gap), Size(size.width - 2 * gap, size.height - 2 * gap), CornerRadius(gap * 2), style)
        }
        else -> drawCircle(color, maxOf(n.radius, thin), at[0], style = style)
    }
}

@Composable
private fun TurningScene(scene: Scene, extent: Extent, labels: Labels, arrived: String) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    // Clear of the edge and its lines at first, and on the screen however it is turned.
    val radius = LocalConfiguration.current.screenWidthDp.dp / 2
    val fit = remember(scene, density, radius) {
        with(density) { minOf(extent.fit(Eye(OPENING_TURN.x, OPENING_TURN.y), (radius - ROUND_MARGIN).toPx(), (radius - LINE_MARGIN).toPx()), radius.toPx() / extent.reach) }
    }
    val painter = remember(scene, density) { ScenePainter(scene, extent, with(density) { THINNEST.toPx() }) }
    val turn = remember(scene) {
        Animatable(OPENING_TURN, Offset.VectorConverter)
            .apply { updateBounds(Offset(Float.NEGATIVE_INFINITY, -STRAIGHT_UP), Offset(Float.POSITIVE_INFINITY, STRAIGHT_UP)) } // up stays up
    }
    val zoom = remember(scene) { Animatable(1f) }
    var layer by remember(scene) { mutableStateOf<Int?>(null) } // the top one shown, if any are taken off

    // Smooth edges take four times the work, so they come once nothing has moved for a moment.
    var isStill by remember(scene) { mutableStateOf(false) }
    LaunchedEffect(scene) {
        snapshotFlow { Triple(turn.value, zoom.value, layer) }.collectLatest {
            isStill = false
            delay(STILL_MS)
            isStill = true
        }
    }

    // The bezel zooms, or takes off layers from the top while [layer] is set.
    val layers = painter.cells?.layers?.takeIf { it.first < it.last }
    val steps = rememberSteps(
        last = if (layer == null) ZOOMS.lastIndex else layers!!.last - layers.first,
        position = { layer?.let { (layers!!.last - it).toFloat() } ?: ZOOMS.indexOfFirst { it >= zoom.value }.toFloat() },
    ) { step -> if (layer == null) zoom.animateTo(ZOOMS[step]) else layer = layers!!.last - step }

    val isUntouched by remember(scene) { derivedStateOf { turn.value == OPENING_TURN && zoom.value == 1f && layer == null } }
    val layerNote = layer?.let { "Layer ${it + 1} of ${maxOf(scene.grid?.depth ?: 0, layers!!.last + 1)}" }
    DrawingCanvas(
        listOfNotNull(scene.spoken(), layerNote).joinToString(" "),
        arrived.takeIf { isUntouched },
        steps,
        Modifier.canvasGestures(
            scene,
            onDrag = { by -> scope.launch { turn.snapTo(turn.value + by * (TURN_SPEED / (extent.reach * fit * zoom.value))) } },
            onDoubleTap = {
                layer = null
                scope.launch {
                    turn.snapTo(turn.value.run { copy(x = x - FULL_TURN * ((x - OPENING_TURN.x) / FULL_TURN).roundToInt()) }) // the short way back
                    turn.animateTo(OPENING_TURN)
                }
                scope.launch { zoom.animateTo(1f) }
            },
            onHold = if (layers == null) null else ({
                layer = if (layer == null) layers.last else null
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            }),
        ),
        note = layerNote ?: scene.note ?: "Hold for layers".takeIf { isUntouched && layers != null },
        noteColor = if (layer != null) DuetColors.Accent else DuetColors.TextSecondary,
    ) {
        val eye = Eye(turn.value.x, turn.value.y)
        val scale = fit * zoom.value
        painter.render(eye, size.width.toInt(), size.height.toInt(), scale, layer, isStill)
        drawIntoCanvas { painter.paint(it.nativeCanvas) }
        if (layer != null) return@DrawingCanvas
        labels.begin(this, arrived = isUntouched, scene.missing != null || isUntouched && layers != null)
        // What is behind something is named after the rest, and in gray.
        val sides = labels.all.map { (n, _) -> if (n.shape == Shape.BOX && n.isSolid) painter.openSide(n) else null }
        labels.all.forEachIndexed { i, (n, _) -> labels.behind[i] = sides[i] == null && painter.isBehind(n, n.anchor) }
        for (behind in listOf(false, true)) labels.all.forEachIndexed { i, (n, _) ->
            if (labels.behind[i] != behind) return@forEachIndexed
            val color = if (behind) DuetColors.TextSecondary else DuetColors.Text
            fun name(at: Point, drop: Float) = labels.draw(this, i, Offset(painter.screenX(at), painter.screenY(at)), drop, color, hasPlate = true)
            // On the box itself if there is room: just under it may be the next box.
            val side = sides[i]?.takeIf { it.room >= labels.width(this, i) }
            if (side == null || !name(side.at, 0f)) name(n.anchor, if (n.shape == Shape.LINE) 0f else n.halfHeight(eye) * scale)
        }
    }
}

/** Where the label of a node belongs: its middle, halfway along a line. */
private val Node.anchor: Point
    get() {
        if (shape != Shape.LINE) return (points.first() + points.last()) * 0.5f
        val i = (points.size - 1) / 2
        return if (points.size % 2 == 1) points[i] else (points[i] + points[i + 1]) * 0.5f
    }

/** From the middle of a box, a ball or a ring to its sides. */
private val Node.half get() = if (shape == Shape.BOX) (points[1] - points[0]).let { Offset(it.x, it.y) } / 2f else Offset(radius, radius)

/** How far a node reaches up and down on the screen from its middle. */
private fun Node.halfHeight(eye: Eye): Float = when (shape) {
    Shape.BOX -> (points[1] - points[0]).let { abs(it.x * eye.up.x) + abs(it.y * eye.up.y) + abs(it.z * eye.up.z) } / 2
    Shape.RING -> radius * hypot(eye.up.x, eye.up.y)
    else -> radius
}

/** The labels of a scene, the first ones first: each whole inside the round edge, none on another. One with no room is left out, until the scene is turned or zoomed. */
private class Labels(val all: List<Pair<Node, TextLayoutResult>>) {
    val behind = BooleanArray(all.size)
    private val taken = FloatArray((all.size + 2) * 4) // left, top, right, bottom of each on the screen
    private var count = 0

    /** Before the labels of a frame: the lines at the [arrived] and the [note] edge have their place first. */
    fun begin(scope: DrawScope, arrived: Boolean, note: Boolean) = with(scope) {
        count = 0
        val half = CURVED_LINE.width.dp.toPx() / 2
        if (arrived) take(center.x - half, 0f, center.x + half, CURVED_LINE.height.dp.toPx())
        if (note) take(center.x - half, size.height - CURVED_LINE.height.dp.toPx(), center.x + half, size.height)
    }

    private fun take(left: Float, top: Float, right: Float, bottom: Float) {
        val i = count++ * 4
        taken[i] = left
        taken[i + 1] = top
        taken[i + 2] = right
        taken[i + 3] = bottom
    }

    private fun isFree(left: Float, top: Float, right: Float, bottom: Float): Boolean {
        for (i in 0 until count * 4 step 4) if (left < taken[i + 2] && right > taken[i] && top < taken[i + 3] && bottom > taken[i + 1]) return false
        return true
    }

    /** Label [i] under what is [drop] high below [at], or above it if there is no room; right on it if [drop] is 0. False if there is no room at all. */
    fun draw(scope: DrawScope, i: Int, at: Offset, drop: Float, color: Color, hasPlate: Boolean): Boolean = with(scope) {
        if ((at - center).getDistance() > size.minDimension / 2) return false // what it belongs to is off the screen
        val away = if (drop == 0f) 0f else drop + all[i].second.size.height / 2 + LABEL_PADDING.toPx() / 2
        place(i, at.x, at.y + away, color, hasPlate) || away != 0f && place(i, at.x, at.y - away, color, hasPlate)
    }

    /** How wide label [i] is, with the plate under it. */
    fun width(density: Density, i: Int) = with(density) { all[i].second.let { text -> (0 until text.lineCount).maxOf { text.getLineRight(it) - text.getLineLeft(it) } } + 2 * LABEL_PADDING.toPx() }

    private fun DrawScope.place(i: Int, x: Float, y: Float, color: Color, hasPlate: Boolean): Boolean {
        val text = all[i].second
        val halfWidth = width(this, i) / 2
        val halfHeight = text.size.height / 2f
        // The corner farthest out comes back to the edge.
        var dx = x - center.x
        var dy = y - center.y
        val farX = abs(dx) + halfWidth
        val farY = abs(dy) + halfHeight
        val over = 1 - (size.minDimension / 2 - EDGE_MARGIN.toPx()) / hypot(farX, farY)
        if (over > 0) {
            dx -= farX * over * (if (dx > 0) 1 else -1)
            dy -= farY * over * (if (dy > 0) 1 else -1)
        }
        val left = center.x + dx - halfWidth
        val top = center.y + dy - halfHeight
        if (!isFree(left, top, left + 2 * halfWidth, top + 2 * halfHeight)) return false
        take(left, top, left + 2 * halfWidth, top + 2 * halfHeight)
        if (hasPlate) drawRoundRect(PLATE, Offset(left, top), Size(2 * halfWidth, 2 * halfHeight), CornerRadius(LABEL_PADDING.toPx()))
        drawText(text, color, Offset(center.x + dx - text.size.width / 2, top))
        return true
    }
}
