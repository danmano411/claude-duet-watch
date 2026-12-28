package app.duetwatch.wear

import android.graphics.drawable.Icon
import androidx.wear.watchface.complications.data.ComplicationData
import androidx.wear.watchface.complications.data.ComplicationType
import androidx.wear.watchface.complications.data.MonochromaticImage
import androidx.wear.watchface.complications.data.NoDataComplicationData
import androidx.wear.watchface.complications.data.PlainComplicationText
import androidx.wear.watchface.complications.data.RangedValueComplicationData
import androidx.wear.watchface.complications.data.ShortTextComplicationData
import androidx.wear.watchface.complications.datasource.ComplicationRequest
import androidx.wear.watchface.complications.datasource.SuspendingComplicationDataSourceService

/** Debug only: fixed values for the two sides of the watch face, for photos and checks. With a [goal] it has a scale. */
abstract class SampleSource(
    private val text: String?,
    private val spoken: String = "",
    private val icon: Int? = null,
    private val value: Float = 0f,
    private val goal: Float = 0f,
) : SuspendingComplicationDataSourceService() {
    override fun getPreviewData(type: ComplicationType): ComplicationData? = data(type)

    override suspend fun onComplicationRequest(request: ComplicationRequest): ComplicationData? = data(request.complicationType)

    private fun data(type: ComplicationType): ComplicationData? {
        if (text == null) return NoDataComplicationData()
        val short = PlainComplicationText.Builder(text).build()
        val description = PlainComplicationText.Builder(spoken).build()
        val image = icon?.let { MonochromaticImage.Builder(Icon.createWithResource(this, it)).build() }
        return when (type) {
            ComplicationType.RANGED_VALUE -> RangedValueComplicationData.Builder(value, 0f, goal, description).setText(short).setMonochromaticImage(image).build()
            ComplicationType.SHORT_TEXT -> ShortTextComplicationData.Builder(short, description).setMonochromaticImage(image).build()
            else -> null
        }
    }
}

class SampleSteps : SampleSource("6240", "6240 of 10000 steps", R.drawable.sample_steps, 6240f, 10000f)

class SampleBattery : SampleSource("82", "Battery 82 percent", R.drawable.sample_battery, 82f, 100f)

class SampleSleep : SampleSource("86", "Sleep score 86 of 100", R.drawable.ic_sleep, 86f, 100f)

class SampleHeart : SampleSource("68", "68 beats per minute", R.drawable.sample_heart)

class SampleMessages : SampleSource("3", "3 unread messages", R.drawable.ic_chat)

class SampleNoIcon : SampleSource("72%", "Humidity 72 percent")

class SampleLong : SampleSource("1,234.5", "1234.5 kilometers", R.drawable.sample_steps)

class SampleNothing : SampleSource(null)
