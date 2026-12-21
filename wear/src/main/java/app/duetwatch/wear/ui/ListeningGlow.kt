package app.duetwatch.wear.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.util.lerp

// Tune on the watch. Heights are fractions of the screen height, widths of the screen width.
private const val MAX_REACH = 0.34f // how far up the glow reaches at full intensity
private const val RIM_REACH = 0.07f // the thin rim left while an answer is showing
private const val RIM_ALPHA = 0.20f
private const val WIDTH = 1.25f // ellipse width
private const val CENTER_DROP = 0.40f // share of the radius that sits below the bottom edge
private const val CORE_STOP = 0.55f // gradient position where the light core gives way to the accent
private const val BREATH_CYCLE_MS = 3500
private const val BREATH_LOW = 0.60f
private const val BREATH_HIGH = 0.85f
private const val VOICE_FLOOR = 0.50f // intensity while listening to silence
private const val ATTACK_MS = 70 // level rises fast...
private const val DECAY_MS = 450 // ...and falls slowly
private const val DRIFT_CYCLE_MS = 5200
private const val DRIFT_SPAN = 0.16f // side-to-side travel each way
private const val DRIFT_INTENSITY = 0.65f
private const val MODE_CHANGE_MS = 600

enum class GlowMode { Breathing, Voice, Drifting, Rim }

/** Accent-only glow anchored below the bottom edge. [level] (0..1) drives it in [GlowMode.Voice]. */
@Composable
fun ListeningGlow(mode: GlowMode, level: Float, modifier: Modifier = Modifier) {
    val loop = rememberInfiniteTransition(label = "glow")
    val breath by loop.animateFloat(
        0f, 1f, infiniteRepeatable(tween(BREATH_CYCLE_MS / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse), "breath",
    )
    val drift by loop.animateFloat(
        -1f, 1f, infiniteRepeatable(tween(DRIFT_CYCLE_MS / 2, easing = FastOutSlowInEasing), RepeatMode.Reverse), "drift",
    )
    val voice = remember { Animatable(0f) }
    LaunchedEffect(level) {
        voice.animateTo(level, tween(if (level > voice.value) ATTACK_MS else DECAY_MS, easing = LinearEasing))
    }
    // Cross-fade between modes so a state change never makes the glow jump.
    val breathing by weight(mode == GlowMode.Breathing)
    val listening by weight(mode == GlowMode.Voice)
    val drifting by weight(mode == GlowMode.Drifting)

    Canvas(modifier) {
        val intensity = breathing * lerp(BREATH_LOW, BREATH_HIGH, breath) +
            listening * lerp(VOICE_FLOOR, 1f, voice.value) +
            drifting * DRIFT_INTENSITY
        val reach = lerp(RIM_REACH, MAX_REACH, intensity) * size.height
        val radius = reach / (1f - CENTER_DROP)
        val center = Offset(size.width * (0.5f + drifting * drift * DRIFT_SPAN), size.height + radius * CENTER_DROP)
        val brush = Brush.radialGradient(
            0f to DuetColors.AccentLight,
            CORE_STOP to DuetColors.AccentLight,
            0.74f to DuetColors.Accent.copy(alpha = 0.8f),
            0.88f to DuetColors.Accent.copy(alpha = 0.3f),
            1f to DuetColors.Accent.copy(alpha = 0f),
            center = center,
            radius = radius,
        )
        scale(scaleX = WIDTH * size.width / 2f / radius, scaleY = 1f, pivot = center) {
            drawCircle(brush, radius, center, alpha = lerp(RIM_ALPHA, 1f, intensity))
        }
    }
}

@Composable
private fun weight(on: Boolean) = animateFloatAsState(if (on) 1f else 0f, tween(MODE_CHANGE_MS), label = "glowMode")
