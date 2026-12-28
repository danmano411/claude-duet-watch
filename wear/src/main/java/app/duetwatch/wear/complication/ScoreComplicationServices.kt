package app.duetwatch.wear.complication

import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService
import app.duetwatch.shared.Protocol
import app.duetwatch.shared.Score
import app.duetwatch.shared.Scores
import app.duetwatch.shared.toScores
import app.duetwatch.wear.R
import app.duetwatch.wear.tile.readItem
import java.time.Instant
import java.time.ZoneId

private const val HEALTH = "com.samsung.android.wear.shealth"

/** A score from Samsung Health, sent by the phone; empty once it is too old. A tap opens Samsung's own [screen] on it. */
abstract class ScoreComplicationService(
    private val name: String,
    private val icon: Int,
    private val requestCode: Int,
    private val screen: String,
    private val pick: (Scores) -> Score?,
) : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type, 80)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? {
        // Unreadable: null keeps what the watch face has.
        val scores = readItem(Protocol.PATH_SCORES) { it.toScores() }.getOrElse { return null }
        val score = scores?.let(pick)?.takeIf { it.stands(Instant.now(), ZoneId.systemDefault()) }
        return data(request.complicationType, score?.value)
    }

    // Without a score it still has its tap, which NoDataComplicationData would not.
    private fun data(type: ComplicationType, score: Int?): ComplicationData? {
        val text = PlainComplicationText.Builder(score?.toString() ?: if (type == ComplicationType.SHORT_TEXT) "--" else "").build()
        val spoken = PlainComplicationText.Builder(if (score == null) "$name, none yet" else "$name $score of 100").build()
        // Samsung's screens share a task, so without CLEAR_TASK the last one opened comes back.
        val open = Intent().setClassName(HEALTH, "$HEALTH.app.$screen").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        val tap = PendingIntent.getActivity(this, requestCode, open, PendingIntent.FLAG_IMMUTABLE)
        val image = MonochromaticImage.Builder(Icon.createWithResource(this, icon)).build()
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder((score ?: 0).toFloat(), 0f, 100f, spoken).setText(text).setMonochromaticImage(image).setTapAction(tap).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(text, spoken).setMonochromaticImage(image).setTapAction(tap).build()
            else -> null
        }
    }
}

class SleepScoreComplicationService : ScoreComplicationService("Sleep score", R.drawable.ic_sleep, 2, "sleep.view.SleepActivity", Scores::sleep)

class EnergyScoreComplicationService : ScoreComplicationService("Energy score", R.drawable.ic_energy, 3, "vitality.view.VitalityActivity", Scores::energy)
