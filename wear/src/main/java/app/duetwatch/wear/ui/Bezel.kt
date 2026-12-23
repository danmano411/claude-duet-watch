package app.duetwatch.wear.ui

import android.view.ViewConfiguration
import androidx.compose.foundation.gestures.Orientation
import androidx.wear.compose.foundation.pager.PagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.wear.compose.foundation.rotary.RotaryScrollableBehavior
import kotlin.math.ceil
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val PAUSE_MS = 500L // after this a new turn begins
private const val ROUNDING = 0.01f

/**
 * One detent of the bezel is one step, from wherever a finger left the screen to the next full one.
 * The library's own snapping takes the Galaxy Watch's bezel for a smooth crown: there a single
 * detent does nothing and three make two steps. A crown steps each time it has turned that far.
 * [position] is where the screen is, in steps; [goTo] gets a step from 0 to [last].
 */
@Composable
internal fun rememberSteps(last: Int, position: () -> Float, goTo: suspend (Int) -> Unit): RotaryScrollableBehavior {
    val detent = ViewConfiguration.get(LocalContext.current).scaledVerticalScrollFactor
    val haptics = LocalHapticFeedback.current
    val end by rememberUpdatedState(last)
    val now by rememberUpdatedState(position)
    val go by rememberUpdatedState(goTo)
    return remember(detent, haptics) {
        object : RotaryScrollableBehavior {
            private var turned = 0f
            private var time = 0L
            private var aim: Int? = null // where it is still moving to: quick detents add up

            override suspend fun CoroutineScope.performScroll(timestampMillis: Long, delta: Float, inputDeviceId: Int, orientation: Orientation) {
                if (timestampMillis - time > PAUSE_MS) turned = 0f
                time = timestampMillis
                turned += delta / detent
                val steps = (turned * (1 + ROUNDING)).toInt()
                if (steps == 0) return
                turned -= steps
                val from = aim?.toFloat() ?: now()
                val to = ((if (steps > 0) floor(from + ROUNDING) else ceil(from - ROUNDING)).toInt() + steps).coerceIn(0, end)
                if (to.toFloat() == from) return
                aim = to
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                launch { try { go(to) } finally { if (aim == to) aim = null } }
            }
        }
    }
}

/** One detent, one page. */
@Composable
internal fun rememberPageSteps(pager: PagerState) =
    rememberSteps(pager.pageCount - 1, { pager.currentPage + pager.currentPageOffsetFraction }) { pager.animateScrollToPage(it) }
