package app.duetwatch.wear.complication

import android.app.PendingIntent
import android.content.Intent
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Score
import app.duetwatch.shared.Scores
import app.duetwatch.shared.toScores
import app.duetwatch.wear.tile.readItem
import java.time.Instant
import java.time.ZoneId

private const val HEALTH = "com.samsung.android.wear.shealth"

/** A score from Samsung Health, sent by the phone; nothing once it is too old. A tap opens Samsung's own [screen] on it. */
abstract class ScoreComplicationService(
    private val name: String,
    private val requestCode: Int,
    private val screen: String,
    private val pick: (Scores) -> Score?,
) : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, 80)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        // Unreadable: null keeps what the watch face has.
        val scores = readItem(Protocol.PATH_SCORES) { it.toScores() }.getOrElse { return null }
        val score = scores?.let(pick)?.takeIf { it.stands(Instant.now(), ZoneId.systemDefault()) } ?: return NoDataComplicationData()
        return data(request.complicationType, score.value)
    }

    private fun data(type: ComplicationType, score: Int): ComplicationData? {
        val text = PlainComplicationText.Builder("$score").build()
        val spoken = PlainComplicationText.Builder("$name $score of 100").build()
        val tap = PendingIntent.getActivity(this, requestCode, Intent().setClassName(HEALTH, "$HEALTH.app.$screen"), PendingIntent.FLAG_IMMUTABLE)
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(score.toFloat(), 0f, 100f, spoken).setText(text).setTapAction(tap).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, spoken).setTapAction(tap).build()
            else -> null
        }
    }
}

class SleepScoreComplicationService : ScoreComplicationService("Sleep score", 2, "sleep.view.SleepActivity", Scores::sleep)

class EnergyScoreComplicationService : ScoreComplicationService("Energy score", 3, "vitality.view.VitalityActivity", Scores::energy)
