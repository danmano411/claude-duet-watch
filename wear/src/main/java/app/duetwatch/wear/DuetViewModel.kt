package app.duetwatch.wear

import app.duetwatch.shared.Card
import app.duetwatch.shared.drawings
import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import app.duetwatch.shared.noPreview
import app.duetwatch.shared.prose
import app.duetwatch.shared.proseText
import app.duetwatch.shared.withoutOpenBlock
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** How long the phone has to show our message in its state before the send counts as failed. Also caps each Data Layer call. */
const val CONFIRM_TIMEOUT_MS = 10_000L

/** How long the voice screen waits for Duet's answer before handing over to Messages. */
const val ANSWER_TIMEOUT_MS = 60_000L

/** Duet updates a streaming answer in place; each message of it is read aloud once its text stops changing this long. */
const val SPEAK_SETTLE_MS = 1_500L

/** The user ends dictation, but a forgotten mic must not stay open: it stops this long after the last new word... */
const val QUIET_LIMIT_MS = 60_000L

/** ...and after this long in any case. What was said is sent. */
const val TALK_LIMIT_MS = 5 * 60_000L

/** How long the recognizer may take over its last words once dictation has ended. */
const val RESULT_TIMEOUT_MS = 5_000L

/** A recognizer that failed is started again after this long: the service needs a moment to let go of the old one. */
const val RESTART_MS = 500L

private const val REJECTED = "" // never a message id

sealed interface UiState {
    data object Idle : UiState
    data class Listening(val partial: String = "", val level: Float = 0f) : UiState
    data class Sending(val text: String) : UiState

