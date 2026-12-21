package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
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

private const val REJECTED = "" // never a message id

sealed interface UiState {
    data object Idle : UiState
    data class Listening(val partial: String = "", val level: Float = 0f) : UiState
    data class Sending(val text: String) : UiState

    /** The phone took the message. [late]: no answer within [ANSWER_TIMEOUT_MS], it will land in Messages. */
    data class Waiting(val text: String, val late: Boolean = false) : UiState
    data class Answer(val text: String) : UiState
    data object PhoneNotConnected : UiState
    data object SetupNeeded : UiState
    /** The phone recorded the message as not delivered to Duet. */
    data object SendFailed : UiState

    /** The message went out, or may have, but the phone never confirmed it. Retry reuses its id. */
    data object NotConfirmed : UiState
    data object NeedsPhone : UiState

    /** The phone is locked and Duet takes nothing then; the phone sends the message when it is unlocked. */
    data object PhoneLocked : UiState
    data object NoSpeech : UiState

    /** Neither the recognizer nor the system input is available. */
    data object NoInput : UiState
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
    private val openKeyboard: () -> Boolean, // false: no system input on this watch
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

    /** A send in flight always finishes (confirm, hand-off), so new input waits until it has. */
    private val busy get() = _state.value is UiState.Sending

    fun listen() {
        if (busy) return
        job?.cancel()
        stopSpeaking() // never transcribe our own voice
        if (startVoice()) {
            _state.value = UiState.Listening()
        } else {
            _state.value = UiState.Idle
            keyboard()
        }
    }

    /** Opens the system input. */
    fun type() {
        if (!busy) keyboard()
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
            keyboard()
        }
    }

    /** Spoken or typed text. Blank text is never sent. */
    fun submit(text: String, spoken: Boolean) {
        val t = text.trim()
        if (t.isEmpty()) return
        val ask = Ask(t, spoken)
        launchJob { deliver(ask) }
    }

    fun onEdgeButton() = when (_state.value) {
        is UiState.Listening -> stopVoice()
        UiState.PhoneNotConnected, UiState.SetupNeeded, UiState.SendFailed, UiState.NotConfirmed,
        UiState.NoSpeech, UiState.NoInput -> retry()
        else -> listen()
    }

    /** The recognizer was released (activity stopped, or the voice screen left): drop what was heard. */
    fun cancelListening() {
        if (_state.value is UiState.Listening) _state.value = UiState.Idle
    }

    private fun keyboard() {
        if (!openKeyboard()) fail(UiState.NoInput, ::listen)
    }

    /**
     * One question. Once its [req] has been handed to the phone, every retry reuses it, so the
     * phone (which drops an id it already has) can never pass the same request to Duet twice.
     */
    private class Ask(val text: String, val spoken: Boolean) {
        var req: SendRequest? = null
        var seen: Set<String> = emptySet() // message ids already in the state when [req] was first sent
    }

    private suspend fun deliver(ask: Ask) {
        _state.value = UiState.Sending(ask.text)
        val again = { launchJob { deliver(ask) } }
        if (!withinTimeout(phoneReachable)) return fail(UiState.PhoneNotConnected, again)
        val now = withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { phone.filterNotNull().first() }
            ?: return fail(UiState.PhoneNotConnected, again)
        if (!now.listenerEnabled || !now.duetPackageSet) return fail(UiState.SetupNeeded, again)

        // FAILED means Duet never got it, so only then may the same text go out under a new id.
        val known = ask.req?.let { r -> now.messages.firstOrNull { it.id == r.id } }
        val req = ask.req?.takeIf { known?.status != Status.FAILED }
            ?: SendRequest(newId(), ask.text).also { ask.req = it; ask.seen = now.messages.mapTo(HashSet()) { m -> m.id } }
        val mine: ChatMessage = known?.takeIf { it.status != Status.FAILED } ?: run {
            when (withTimeoutOrNull(CONFIRM_TIMEOUT_MS) { sendToPhone(req) }) {
                false -> return fail(UiState.PhoneNotConnected, again)
                null -> return fail(UiState.NotConfirmed, again) // the call hung: it may have gone out
                true -> Unit
            }
            withTimeoutOrNull(CONFIRM_TIMEOUT_MS) {
                phone.mapNotNull { s -> s?.messages?.firstOrNull { it.id == req.id } }.first()
            } ?: return fail(UiState.NotConfirmed, again)
        }
        when (mine.status) {
            Status.FAILED -> return fail(UiState.SendFailed, again)
            Status.NEEDS_PHONE -> return handOff(req.id)
            Status.HELD -> { _state.value = UiState.PhoneLocked; return }
            Status.SENT, Status.RECEIVED -> _state.value = UiState.Waiting(ask.text)
        }

        // The answer is the first message from Duet that comes after ours in the thread. Duet re-posts
        // its whole history, so it must also be an id we had not seen before sending.
        // Duet can also turn the message down after the phone passed it on; the phone then marks it FAILED.
        val seen = ask.seen
        val answerId = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
            phone.mapNotNull { s ->
                if (s?.messages?.any { it.id == req.id && it.status == Status.FAILED } == true) REJECTED
                else s?.messages?.dropWhile { it.id != req.id }?.firstOrNull { !it.fromUser && it.id !in seen }?.id
            }.first()
        }
        if (answerId == REJECTED) return fail(UiState.SendFailed, again)
        if (answerId == null) {
            _state.value = UiState.Waiting(ask.text, late = true)
            return
        }
        // Follow the answer while Duet streams it in place; read it aloud once, when it settles.
        var said = false
        phone.mapNotNull { s -> s?.messages?.firstOrNull { it.id == answerId }?.text }
            .distinctUntilChanged()
            .collectLatest { answer ->
                _state.value = UiState.Answer(answer)
                delay(SPEAK_SETTLE_MS)
                if (ask.spoken && !said && voiceScreenShowing) {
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
