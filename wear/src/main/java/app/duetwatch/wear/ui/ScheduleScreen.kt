package app.duetwatch.wear.ui

import androidx.compose.runtime.Composable
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.Text
import app.duetwatch.shared.Day
import java.time.LocalDate

/** The events of [days], opening at [openAt]. [arrived]: when Duet sent them. */
@Composable
fun ScheduleScreen(days: List<Day>, openAt: LocalDate, arrived: String) {
    val listState = rememberTransformingLazyColumnState(days.indexOfFirst { it.date == openAt } + 1)
    ScreenScaffold(listState, contentPadding = screenPadding()) { padding ->
        TransformingLazyColumn(state = listState, contentPadding = padding) {
            item { Text(arrived, color = DuetColors.TextSecondary, style = MaterialTheme.typography.labelSmall) }
            items(days) { day ->
                ListHeader { Text(day.date.toString()) }
                for (e in day.events) Text("${e.start.toLocalTime()} ${e.title}", style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}
