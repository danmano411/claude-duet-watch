package app.duetwatch.wear.ui

import android.os.Build
import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.wear.compose.foundation.AmbientMode
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnScope
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.foundation.rememberAmbientModeManager
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.VerticalPagerScaffold
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import app.duetwatch.shared.Card
import app.duetwatch.shared.Countdown
import app.duetwatch.shared.Progress
import app.duetwatch.shared.remaining
import app.duetwatch.shared.whenText
import java.math.BigDecimal
import java.time.Instant
import kotlinx.coroutines.delay

/** The cards of a turn in one list, opening at [openAt]. */
@Composable
fun CardScreen(cards: List<Card>, openAt: Int, arrived: String) {
    // Before a card's title: the titles and rows of the cards above it.
    val listState = rememberTransformingLazyColumnState(cards.take(openAt).sumOf { it.rows.size + 1 })
    val spec = rememberTransformationSpec()
    ScreenScaffold(listState, contentPadding = screenPadding()) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding) {
            for (card in cards) {
                row(spec) { ListHeader { Text(card.title, textAlign = TextAlign.Center) } }
                for ((label, value) in card.rows) {
                    row(spec) {
                        Column(Modifier.padding(vertical = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            Muted(label)
                            Text(value, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
            }
            row(spec) { Muted(arrived, Modifier.padding(top = 8.dp, bottom = 24.dp)) }
        }
    }
}

/** A ring round the edge per page, open at the top where the time is. */
@Composable
fun ProgressScreen(values: List<Progress>, openAt: Int, arrived: String) = Pages(values.size, openAt) { page ->
    val p = values[page]
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(
            progress = { (p.value / p.max).toFloat() },
            modifier = Modifier.fillMaxSize().padding(6.dp),
            startAngle = 300f,
            endAngle = 240f,
            strokeWidth = 10.dp,
            colors = ProgressIndicatorDefaults.colors(indicatorColor = DuetColors.Accent, trackColor = DuetColors.Surface),
        )
        Centred {
            Fitted("${p.percent}%", largest = 48)
            Label(p.label)
            Muted("${plain(p.value)} of ${plain(p.max)}")
            Muted(arrived)
        }
    }
}

/** 12.0 is "12", 2.5 is "2.5". */
private fun plain(n: Double) = BigDecimal.valueOf(n).stripTrailingZeros().toPlainString()

/** Watches from API 36 keep an app on screen when they doze, so it has to ask whether they do. */
@Composable
internal fun rememberAwake(): Boolean {
    val ambient = if (Build.VERSION.SDK_INT >= 36) rememberAmbientModeManager() else null
    return ambient == null || ambient.currentAmbientMode is AmbientMode.Interactive
}

/** The time left, large. It runs only while the screen is seen and the watch is awake. */
@Composable
fun CountdownScreen(values: List<Countdown>, openAt: Int, arrived: String) {
    val awake = isAwake()
    val is24Hour = DateFormat.is24HourFormat(LocalContext.current)
    Pages(values.size, openAt) { page ->
        val c = values[page]
        val target = c.target.toInstant()
        val now by secondsNow(target, awake) { target }
        Centred {
            Label(c.label)
            val time = c.whenText(now, is24Hour)
            // Dozing, a time left would stand still and mislead: the time itself stays.
            if (awake) {
                val left = remaining(target, now)
                Fitted(left, largest = 48, running = target > now)
                Muted(time)
            } else {
                Fitted(time, largest = 34)
            }
            Muted(arrived)
        }
    }
}

// Watches from API 36 keep an app on screen when they doze, so it has to ask whether they do.
@Composable
internal fun isAwake(): Boolean {
    val ambient = if (Build.VERSION.SDK_INT >= 36) rememberAmbientModeManager() else null
    return ambient == null || ambient.currentAmbientMode is AmbientMode.Interactive
}

/** The present, at each whole second left to [target], while the screen is seen and [awake]. No target, no ticking. */
@Composable
internal fun secondsNow(key: Any, awake: Boolean, target: (Instant) -> Instant?): State<Instant> {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    return produceState(Instant.now(), key, awake, lifecycle) {
        if (awake) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    value = Instant.now()
                    val until = target(value) ?: break
                    delay(Math.floorMod(until.toEpochMilli() - value.toEpochMilli() - 1, 1000L) + 1)
                }
            }
        }
    }
}

/** A list row that shrinks and fades as it nears the round edge, so none is sliced by it. */
internal fun TransformingLazyColumnScope.row(spec: TransformationSpec, content: @Composable () -> Unit) = item {
    Box(
        Modifier.fillMaxWidth().transformedHeight(this, spec)
            .graphicsLayer { with(spec) { applyContentTransformation(scrollProgress) } },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** One page per block of a turn, turned by swiping up or with the bezel; a single one is just shown. */
@Composable
private fun Pages(count: Int, openAt: Int, page: @Composable (Int) -> Unit) {
    if (count == 1) {
        ScreenScaffold { page(0) }
        return
    }
    val state = rememberPagerState(initialPage = openAt) { count }
    VerticalPagerScaffold(pagerState = state) { VerticalPager(state, rotaryScrollableBehavior = rememberPageSteps(state)) { page(it) } }
}

/** Kept clear of the round edge and of a ring along it. */
@Composable
private fun Centred(content: @Composable () -> Unit) {
    val side = LocalConfiguration.current.screenWidthDp.dp * 0.15f
    Column(
        Modifier.fillMaxSize().padding(horizontal = side),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) { content() }
}

/** One line, as large as fits: "4:59" and "23 h 59 min" share the place. */
@Composable
private fun Fitted(text: String, largest: Int, running: Boolean = false) {
    val color = if (running) DuetColors.Accent else DuetColors.Text
    BasicText(
        text,
        style = MaterialTheme.typography.displayMedium.copy(color = color, textAlign = TextAlign.Center),
        maxLines = 1,
        autoSize = TextAutoSize.StepBased(minFontSize = 16.sp, maxFontSize = largest.sp),
    )
}

@Composable
private fun Label(text: String) = Text(
    text, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.titleMedium,
)

@Composable
internal fun Muted(text: String, modifier: Modifier = Modifier) = Text(
    text, modifier, color = DuetColors.TextSecondary, textAlign = TextAlign.Center,
    style = MaterialTheme.typography.labelSmall,
)
