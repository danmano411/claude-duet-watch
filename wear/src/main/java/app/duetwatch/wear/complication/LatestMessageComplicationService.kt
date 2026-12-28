package app.duetwatch.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.text.format.DateFormat
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.LongTextComplicationData
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import app.duetwatch.wear.EXTRA_ROUTE
import app.duetwatch.wear.MainActivity
import app.duetwatch.wear.tile.TileLine
import app.duetwatch.wear.tile.linesAhead
import app.duetwatch.wear.tile.readState
import app.duetwatch.wear.tile.route
import java.time.Instant

/** Request codes 0 and 1 are the shortcut's and the countdown's. */
private const val FIRST_REQUEST_CODE = 2
private val WHITESPACE = Regex("""\s+""")

/**
 * What the tile shows, on one line, and nothing at all for the tile's notices. The watch face is given
 * the lines still to come at once, so an event starts and ends on it with the phone away.
 */
class LatestMessageComplicationService : SuspendingTimelineComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.LONG_TEXT) longText("Next: 9:30 AM Stand-up").build() else null

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        if (request.complicationType != ComplicationType.LONG_TEXT) return null
        // Unreadable: null keeps what the watch face has.
        val state = readState().getOrElse { return null }
        // Only alone: a timeline may not go from a line to nothing.
        val lines = linesAhead(state, Instant.now(), DateFormat.is24HourFormat(this)).let { all -> all.filterNot { it.notice }.ifEmpty { all.take(1) } }
        var from = Instant.EPOCH
        val entries = lines.dropLast(1).mapIndexed { nth, line ->
            TimelineEntry(TimeInterval(from, line.until!!), data(line, nth)).also { from = line.until }
        }
        return ComplicationDataTimeline(data(lines.last(), lines.lastIndex), entries)
    }

    /** Each line has a request code of its own: extras do not tell one intent from another. */
    private fun data(line: TileLine, nth: Int): ComplicationData {
        if (line.notice) return NoDataComplicationData()
        val tap = PendingIntent.getActivity(
            this, FIRST_REQUEST_CODE + nth, Intent(this, MainActivity::class.java).putExtra(EXTRA_ROUTE, line.route),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return longText(line.text).setTapAction(tap).build()
    }

    private fun longText(line: String) = PlainComplicationText.Builder(line.replace(WHITESPACE, " ")).build().let { LongTextComplicationData.Builder(it, it) }
}
