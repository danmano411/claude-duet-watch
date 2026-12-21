package app.duetwatch.wear

import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long the phone has to show our message in its state before the send counts as failed. Also caps each Data Layer call. */
const val CONFIRM_TIMEOUT_MS = 10_000L

/** How long the voice screen waits for Duet's answer before handing over to Messages. */
const val ANSWER_TIMEOUT_MS = 60_000L

/** Duet updates a streaming answer in place; it is read aloud once its text stops changing this long. */
const val SPEAK_SETTLE_MS = 1_500L

sealed interface UiState {
    data object Idle : UiState
    data class Listening(val partial: String = "", val level: Float = 0f) : UiState
    data class Sending(val text: String) : UiState

    /** The phone took the message. [late]: no answer within [ANSWER_TIMEOUT_MS], it will land in Messages. */
    data class Waiting(val text: String, val late: Boolean = false) : UiState
    data class Answer(val text: String) : UiState
    data object PhoneNotConnected : UiState
    data object SetupNeeded : UiState
    data object SendFailed : UiState
    data object NeedsPhone : UiState
    data object NoSpeech : UiState
}

/** The screen stays on only while something live is happening. */
val UiState.keepsScreenOn: Boolean
    get() = this is UiState.Listening || this is UiState.Sending || (this is UiState.Waiting && !late)

/**
 * The voice flow: listen, send through the phone, wait for Duet's answer. The phone's state
 * DataItem is the only source of truth: a send counts once a message with our id shows up in it.
 * Everything platform-bound comes in as a function so tests can pass plain lambdas.
 */
class DuetViewModel(
    phoneState: Flow<PhoneState>,
    private val phoneReachable: suspend () -> Boolean,
    private val sendToPhone: suspend (SendRequest) -> Boolean,
    private val finishOnPhone: suspend (messageId: String) -> Boolean, // opens the hand-off to Duet on the phone
    private val startVoice: () -> Boolean, // false: no mic permission or no recognizer
    private val stopVoice: () -> Unit, // stop capturing, the recognizer still delivers a result
    private val openKeyboard: () -> Unit,
    private val speak: (String) -> Unit, // no-op while muted
    private val stopSpeaking: () -> Unit,
    private val scope: CoroutineScope,
    private val newId: () -> String = { UUID.randomUUID().toString() },
) {
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state

    /** Null until the first read of the DataItem finishes. */
    val phone: StateFlow<PhoneState?> = phoneState.stateIn(scope, SharingStarted.Eagerly, null)

    /** Answers are read aloud only while the voice screen is on top. */
    var voiceScreenShowing = false

    private var job: Job? = null
    private var retry: () -> Unit = ::listen

    fun listen() {
        job?.cancel()
        stopSpeaking() // never transcribe our own voice
        if (startVoice()) {
            _state.value = UiState.Listening()
        } else {
            _state.value = UiState.Idle
            openKeyboard()
        }
    }

    fun onPartial(text: String) = updateListening { it.copy(partial = text) }

    fun onLevel(level: Float) = updateListening { it.copy(level = level) }

    fun onSpeech(text: String) {
        if (_state.value !is UiState.Listening) return
        if (text.isBlank()) fail(UiState.NoSpeech, ::listen) else submit(text, spoken = true)
    }

    /** [noSpeech]: nothing was heard. Anything else means voice is not usable right now. */
    fun onVoiceError(noSpeech: Boolean) {
        if (_state.value !is UiState.Listening) return
        if (noSpeech) {
            fail(UiState.NoSpeech, ::listen)
        } else {
            _state.value = UiState.Idle
            openKeyboard()
        }
    }

    /** Spoken or typed text. Blank text is never sent. */
    fun submit(text: String, spoken: Boolean) {
        val t = text.trim()
        if (t.isEmpty()) return
        launchJob { deliver(t, spoken) }
    }

    fun onEdgeButton() = when (_state.value) {
        is UiState.Listening -> stopVoice()
        UiState.PhoneNotConnected, UiState.SetupNeeded, UiState.SendFailed, UiState.NoSpeech -> retry()
        else -> listen()
    }

    /** The activity stopped and released the recognizer, so a listen in progress is over. */
    fun onStop() {
        if (_state.value is UiState.Listening) _state.value = UiState.Idle
    }

    private suspend fun deliver(text: String, spoken: Boolean) {
        _state.value = UiState.Sending(text)
        val again = { submit(text, spoken) }
        if (!withinTimeout(phoneReachable)) return fail(UiState.PhoneNotConnected, again)
        val before = phone.filterNotNull().first()
        if (!before.listenerEnabled || !before.duetPackageSet) return fail(UiState.SetupNeeded, again)

        val req = SendRequest(newId(), text)
        if (!withinTimeout { sendToPhone(req) }) return fail(UiState.PhoneNotConnected, again)
        val mine = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
            phone.mapNotNull { s -> s?.messages?.firstOrNull { it.id == req.id } }.first()
        }
        when (mine?.status) {
            null, Status.FAILED -> return fail(UiState.SendFailed, again)
            Status.NEEDS_PHONE -> return handOff(req.id)
            Status.SENT, Status.RECEIVED -> _state.value = UiState.Waiting(text)
        }

        // Duet re-posts its whole history, so "new" means an id we had not seen before sending.
        val seen = before.messages.mapTo(HashSet()) { it.id }
        val answerId = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
            phone.mapNotNull { s -> s?.messages?.firstOrNull { !it.fromUser && it.id !in seen }?.id }.first()
        }
        if (answerId == null) {
            _state.value = UiState.Waiting(text, late = true)
            return
        }
        // Follow the answer while Duet streams it in place; read it aloud once, when it settles.
        var said = false
        phone.mapNotNull { s -> s?.messages?.firstOrNull { it.id == answerId }?.text }
            .distinctUntilChanged()
            .collectLatest { answer ->
                _state.value = UiState.Answer(answer)
                delay(SPEAK_SETTLE_MS)
                if (spoken && !said && voiceScreenShowing) {
                    said = true
                    speak(answer)
                }
            }
    }

    /** The phone could not deliver it by itself: have it open the hand-off to Duet. */
    private suspend fun handOff(id: String) {
        if (withinTimeout { finishOnPhone(id) }) {
            _state.value = UiState.NeedsPhone
        } else {
            fail(UiState.PhoneNotConnected) { launchJob { handOff(id) } }
        }
    }

    /** A Data Layer call that hangs counts as a failure, so no state waits forever. */
    private suspend fun withinTimeout(call: suspend () -> Boolean) = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { call() } == true

    private fun launchJob(block: suspend () -> Unit) {
        job?.cancel()
        job = scope.launch { block() }
    }

    private fun fail(state: UiState, retryWith: () -> Unit) {
        retry = retryWith
        _state.value = state
    }

    private fun updateListening(f: (UiState.Listening) -> UiState.Listening) {
        (_state.value as? UiState.Listening)?.let { _state.value = f(it) }
    }
}
