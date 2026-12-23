package app.duetwatch.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationText
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.CountDownTimeReference
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.data.TimeDifferenceComplicationText
import androidx.wear.watchface.complications.data.TimeDifferenceStyle
import androidx.wear.watchface.complications.datasource.ComplicationDataTimeline
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingTimelineComplicationDataSourceService
import androidx.wear.watchface.complications.datasource.TimeInterval
import androidx.wear.watchface.complications.datasource.TimelineEntry
import app.duetwatch.shared.Countdown
import app.duetwatch.shared.Part
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.parts
import app.duetwatch.wear.EXTRA_ROUTE
import app.duetwatch.wear.MainActivity
import app.duetwatch.wear.R
import app.duetwatch.wear.ROUTE_CONVERSATION
import app.duetwatch.wear.tile.readState
import java.time.Instant

/** The countdowns in Duet's stored messages that have not ended at [now], soonest first, one for each moment. */
fun PhoneState.countdownsAhead(now: Instant): List<Countdown> = messages
    .filterNot { it.fromUser }
    .flatMap { parts(it.text) }
    .mapNotNull { (it as? Part.Drawn)?.value as? Countdown }
    .filter { it.target.toInstant() > now }
    .distinctBy { it.target.toInstant() }
    .sortedBy { it.target.toInstant() }

/**
 * The time left to the soonest countdown, then "--". The watch keeps the state item itself and is
 * given every countdown still ahead at once, so this stays right with the phone away.
 */
class CountdownComplicationService : SuspendingTimelineComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? =
        if (type == ComplicationType.SHORT_TEXT) countingDown("Countdown", Instant.now().plusSeconds(65 * 60)) else null

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationDataTimeline? {
        if (request.complicationType != ComplicationType.SHORT_TEXT) return null
        // Unreadable: null keeps what the watch face has.
        val state = readState().getOrElse { return null }
        var from = Instant.EPOCH
        val entries = state?.countdownsAhead(Instant.now()).orEmpty().map {
            val to = it.target.toInstant()
            TimelineEntry(TimeInterval(from, to), countingDown(it.label, to)).also { from = to }
        }
        return ComplicationDataTimeline(shortText(PlainComplicationText.Builder("--").build(), "No countdown"), entries)
    }

    private fun countingDown(label: String, target: Instant) = shortText(
        TimeDifferenceComplicationText.Builder(TimeDifferenceStyle.SHORT_DUAL_UNIT, CountDownTimeReference(target)).build(),
        label,
    )

    private fun shortText(text: ComplicationText, description: String): ComplicationData {
        // Its own request code: extras do not tell this intent from the shortcut's.
        val tap = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java).putExtra(EXTRA_ROUTE, ROUTE_CONVERSATION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return ShortTextComplicationData.Builder(text, PlainComplicationText.Builder(description).build())
            .setMonochromaticImage(MonochromaticImage.Builder(Icon.createWithResource(this, R.drawable.ic_timer)).build())
            .setTapAction(tap)
            .build()
    }
}
