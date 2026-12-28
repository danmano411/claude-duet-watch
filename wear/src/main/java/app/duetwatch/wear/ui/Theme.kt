package app.duetwatch.wear.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.EdgeButtonSize
import androidx.wear.compose.material3.MaterialTheme
import app.duetwatch.shared.Hue

/** One warm accent on black. Everything else is a neutral gray. */
object DuetColors {
    val Accent = Color(0xFFD97757)
    val AccentLight = Color(0xFFF0A98F) // glow core
    val AccentMuted = Color(0xFF562412) // the user's own bubbles
    val Background = Color.Black
    val Text = Color.White
    val TextSecondary = Color(0xFFA0A0A0)
    val Surface = Color(0xFF2B2B2B) // incoming bubbles, small buttons
    val SurfaceDim = Color(0xFF1C1C1C)
}

/** The shades of a scene: warm and a little muted, each far enough from black and from the others. None of them is the accent. */
internal val Hue.color
    get() = when (this) {
        Hue.WHITE -> Color(0xFFEDE8DF)
        Hue.GRAY -> Color(0xFF96918A)
        Hue.BLACK -> Color(0xFF45423E) // of a black thing on a black screen, this much is seen
        Hue.RED -> Color(0xFFD9534A)
        Hue.ORANGE -> Color(0xFFEB9A4B)
        Hue.YELLOW -> Color(0xFFEBC75E)
        Hue.GREEN -> Color(0xFF7DAF67)
        Hue.TEAL -> Color(0xFF58B0A5)
        Hue.BLUE -> Color(0xFF6A9BCC)
        Hue.PURPLE -> Color(0xFFA48BCB)
        Hue.PINK -> Color(0xFFE79DAE)
        Hue.BROWN -> Color(0xFFA0714D)
    }

/** Horizontal margin of text and lists, as a fraction of the screen width. */
const val CONTENT_MARGIN_FRACTION = 0.09f

/** Top and bottom list padding, as a fraction of the screen height. */
const val VERTICAL_MARGIN_FRACTION = 0.10f

/** Both screens use the same mic edge button. */
val EDGE_BUTTON_SIZE = EdgeButtonSize.Small
val EDGE_BUTTON_HEIGHT = 56.dp + 6.dp // EDGE_BUTTON_SIZE plus its built-in vertical padding; keep in step

@Composable
fun screenPadding(): PaddingValues {
    val config = LocalConfiguration.current
    return PaddingValues(
        horizontal = config.screenWidthDp.dp * CONTENT_MARGIN_FRACTION,
        vertical = config.screenHeightDp.dp * VERTICAL_MARGIN_FRACTION,
    )
}

private val Scheme = ColorScheme(
    primary = DuetColors.Accent,
    primaryDim = DuetColors.Accent,
    primaryContainer = DuetColors.Surface,
    onPrimary = Color.Black,
    onPrimaryContainer = DuetColors.Text,
    secondary = DuetColors.TextSecondary,
    secondaryDim = DuetColors.TextSecondary,
    secondaryContainer = DuetColors.Surface,
    onSecondary = Color.Black,
    onSecondaryContainer = DuetColors.Text,
    tertiary = DuetColors.Accent,
    tertiaryDim = DuetColors.Accent,
    tertiaryContainer = DuetColors.Surface,
    onTertiary = Color.Black,
    onTertiaryContainer = DuetColors.Text,
    surfaceContainerLow = DuetColors.SurfaceDim,
    surfaceContainer = DuetColors.Surface,
    surfaceContainerHigh = Color(0xFF383838),
    onSurface = DuetColors.Text,
    onSurfaceVariant = DuetColors.TextSecondary,
    outline = Color(0xFF5C5C5C),
    outlineVariant = Color(0xFF3A3A3A),
    background = DuetColors.Background,
    onBackground = DuetColors.Text,
    error = DuetColors.Accent,
    errorDim = DuetColors.Accent,
    errorContainer = DuetColors.Surface,
    onError = Color.Black,
    onErrorContainer = DuetColors.Text,
)

@Composable
fun DuetTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Scheme, content = content)
