package app.duetwatch.wear

import android.content.Context
import android.media.AudioAttributes
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Reads answers aloud. [muted] is remembered across launches. */
class Speaker(context: Context) {
    private val prefs = context.getSharedPreferences("speaker", Context.MODE_PRIVATE)
    private var mutedState by mutableStateOf(prefs.getBoolean(KEY_MUTED, false))
    private var ready = false
    private var pending: String? = null

    private val tts: TextToSpeech = TextToSpeech(context.applicationContext) { status ->
        ready = status == TextToSpeech.SUCCESS
        if (!ready) Log.w(TAG, "text to speech unavailable ($status)")
        pending?.takeIf { ready }?.let(::say)
        pending = null
    }

    var muted: Boolean
        get() = mutedState
        set(value) {
            mutedState = value
            prefs.edit().putBoolean(KEY_MUTED, value).apply()
            if (value) stop()
        }

    fun speak(text: String) {
        if (muted) return
        if (ready) say(text) else pending = text
    }

    fun stop() {
        pending = null
        if (ready) tts.stop()
    }

    fun shutdown() = tts.shutdown()

    private fun say(text: String) {
        tts.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANT)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "answer")
    }

    private companion object {
        const val TAG = "DuetSpeaker"
        const val KEY_MUTED = "muted"
    }
}
