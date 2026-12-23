package app.duetwatch.wear

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.duetwatch.shared.spoken

/** Reads answers aloud. [muted] is remembered across launches. */
class Speaker(context: Context) {
    private val prefs = context.getSharedPreferences("speaker", Context.MODE_PRIVATE)
    private var mutedState by mutableStateOf(prefs.getBoolean(KEY_MUTED, false))
    private var ready = false
    private val pending = mutableListOf<String>() // asked for before the engine was ready

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) Log.w(TAG, "text to speech unavailable ($status)")
        if (ready) pending.forEachIndexed { i, text -> say(text, queue = i > 0) }
        pending.clear()
    }

    var muted: Boolean
        get() = mutedState
        set(value) {
            mutedState = value
            prefs.edit().putBoolean(KEY_MUTED, value).apply()
            if (value) stop()
        }

    /** [queue]: after what is being read, instead of cutting it off. */
    fun speak(text: String, queue: Boolean) {
        if (muted) return
        if (ready) return say(text, queue)
        if (!queue) pending.clear()
        pending += text
    }

    fun stop() {
        pending.clear()
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()

    private fun say(text: String, queue: Boolean) {
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        tts.speak(spoken(text), if (queue) TextToSpeech.QUEUE_ADD else TextToSpeech.QUEUE_FLUSH, null, "answer")
    }

    private companion object {
        const val TAG = "DuetSpeaker"
        const val KEY_MUTED = "muted"
    }
}
