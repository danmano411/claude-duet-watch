package app.duetwatch.wear.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.foundation.pager.VerticalPager
import androidx.wear.compose.foundation.pager.rememberPagerState
import androidx.wear.compose.material3.AnimatedPage
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import androidx.wear.compose.material3.TimeTextDefaults
import androidx.wear.compose.material3.VerticalPagerScaffold
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import androidx.wear.compose.material3.timeTextCurvedText
import androidx.wear.compose.material3.timeTextSeparator
import app.duetwatch.shared.Table
import app.duetwatch.shared.spoken

// Tune on the watch.
private const val MARGIN_FRACTION = 0.15f // more than a bubble's: cells reach both sides, also where the screen is narrow
private val CELL_GAP = 8.dp
private val ROW_GAP = 4.dp
private val LIST_ROW_PADDING = 6.dp // enough to tap one row

/**
 * A page per row, turned by the bezel or a swipe, opening at row [openAt]. Two columns are one plain
 * list. Nothing scrolls sideways, so a swipe right leaves. A tap shows a row with its cells whole.
 */
@Composable
fun TableScreen(table: Table, openAt: Int, arrived: String) {
    var row by remember { mutableStateOf(table.rows[openAt]) }
    var showRow by remember { mutableStateOf(false) } // apart from row, which stays while the dialog closes
    val onRow: (Int) -> Unit = {
        row = table.rows[it]
        showRow = true
    }
    if (table.headers.size == 2) TableList(table, openAt, arrived, onRow) else TablePages(table, openAt, arrived, onRow)
    Dialog(visible = showRow, onDismissRequest = { showRow = false }) { RowScreen(table.headers, row) }
}

@Composable
private fun TablePages(table: Table, openAt: Int, arrived: String, onRow: (Int) -> Unit) {
    val pager = rememberPagerState(openAt) { table.rows.size }
    val accent = TimeTextDefaults.timeTextStyle(color = DuetColors.Accent)
    VerticalPagerScaffold(pager, pageIndicator = null) { // the count is beside the clock
        VerticalPager(pager, rotaryScrollableBehavior = rememberPageSteps(pager)) { page ->
            AnimatedPage(page, pager) {
                ScreenScaffold(
                    timeText = {
                        TimeText { time ->
                            timeTextCurvedText("${page + 1} of ${table.rows.size}", accent)
                            timeTextSeparator()
                            timeTextCurvedText(time)
                        }
                    },
                ) { RowPage(table, page, arrived) { onRow(page) } }
            }
        }
    }
}

@Composable
private fun RowPage(table: Table, i: Int, arrived: String, onClick: () -> Unit) {
    val row = table.rows[i]
    val side = LocalConfiguration.current.screenWidthDp.dp * MARGIN_FRACTION
    Column(
        Modifier.fillMaxSize().clickable(onClickLabel = "Show row", onClick = onClick).padding(horizontal = side),
        verticalArrangement = Arrangement.spacedBy(ROW_GAP * 2, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier.clearAndSetSemantics { contentDescription = table.spoken(i) },
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Five lines of cells are what fits under the clock at the largest text.
            Text(row[0], style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = if (row.size == 4) 2 else 1, overflow = TextOverflow.Ellipsis)
            for (c in 1 until row.size) {
                Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                    Muted(table.headers[c], Modifier.weight(1f).alignByBaseline(), TextAlign.End, maxLines = 1)
                    Text(row[c], Modifier.weight(1f).alignByBaseline(), style = MaterialTheme.typography.titleMedium, maxLines = if (row.size == 3) 2 else 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Muted(arrived)
    }
}

/** Two columns, side by side under their headers. The second takes the width it needs, up to half. */
@Composable
private fun TableList(table: Table, openAt: Int, arrived: String, onRow: (Int) -> Unit) {
    val half = Modifier.widthIn(max = LocalConfiguration.current.screenWidthDp.dp * (0.5f - MARGIN_FRACTION))
    val lines = buildList<@Composable () -> Unit> {
        add {
            Row(horizontalArrangement = Arrangement.spacedBy(CELL_GAP)) {
                Muted(table.headers[0], Modifier.weight(1f), TextAlign.Start, maxLines = 1)
                Muted(table.headers[1], half, maxLines = 1)
            }
        }
        table.rows.forEachIndexed { i, (name, value) ->
            add {
                Row(
                    Modifier
                        .clickable(onClickLabel = "Show row") { onRow(i) }
                        .clearAndSetSemantics { contentDescription = table.spoken(i) }
                        .padding(vertical = LIST_ROW_PADDING),
                    horizontalArrangement = Arrangement.spacedBy(CELL_GAP),
                ) {
                    val style = MaterialTheme.typography.bodyLarge
                    Text(name, Modifier.weight(1f), style = style, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(value, half, style = style, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        add { Muted(arrived) }
    }
    Lines(openAt = if (openAt == 0) 0 else openAt + 1, lines) // after the headers
}

/** The whole of one row. */
@Composable
private fun RowScreen(headers: List<String>, row: List<String>) = Lines(
    openAt = 0,
    lines = row.mapIndexed { c, cell ->
        {
            Column(Modifier.semantics(mergeDescendants = true) {}, horizontalAlignment = Alignment.CenterHorizontally) {
                if (headers[c].isNotEmpty()) Muted(headers[c])
                val style = if (c == 0) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge
                Text(cell, style = style, textAlign = TextAlign.Center)
            }
        }
    },
)

/** A list whose lines shrink and fade near the round edge. */
@Composable
private fun Lines(openAt: Int, lines: List<@Composable () -> Unit>) {
    val listState = rememberTransformingLazyColumnState(openAt)
    val spec = rememberTransformationSpec()
    val config = LocalConfiguration.current
    val margins = PaddingValues(config.screenWidthDp.dp * MARGIN_FRACTION, config.screenHeightDp.dp * MARGIN_FRACTION)
    ScreenScaffold(listState, contentPadding = margins) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding, verticalArrangement = Arrangement.spacedBy(ROW_GAP, Alignment.CenterVertically)) {
            items(lines.size) {
                Box(
                    Modifier.fillMaxWidth().transformedHeight(this, spec).graphicsLayer { with(spec) { applyContentTransformation(scrollProgress) } },
                    contentAlignment = Alignment.Center,
                ) { lines[it]() }
            }
        }
    }
}

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Center, maxLines: Int = Int.MAX_VALUE) = Text(
    text, modifier, color = DuetColors.TextSecondary, textAlign = textAlign, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    style = MaterialTheme.typography.labelSmall,
)