    /** The phone took the message. [late]: no answer within [ANSWER_TIMEOUT_MS], it will land in Messages. */
    data class Waiting(val text: String, val late: Boolean = false) : UiState
    /** [messages]: Claude's answer to our message, as far as it has arrived. */
    data class Answer(val messages: List<ChatMessage>) : UiState {
        /** Their prose: blocks are drawn apart from it. */
        val text get() = messages.map { it.prose }.filter { it.isNotBlank() }.joinToString("\n\n")
    }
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
    private val startVoice: (goOn: Boolean) -> Boolean, // goOn: after a pause. False: no mic permission or no recognizer
    private val stopVoice: () -> Unit, // stop capturing, the recognizer still delivers a result
    private val openKeyboard: () -> Boolean, // false: no system input on this watch
    private val speak: (text: String, queue: Boolean) -> Unit, // no-op while muted; queue: after what is being read
    private val stopSpeaking: () -> Unit,
    private val scope: CoroutineScope,
    private val newId: () -> String = { UUID.randomUUID().toString() },
    private val is24Hour: () -> Boolean = { false }, // how a time is read out
) {
    private val _state = MutableStateFlow<UiState>(UiState.Idle)
    val state: StateFlow<UiState> = _state

    /** Null until the first read of the DataItem finishes. */
    val phone: StateFlow<PhoneState?> = phoneState.stateIn(scope, SharingStarted.Eagerly, null)

    /** Answers are read aloud only while the voice screen is on top. */
    var voiceScreenShowing = false

    private var job: Job? = null
    private var retry: () -> Unit = ::listen
    private var hushed = false // a tap: nothing more of this answer is read

    private var heard = "" // of this dictation, up to the last pause
    private var ended = false // the user, or a limit, ended it: the next result is the last
    private val pauseEnds get() = phone.value?.pauseEnds == true

    /** A send in flight always finishes (confirm, hand-off), so new input waits until it has. */
    private val busy get() = _state.value is UiState.Sending

    fun listen() {
        if (busy) return
        job?.cancel()
        stopSpeaking() // never transcribe our own voice
        heard = ""
        ended = false
        if (startVoice(false)) {
            _state.value = UiState.Listening()
            launchJob { limit() }
        } else {
            _state.value = UiState.Idle
            keyboard()
        }
    }

    /** A tap on the voice screen: stop reading, and leave the rest of the answer unread. */
    fun hush() {
        hushed = true
        stopSpeaking()
    }

    /** Opens the system input. */
    fun type() {
        if (!busy) keyboard()
    }

    @OptIn(FlowPreview::class)
    private suspend fun limit() {
        withTimeoutOrNull(TALK_LIMIT_MS) {
            state.map { (it as? UiState.Listening)?.partial }.distinctUntilChanged().debounce(QUIET_LIMIT_MS).first()
        }
        end()
    }

    /** Stops capturing. The recognizer still delivers what it heard; one that does not is not waited for. */
    private fun end() {
        if (_state.value !is UiState.Listening || ended) return
        ended = true
        stopVoice()
        launchJob {
            delay(RESULT_TIMEOUT_MS)
            (_state.value as? UiState.Listening)?.let { finish(it.partial) }
        }
    }

    /** The key again while listening. False if that does not end anything, so it starts listening as usual. */
    fun endDictation(): Boolean = (_state.value is UiState.Listening && !pauseEnds).also { if (it) end() }

    /**
     * The recognizer gives up at a pause. Unless that is to end the dictation, it is started again
     * and what it hears next is added to what it [heard].
     */
    private fun goOn(): Boolean {
        if (pauseEnds || ended || !startVoice(true)) return false
        _state.value = UiState.Listening(heard)
        return true
    }

    private fun finish(text: String) = if (text.isBlank()) fail(UiState.NoSpeech, ::listen) else submit(text, spoken = true)

    private fun withHeard(text: String) = "$heard $text".trim()

    fun onPartial(text: String) {
        if (text.isNotBlank()) updateListening { it.copy(partial = withHeard(text)) }
    }

    fun onLevel(level: Float) = updateListening { it.copy(level = level) }

    /** A phrase is complete, and the recognizer listens on. */
    fun onSegment(text: String) {
        val listening = _state.value as? UiState.Listening ?: return
        heard = if (text.isBlank()) listening.partial else withHeard(text)
        if (pauseEnds) finish(heard) else _state.value = UiState.Listening(heard)
    }

    /** The recognizer is done. An empty [text] erases nothing: after phrases, and after a pause, it is empty. */
    fun onSpeech(text: String) {
        val listening = _state.value as? UiState.Listening ?: return
        heard = if (text.isBlank() && !pauseEnds) listening.partial else withHeard(text)
        if (!goOn()) finish(heard)
    }

    /** [noSpeech]: nothing was heard. Anything else means voice is not usable right now. */
    fun onVoiceError(noSpeech: Boolean) {
        val listening = _state.value as? UiState.Listening ?: return
        if (!pauseEnds) heard = listening.partial
        when {
            noSpeech -> if (!goOn()) finish(heard)
            heard.isBlank() -> {
                _state.value = UiState.Idle
                keyboard()
            }
            ended || pauseEnds -> finish(heard)
            // Half a message is not sent: the recognizer is started again, for as long as [limit] allows.
            else -> job?.let { scope.launch(it) { delay(RESTART_MS); if (!goOn()) finish(heard) } }
        }
    }

    /** Spoken or typed text. Blank text is never sent, and nothing new while a send is in flight. */
    fun submit(text: String, spoken: Boolean) {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        val ask = Ask(t, spoken)
        launchJob { deliver(ask) }
    }

    fun onEdgeButton() = when (_state.value) {
        is UiState.Listening -> end()
        UiState.PhoneNotConnected, UiState.SetupNeeded, UiState.SendFailed, UiState.NotConfirmed,
        UiState.NoSpeech, UiState.NoInput -> retry()
        else -> listen()
    }

    /** The recognizer was released (activity stopped, or the voice screen left): drop what was heard. */
    fun cancelListening() {
        if (_state.value !is UiState.Listening) return
        job?.cancel()
        _state.value = UiState.Idle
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

        // The answer is what Duet says after ours in the thread, up to the next message of the user's:
        // often several short messages. Duet re-posts its whole history, so each must also be an id we
        // had not seen before sending.
        // Duet can also turn the message down after the phone passed it on; the phone then marks it FAILED.
        val answers = phone.mapNotNull { s -> s?.messages?.answerTo(req.id, ask.seen)?.takeIf { it.isNotEmpty() } }
        val rejected = withTimeoutOrNull(ANSWER_TIMEOUT_MS) {
            phone.mapNotNull { s ->
                val messages = s?.messages.orEmpty()
                when {
                    messages.any { it.id == req.id && it.status == Status.FAILED } -> true
                    messages.answerTo(req.id, ask.seen).isNotEmpty() -> false
                    else -> null
                }
            }.first()
        }
        if (rejected == true) return fail(UiState.SendFailed, again)
        if (rejected == null) {
            _state.value = UiState.Waiting(ask.text, late = true)
            return
        }
        follow(answers.distinctUntilChanged(), ask.spoken)
    }

    private fun List<ChatMessage>.answerTo(id: String, seen: Set<String>) =
        dropWhile { it.id != id }.drop(1).dropWhile { it.fromUser }.takeWhile { !it.fromUser }.filter { it.id !in seen }

    /**
     * Shows the answer as it grows, in place or by more messages. Each message is read aloud once,
     * when it settles; what has been read is not read again, however it grows. A block still
     * arriving at the end of one is left off until it settles, and is never read.
     */
    private suspend fun follow(answers: Flow<List<ChatMessage>>, aloud: Boolean) = coroutineScope {
        hushed = false
        val said = HashMap<String, String>() // id to what was read
        val settling = HashMap<String, Pair<String, Job>>()
        val settled = HashMap<String, String>() // id to its text once it stopped changing
        var answer = emptyList<ChatMessage>()
        fun show() {
            val shown = answer.map { if (settled[it.id] == it.text) it else it.copy(text = withoutOpenBlock(it.text)) }
            if (shown.any { it.text.isNotBlank() }) _state.value = UiState.Answer(shown)
        }
        answers.collect { now ->
            answer = now
            show()
            val ids = now.mapTo(HashSet()) { it.id }
            // A line read off Duet's screen changes its id when the notification arrives, with fuller text.
            (settling.keys - ids).forEach { settling.remove(it)?.second?.cancel() }
            for (m in now) {
                if (m.noPreview || settling[m.id]?.first == m.text) continue
                settling[m.id]?.second?.cancel()
                settling[m.id] = m.text to launch {
                    delay(SPEAK_SETTLE_MS)
                    settled[m.id] = m.text
                    show()
                    val closed = m.copy(text = withoutOpenBlock(m.text))
                    // A card is a sentence of Duet's; other messages that are only blocks are not read out.
                    val silent = closed.prose.isBlank() && closed.drawings.none { it.value is Card }
                    if (m.id in said || silent) return@launch // read already, or nothing to say
                    val words = closed.proseText(is24Hour = is24Hour())
                    val renamed = said.any { (id, text) -> id !in ids && words.startsWith(text) }
                    if (aloud && !hushed && !renamed && voiceScreenShowing) {
                        speak(words, said.isNotEmpty())
                        said[m.id] = words
                    }
                }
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
