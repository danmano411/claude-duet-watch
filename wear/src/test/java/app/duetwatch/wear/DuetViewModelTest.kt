package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import app.duetwatch.shared.appended
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DuetViewModelTest {
    private val phone = MutableStateFlow(PhoneState(listenerEnabled = true, duetPackageSet = true))
    private var reachable = true
    private var lookupHangs = false
    private var delivered = true
    private var echo: Status? = Status.SENT // what the phone reports for our message; null = never confirms
    private val sent = mutableListOf<SendRequest>()
    private var finishOk = true
    private val finished = mutableListOf<String>()
    private var voiceAvailable = true
    private var keyboardOpened = 0
    private val spoken = mutableListOf<String>()
    private val calls = mutableListOf<String>()
    private var ids = 0

    private fun TestScope.vm() = DuetViewModel(
        phoneState = phone,
        phoneReachable = { if (lookupHangs) awaitCancellation(); reachable },
        sendToPhone = { req ->
            sent += req
            echo?.let { s -> phone.update { it.copy(messages = it.messages.appended(ChatMessage(req.id, req.text, true, 0, s))) } }
            delivered
        },
        finishOnPhone = { id -> finished += id; finishOk },
        startVoice = { calls += "startVoice"; voiceAvailable },
        stopVoice = { calls += "stopVoice" },
        openKeyboard = { keyboardOpened++ },
        speak = { spoken += it },
        stopSpeaking = { calls += "stopSpeaking" },
        scope = backgroundScope,
        newId = { "id${ids++}" },
    ).also { it.voiceScreenShowing = true; runCurrent() }

    private fun incoming(id: String, text: String) = phone.update {
        it.copy(messages = it.messages.appended(ChatMessage(id, text, false, 0, Status.RECEIVED)))
    }

    private fun TestScope.say(vm: DuetViewModel, text: String) {
        vm.listen()
        vm.onSpeech(text)
        runCurrent()
    }

    @Test fun blankSpeechIsNotSent() = runTest {
        val vm = vm()
        say(vm, "  \n ")
        assertEquals(UiState.NoSpeech, vm.state.value)
        assertTrue(sent.isEmpty())
    }

    @Test fun blankTypedTextIsNotSent() = runTest {
        val vm = vm()
        vm.submit("   ", spoken = false)
        runCurrent()
        assertEquals(UiState.Idle, vm.state.value)
        assertTrue(sent.isEmpty())
    }

    @Test fun partialResultsAndLevelUpdateListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("what is")
        vm.onLevel(0.5f)
        assertEquals(UiState.Listening("what is", 0.5f), vm.state.value)
    }

    @Test fun listeningStopsSpeechFirst() = runTest {
        val vm = vm()
        vm.listen()
        assertEquals(listOf("stopSpeaking", "startVoice"), calls)
    }

    @Test fun voiceUnavailableFallsBackToKeyboard() = runTest {
        voiceAvailable = false
        val vm = vm()
        vm.listen()
        assertEquals(1, keyboardOpened)
        assertEquals(UiState.Idle, vm.state.value)
    }

    @Test fun recognizerErrorFallsBackToKeyboardButNoMatchShowsNoSpeech() = runTest {
        val vm = vm()
        vm.listen()
        vm.onVoiceError(noSpeech = true)
        assertEquals(UiState.NoSpeech, vm.state.value)
        vm.listen()
        vm.onVoiceError(noSpeech = false)
        assertEquals(UiState.Idle, vm.state.value)
        assertEquals(1, keyboardOpened)
    }

    @Test fun noPhoneNodeShowsPhoneNotConnected() = runTest {
        reachable = false
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.PhoneNotConnected, vm.state.value)
        assertTrue(sent.isEmpty())
    }

    @Test fun phoneLookupThatNeverAnswersGivesUpAfterTenSeconds() = runTest {
        lookupHangs = true
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.Sending("hello"), vm.state.value)
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        assertEquals(UiState.PhoneNotConnected, vm.state.value)
    }

    @Test fun failedMessageSendShowsPhoneNotConnected() = runTest {
        delivered = false
        echo = null
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.PhoneNotConnected, vm.state.value)
    }

    @Test fun missingSetupShowsSetupNeeded() = runTest {
        phone.value = PhoneState(listenerEnabled = false, duetPackageSet = true)
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.SetupNeeded, vm.state.value)
        assertTrue(sent.isEmpty())
    }

    @Test fun unconfirmedSendGivesUpAfterTenSeconds() = runTest {
        echo = null
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(CONFIRM_TIMEOUT_MS - 1)
        assertEquals(UiState.Sending("hello"), vm.state.value)
        advanceTimeBy(2)
        assertEquals(UiState.SendFailed, vm.state.value)
    }

    @Test fun statusSentWaitsForTheAnswer() = runTest {
        val vm = vm()
        say(vm, "  hello ")
        assertEquals(listOf(SendRequest("id0", "hello")), sent)
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        assertTrue(vm.state.value.keepsScreenOn)
    }

    @Test fun needsPhoneOpensTheShareOnThePhoneOnce() = runTest {
        echo = Status.NEEDS_PHONE
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.NeedsPhone, vm.state.value)
        incoming("x", "unrelated") // the phone republishes; the message is still NEEDS_PHONE
        runCurrent()
        assertEquals(listOf("id0"), finished)
    }

    @Test fun failedFinishOnPhoneIsShownAndRetryOnlyReopens() = runTest {
        echo = Status.NEEDS_PHONE
        finishOk = false
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.PhoneNotConnected, vm.state.value)
        finishOk = true
        vm.onEdgeButton()
        runCurrent()
        assertEquals(UiState.NeedsPhone, vm.state.value)
        assertEquals(listOf("id0", "id0"), finished)
        assertEquals(1, sent.size) // the text is not sent twice
    }

    @Test fun statusFailedShowsSendFailed() = runTest {
        echo = Status.FAILED
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.SendFailed, vm.state.value)
    }

    @Test fun firstNewIncomingMessageIsTheAnswerAndIsSpoken() = runTest {
        incoming("old", "earlier answer")
        val vm = vm()
        say(vm, "hello")
        incoming("old", "earlier answer") // Duet re-posts its history: not a new answer
        runCurrent()
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        incoming("new", "hi there")
        runCurrent()
        assertEquals(UiState.Answer("hi there"), vm.state.value)
        assertFalse(vm.state.value.keepsScreenOn)
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("hi there"), spoken)
    }

    @Test fun streamingAnswerFollowsUpdatesAndIsSpokenOnceSettled() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "Hel")
        runCurrent()
        assertEquals(UiState.Answer("Hel"), vm.state.value)
        advanceTimeBy(SPEAK_SETTLE_MS / 2)
        incoming("a", "Hello there") // same id, text updated in place
        runCurrent()
        assertEquals(UiState.Answer("Hello there"), vm.state.value)
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Hello there"), spoken)
        incoming("a", "Hello there, and more")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(UiState.Answer("Hello there, and more"), vm.state.value)
        assertEquals(1, spoken.size)
    }

    @Test fun typedSendIsNotSpoken() = runTest {
        val vm = vm()
        vm.submit("hello", spoken = false)
        runCurrent()
        incoming("new", "hi there")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(UiState.Answer("hi there"), vm.state.value)
        assertTrue(spoken.isEmpty())
    }

    @Test fun answerIsNotSpokenWhenVoiceScreenIsHidden() = runTest {
        val vm = vm()
        say(vm, "hello")
        vm.voiceScreenShowing = false
        incoming("new", "hi there")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertTrue(spoken.isEmpty())
    }

    @Test fun noAnswerWithinSixtySecondsHandsOverToMessages() = runTest {
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(ANSWER_TIMEOUT_MS + 1)
        assertEquals(UiState.Waiting("hello", late = true), vm.state.value)
        assertFalse(vm.state.value.keepsScreenOn)
    }

    @Test fun retryAfterPhoneNotConnectedResendsTheSameTextWithANewId() = runTest {
        reachable = false
        val vm = vm()
        say(vm, "hello")
        reachable = true
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf(SendRequest("id0", "hello")), sent)
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        echo = Status.FAILED
        vm.submit("again", spoken = false)
        runCurrent()
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf("id0", "id1", "id2"), sent.map { it.id })
    }

    @Test fun edgeButtonWhileListeningFinishesListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onEdgeButton()
        assertEquals("stopVoice", calls.last())
    }

    @Test fun stoppingTheActivityEndsListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onStop()
        assertEquals(UiState.Idle, vm.state.value)
        vm.onSpeech("late result") // from a recognizer that is already gone
        runCurrent()
        assertTrue(sent.isEmpty())
    }

    @Test fun screenStaysOnOnlyWhileSomethingIsLive() {
        val on = listOf(UiState.Listening(), UiState.Sending("a"), UiState.Waiting("a"))
        val off = listOf(
            UiState.Idle, UiState.Waiting("a", late = true), UiState.Answer("a"), UiState.PhoneNotConnected,
            UiState.SetupNeeded, UiState.SendFailed, UiState.NeedsPhone, UiState.NoSpeech,
        )
        assertTrue(on.all { it.keepsScreenOn })
        assertTrue(off.none { it.keepsScreenOn })
    }
}
