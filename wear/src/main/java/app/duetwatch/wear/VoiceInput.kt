package app.duetwatch.wear

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log

/** Recognizer RMS (dB) mapped to a 0..1 level: quieter than MIN is 0, louder than MAX is 1. */
private const val RMS_MIN_DB = -2f
private const val RMS_MAX_DB = 10f

/**
 * [SpeechRecognizer] with partial results. Create, start, stop and release on the main thread.
 * Each dictation gets a fresh recognizer, which keeps it from hitting "recognizer busy".
 */
class VoiceInput(
    private val context: Context,
    private val onPartial: (String) -> Unit,
    private val onLevel: (Float) -> Unit,
    private val onSegment: (String) -> Unit,
    private val onResult: (String) -> Unit,
    private val onError: (noSpeech: Boolean) -> Unit,
) {
    private var recognizer: SpeechRecognizer? = null

    /**
     * False when the mic permission is missing or the watch has no recognizer. To [goOn] after a pause the same
     * recognizer is used: a new one would be cut off along with the old one, whose connection it shares.
     *
     * With [phrases] the recognizer is asked to listen through pauses and report each phrase. One that cannot
     * ends at the first pause as usual.
     */
    fun start(goOn: Boolean, phrases: Boolean): Boolean {
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (!granted || !SpeechRecognizer.isRecognitionAvailable(context)) {
            Log.i(TAG, "voice unavailable (permission=$granted)")
            return false
        }
        if (!goOn) release()
        val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
            recognizer = it
            it.setRecognitionListener(Listener(it))
        }
        r.startListening(
            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, context.packageName)
                .apply {
                    if (phrases) {
                        putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS)
                        putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, QUIET_LIMIT_MS.toInt())
                    }
                },
        )
        return true
    }

    /** Stop capturing; the recognizer still delivers what it heard. */
    fun stop() {
        recognizer?.stopListening()
    }

    fun release() {
        recognizer?.destroy()
        recognizer = null
    }

    private inner class Listener(private val owner: SpeechRecognizer) : RecognitionListener {
        // Callbacks from a recognizer we already replaced or released are dropped.
        private val current get() = recognizer === owner

        override fun onPartialResults(results: Bundle) {
            if (current) results.firstText()?.let(onPartial)
        }

        override fun onSegmentResults(results: Bundle) {
            if (current) onSegment(results.firstText().orEmpty())
        }

        override fun onEndOfSegmentedSession() {
            if (current) onResult("")
        }

        override fun onResults(results: Bundle) {
            if (current) onResult(results.firstText().orEmpty())
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (current) onLevel(((rmsdB - RMS_MIN_DB) / (RMS_MAX_DB - RMS_MIN_DB)).coerceIn(0f, 1f))
        }

        override fun onError(error: Int) {
            if (!current) return
            Log.i(TAG, "recognizer error $error")
            val noSpeech = error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
            if (!noSpeech) release() // of no more use: the next start gets a new one
            onError(noSpeech)
        }

        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit
    }

    private fun Bundle.firstText() = getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()

    private companion object {
        const val TAG = "DuetVoice"
    }
}
