package app.duetwatch.wear

import app.duetwatch.shared.ChatMessage
import app.duetwatch.shared.NO_PREVIEW
import app.duetwatch.shared.PhoneState
import app.duetwatch.shared.SendRequest
import app.duetwatch.shared.Status
import app.duetwatch.shared.appended
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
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
    private var sendHangs = false
    private var echo: Status? = Status.SENT // what the phone reports for our message; null = never confirms
    private val sent = mutableListOf<SendRequest>()
    private var finishOk = true
    private val finished = mutableListOf<String>()
    private var voiceAvailable = true
    private var keyboardAvailable = true
    private var keyboardOpened = 0
    private val spoken = mutableListOf<String>()
    private val queued = mutableListOf<Boolean>()
    private val calls = mutableListOf<String>()
    private var ids = 0

    private fun TestScope.vm(phoneState: Flow<PhoneState> = phone) = DuetViewModel(
        phoneState = phoneState,
        phoneReachable = { if (lookupHangs) awaitCancellation(); reachable },
        sendToPhone = { req ->
            sent += req
            if (sendHangs) awaitCancellation()
            // Like the real phone: an id it already has is not sent to Duet or recorded again.
            echo?.let { s -> if (!has(req.id)) mine(req.id, req.text, s) }
            delivered
        },
        finishOnPhone = { id -> finished += id; finishOk },
        startVoice = { goOn -> calls += if (goOn) "goOn" else "startVoice"; voiceAvailable },
        stopVoice = { calls += "stopVoice" },
        openKeyboard = { keyboardOpened++; keyboardAvailable },
        speak = { text, queue -> spoken += text; queued += queue },
        stopSpeaking = { calls += "stopSpeaking" },
        scope = backgroundScope,
        newId = { "id${ids++}" },
    ).also { it.voiceScreenShowing = true; runCurrent() }

    private fun has(id: String) = phone.value.messages.any { it.id == id }

    /** The phone records our message, as it does once Duet took it (or could not). */
    private fun mine(id: String, text: String, status: Status) = phone.update {
        it.copy(messages = it.messages.appended(ChatMessage(id, text, true, 0, status)))
    }

    private fun incoming(id: String, text: String) = phone.update {
        it.copy(messages = it.messages.appended(ChatMessage(id, text, false, 0, Status.RECEIVED)))
    }

    private fun answer(vm: DuetViewModel) = (vm.state.value as? UiState.Answer)?.text

    /** Says [text] and ends it with a tap on the mic. */
    private fun TestScope.say(vm: DuetViewModel, text: String) {
        vm.listen()
        vm.onEdgeButton()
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
        vm.onEdgeButton()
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

    @Test fun firstPhoneStateReadThatNeverCompletesGivesUpAfterTenSeconds() = runTest {
        val vm = vm(phoneState = emptyFlow())
        say(vm, "hello")
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        assertEquals(UiState.PhoneNotConnected, vm.state.value)
        assertTrue(sent.isEmpty())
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

    @Test fun unconfirmedSendSaysSoAfterTenSeconds() = runTest {
        echo = null
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(CONFIRM_TIMEOUT_MS - 1)
        assertEquals(UiState.Sending("hello"), vm.state.value)
        advanceTimeBy(2)
        assertEquals(UiState.NotConfirmed, vm.state.value)
    }

    @Test fun sendCallThatNeverReturnsIsNotConfirmedNotFailed() = runTest {
        sendHangs = true
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        assertEquals(UiState.NotConfirmed, vm.state.value)
        sendHangs = false
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf("id0", "id0"), sent.map { it.id }) // the phone may have it: same id, so it can drop the repeat
        assertEquals(UiState.Waiting("hello"), vm.state.value)
    }

    @Test fun retryAfterConfirmTimeoutReusesTheRequest() = runTest {
        echo = null
        val vm = vm()
        say(vm, "send the contract to Sam")
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        echo = Status.SENT
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf("id0", "id0"), sent.map { it.id })
        assertEquals(1, phone.value.messages.count { it.text == "send the contract to Sam" })
        assertEquals(UiState.Waiting("send the contract to Sam"), vm.state.value)
    }

    @Test fun retryWhenThePhoneAlreadyHasTheRequestDoesNotResend() = runTest {
        echo = null
        val vm = vm()
        say(vm, "send the contract to Sam")
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        mine("id0", "send the contract to Sam", Status.SENT) // the state update was just late
        vm.onEdgeButton()
        runCurrent()
        assertEquals(1, sent.size)
        assertEquals(UiState.Waiting("send the contract to Sam"), vm.state.value)
    }

    @Test fun retryFindsALateNeedsPhoneAndHandsOffWithoutResending() = runTest {
        echo = null
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(CONFIRM_TIMEOUT_MS + 1)
        mine("id0", "hello", Status.NEEDS_PHONE)
        vm.onEdgeButton()
        runCurrent()
        assertEquals(1, sent.size)
        assertEquals(listOf("id0"), finished)
        assertEquals(UiState.NeedsPhone, vm.state.value)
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

    @Test fun statusFailedShowsSendFailedAndRetrySendsAFreshRequest() = runTest {
        echo = Status.FAILED
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.SendFailed, vm.state.value)
        echo = Status.SENT
        vm.onEdgeButton() // FAILED means Duet never got it, and the phone keeps that id: a new id is safe
        runCurrent()
        assertEquals(listOf("id0", "id1"), sent.map { it.id })
        assertEquals(UiState.Waiting("hello"), vm.state.value)
    }

    @Test fun lockedPhoneKeepsTheMessageAndTheWatchSaysSoWithoutResending() = runTest {
        echo = Status.HELD
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.PhoneLocked, vm.state.value)
        assertFalse(vm.state.value.keepsScreenOn)
        assertEquals(listOf("id0"), sent.map { it.id })
        assertTrue(finished.isEmpty())
    }

    @Test fun messageDuetTurnsDownWhileWaitingShowsSendFailedAndRetryUsesANewId() = runTest {
        val vm = vm()
        say(vm, "hello")
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        mine("id0", "hello", Status.FAILED) // the phone heard from Duet that it was not sent
        runCurrent()
        assertEquals(UiState.SendFailed, vm.state.value)
        assertTrue(spoken.isEmpty())
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf("id0", "id1"), sent.map { it.id })
    }

    @Test fun aNewMessageThatSitsBeforeOursInTheThreadIsNotTheAnswer() = runTest {
        val vm = vm()
        say(vm, "hello")
        // An older answer turns up late (read off Duet's screen) and is placed in front of our message.
        phone.update { it.copy(messages = listOf(ChatMessage("older", "an older answer", false, 0, Status.RECEIVED)) + it.messages) }
        runCurrent()
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        incoming("a1", "the real answer")
        runCurrent()
        assertEquals("the real answer", answer(vm))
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
        assertEquals("hi there", answer(vm))
        assertFalse(vm.state.value.keepsScreenOn)
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("hi there"), spoken)
    }

    @Test fun streamingAnswerFollowsUpdatesAndIsSpokenOnceSettled() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "Hel")
        runCurrent()
        assertEquals("Hel", answer(vm))
        advanceTimeBy(SPEAK_SETTLE_MS / 2)
        incoming("a", "Hello there") // same id, text updated in place
        runCurrent()
        assertEquals("Hello there", answer(vm))
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Hello there"), spoken)
        incoming("a", "Hello there, and more")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("Hello there, and more", answer(vm))
        assertEquals(1, spoken.size)
    }

    @Test fun anAnswerInSeveralMessagesGrowsAndEachIsSpokenInOrder() = runTest {
        val vm = vm()
        say(vm, "plan my week")
        listOf("a" to "Monday.", "b" to "Tuesday.", "c" to "Wednesday.").forEach { (id, text) ->
            incoming(id, text)
            advanceTimeBy(1_000)
        }
        assertEquals("Monday.\n\nTuesday.\n\nWednesday.", answer(vm))
        advanceTimeBy(SPEAK_SETTLE_MS)
        assertEquals(listOf("Monday.", "Tuesday.", "Wednesday."), spoken)
        assertEquals(listOf(false, true, true), queued) // the later ones wait for the one being read
        incoming("b", "Tuesday.") // a re-post
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(3, spoken.size)
    }

    @Test fun theAnswerEndsAtTheNextMessageOfTheUsers() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "hi")
        mine("typed", "something else", Status.RECEIVED)
        incoming("b", "about something else")
        runCurrent()
        assertEquals("hi", answer(vm))
    }

    // A line read off Duet's screen takes the notification's id when that arrives.
    @Test fun anAnswerThatChangesItsIdIsNotSpokenAgain() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("s1", "hi there")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        phone.update { s -> s.copy(messages = s.messages.map { if (it.id == "s1") it.copy(id = "n1", text = "hi there, friend") else it }) }
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("hi there, friend", answer(vm))
        assertEquals(listOf("hi there"), spoken)
    }

    @Test fun anIdThatChangesBeforeTheReadingLeavesOnlyTheFullerTextToRead() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("s1", "Hel")
        advanceTimeBy(SPEAK_SETTLE_MS / 2)
        phone.update { s -> s.copy(messages = s.messages.map { if (it.id == "s1") it.copy(id = "n1", text = "Hello there.") else it }) }
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Hello there."), spoken)
    }

    @Test fun aReplyWithNoPreviewIsNotReadOutUntilItsTextIsThere() = runTest {
        val vm = vm()
        say(vm, "hello")
        phone.update { it.copy(messages = it.messages.appended(ChatMessage("n", NO_PREVIEW, false, 0, Status.RECEIVED, cut = true))) }
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("Long message", answer(vm))
        assertTrue(spoken.isEmpty())
        incoming("n", "Here is all of it.")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Here is all of it."), spoken)
    }

    @Test fun chipsAreShownAsChipsAndReadAsTheirLabel() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "Which day? [[chips: Tuesday | Thursday]]")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("Which day?", answer(vm))
        assertEquals(listOf("Which day?\n2 reply choices"), spoken)
    }

    // Duet's own card, read off its screen, stands for a sentence that was read out before.
    @Test fun aMessageThatIsOnlyACardIsReadOutAsItsSentence() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "[[card Flight DL123: Gate = B12 | Seat = 14C]]")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Flight DL123: Gate B12, Seat 14C."), spoken)
    }

    @Test fun aMessageThatIsOnlyChipsIsNotReadOut() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "[[chips: Tuesday | Thursday]]")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("", answer(vm))
        assertTrue(spoken.isEmpty())
        incoming("b", "Or say another.")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Or say another."), spoken)
        assertEquals(listOf(false), queued)
    }

    @Test fun aBlockStillArrivingIsNeitherShownNorRead() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "[[chips: Tu")
        runCurrent()
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        incoming("a", "[[chips: Tuesday]]")
        incoming("b", "Which day? [[chips: Fri")
        runCurrent()
        assertEquals("Which day?", answer(vm))
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("Which day?"), spoken)
    }

    // It never closed, so it is ordinary text: shown, but its raw start is still not read out.
    @Test fun aBlockThatStaysOpenIsShownOnceItSettles() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "Type this: [[")
        runCurrent()
        assertEquals("Type this:", answer(vm))
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("Type this: [[", answer(vm))
        assertEquals(listOf("Type this:"), spoken)
    }

    @Test fun anAnswerWithChipsThatChangesItsIdIsNotReadAgain() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("s1", "Which day? [[chips: Tuesday]]")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        phone.update { s -> s.copy(messages = s.messages.map { if (it.id == "s1") it.copy(id = "n1") else it }) }
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(1, spoken.size)
    }

    @Test fun aTapStopsTheReadingAndWhatWasStillToBeRead() = runTest {
        val vm = vm()
        say(vm, "hello")
        incoming("a", "Monday.")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        incoming("b", "Tuesday.")
        runCurrent()
        calls.clear()
        vm.hush()
        incoming("c", "Wednesday.")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(listOf("stopSpeaking"), calls)
        assertEquals(listOf("Monday."), spoken)
        assertEquals("Monday.\n\nTuesday.\n\nWednesday.", answer(vm))
    }

    @Test fun aMessageAfterTheTimeoutLeavesTheHandOverStanding() = runTest {
        val vm = vm()
        say(vm, "hello")
        advanceTimeBy(ANSWER_TIMEOUT_MS + 1)
        incoming("a", "sorry, that took a while")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals(UiState.Waiting("hello", late = true), vm.state.value)
        assertTrue(spoken.isEmpty())
    }

    @Test fun typedSendIsNotSpoken() = runTest {
        val vm = vm()
        vm.submit("hello", spoken = false)
        runCurrent()
        incoming("new", "hi there")
        advanceTimeBy(SPEAK_SETTLE_MS + 1)
        assertEquals("hi there", answer(vm))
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

    @Test fun retryBeforeAnythingWasSentSendsOnceAndNewTextGetsANewId() = runTest {
        reachable = false
        val vm = vm()
        say(vm, "hello")
        reachable = true
        vm.onEdgeButton()
        runCurrent()
        assertEquals(listOf(SendRequest("id0", "hello")), sent)
        assertEquals(UiState.Waiting("hello"), vm.state.value)
        vm.submit("again", spoken = false)
        runCurrent()
        assertEquals(listOf("id0", "id1"), sent.map { it.id })
    }

    @Test fun micAndNewLaunchesAreIgnoredWhileSending() = runTest {
        echo = null
        val vm = vm()
        say(vm, "hello")
        vm.listen() // ASSIST or launcher intent
        vm.onEdgeButton()
        vm.type()
        runCurrent()
        assertEquals(UiState.Sending("hello"), vm.state.value)
        assertEquals(1, calls.count { it == "startVoice" })
        assertEquals(0, keyboardOpened)
        mine("id0", "hello", Status.NEEDS_PHONE)
        runCurrent()
        assertEquals(listOf("id0"), finished) // the hand-off still happens
        vm.listen() // Waiting, NeedsPhone and the rest may be interrupted
        assertEquals(UiState.Listening(), vm.state.value)
    }

    @Test fun aSecondSubmitWhileSendingDoesNothing() = runTest {
        echo = null
        val vm = vm()
        vm.submit("Tuesday", spoken = false)
        runCurrent()
        vm.submit("Tuesday", spoken = false) // a second tap on a chip
        runCurrent()
        assertEquals(UiState.Sending("Tuesday"), vm.state.value)
        assertEquals(1, sent.size)
    }

    @Test fun noSystemInputShowsAnError() = runTest {
        voiceAvailable = false
        keyboardAvailable = false
        val vm = vm()
        vm.listen()
        assertEquals(UiState.NoInput, vm.state.value)
        voiceAvailable = true
        vm.onEdgeButton()
        assertEquals(UiState.Listening(), vm.state.value)
        vm.cancelListening()
        vm.type()
        assertEquals(UiState.NoInput, vm.state.value)
    }

    @Test fun edgeButtonWhileListeningFinishesListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onEdgeButton()
        assertEquals("stopVoice", calls.last())
    }

    @Test fun aPauseDoesNotEndDictation() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("remind me")
        vm.onSpeech("remind me to")
        vm.onVoiceError(noSpeech = true) // still thinking
        assertEquals(UiState.Listening("remind me to"), vm.state.value)
        vm.onPartial("call Sam")
        assertEquals(UiState.Listening("remind me to call Sam"), vm.state.value)
        assertEquals(listOf("startVoice", "goOn", "goOn"), calls - "stopSpeaking") // one recognizer for all of it
        assertTrue(sent.isEmpty())
        vm.onEdgeButton()
        vm.onSpeech("call Sam at five")
        runCurrent()
        assertEquals(listOf("remind me to call Sam at five"), sent.map { it.text })
    }

    /** As the Galaxy Watch7 reports it: a segment for each phrase, new partials after each, and nothing in the end. */
    @Test fun phrasesOfALongDictationAreJoined() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("remind me")
        vm.onSegment("remind me to call")
        vm.onPartial("")
        assertEquals(UiState.Listening("remind me to call"), vm.state.value)
        vm.onPartial("about")
        assertEquals(UiState.Listening("remind me to call about"), vm.state.value)
        vm.onSegment("about Friday")
        vm.onEdgeButton()
        vm.onSegment("and milk") // still said before the tap
        assertTrue(sent.isEmpty())
        vm.onSpeech("")
        runCurrent()
        assertEquals(listOf("remind me to call about Friday and milk"), sent.map { it.text })
        assertEquals(0, calls.count { it == "goOn" })
    }

    @Test fun aLongDictationThatEndsByItselfGoesOn() = runTest {
        val vm = vm()
        vm.listen()
        vm.onSegment("remind me")
        vm.onSpeech("")
        assertEquals(UiState.Listening("remind me"), vm.state.value)
        assertEquals("goOn", calls.last())
        assertTrue(sent.isEmpty())
    }

    @Test fun aPhraseEndsDictationWhenAPauseIsToEndIt() = runTest {
        val vm = vm()
        vm.listen()
        phone.update { it.copy(pauseEnds = true) } // read only after listening had started
        runCurrent()
        vm.onSegment("what is next")
        runCurrent()
        assertEquals(listOf("what is next"), sent.map { it.text })
    }

    @Test fun endedInAPauseSendsWhatWasSaid() = runTest {
        val vm = vm()
        vm.listen()
        vm.onSpeech("what is next")
        vm.onEdgeButton()
        vm.onVoiceError(noSpeech = true) // nothing more was said
        runCurrent()
        assertEquals(listOf("what is next"), sent.map { it.text })
    }

    @Test fun aRecognizerThatFailsIsStartedAgainAndSendsNothing() = runTest {
        val vm = vm()
        vm.listen()
        vm.onSpeech("delete everything")
        vm.onPartial("but not")
        vm.onVoiceError(noSpeech = false)
        assertEquals(UiState.Listening("delete everything but not"), vm.state.value)
        assertEquals(1, calls.count { it == "goOn" })
        advanceTimeBy(RESTART_MS + 1)
        assertEquals(2, calls.count { it == "goOn" })
        assertTrue(sent.isEmpty())
        vm.onPartial("the photos")
        vm.onEdgeButton()
        vm.onSpeech("the photos")
        runCurrent()
        assertEquals(listOf("delete everything but not the photos"), sent.map { it.text })
        assertEquals(0, keyboardOpened)
    }

    @Test fun aRecognizerThatKeepsFailingEndsWithTheLimit() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("hello")
        repeat((QUIET_LIMIT_MS / RESTART_MS).toInt() + 20) {
            if (vm.state.value is UiState.Listening) vm.onVoiceError(noSpeech = false)
            advanceTimeBy(RESTART_MS + 1)
        }
        runCurrent()
        assertEquals(listOf("hello"), sent.map { it.text })
    }

    @Test fun aRestartIsDroppedWithItsDictation() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("hello")
        vm.onVoiceError(noSpeech = false)
        vm.cancelListening()
        vm.listen()
        advanceTimeBy(RESTART_MS + 1)
        assertEquals(0, calls.count { it == "goOn" })
        assertEquals(UiState.Listening(), vm.state.value)
    }

    @Test fun anEmptyResultDoesNotEraseWhatWasHeard() = runTest {
        val vm = vm()
        vm.listen()
        vm.onSpeech("delete everything")
        vm.onPartial("but not the photos")
        vm.onPartial("")
        assertEquals(UiState.Listening("delete everything but not the photos"), vm.state.value)
        vm.onSpeech("")
        vm.onEdgeButton()
        vm.onSpeech("")
        runCurrent()
        assertEquals(listOf("delete everything but not the photos"), sent.map { it.text })
    }

    @Test fun aPauseEndsDictationWhenThatIsChosen() = runTest {
        phone.update { it.copy(pauseEnds = true) }
        val vm = vm()
        vm.listen()
        vm.onSpeech("what is next")
        runCurrent()
        assertEquals(listOf("what is next"), sent.map { it.text })
        phone.update { it.copy(messages = emptyList()) }
        vm.listen()
        vm.onPartial("um")
        vm.onVoiceError(noSpeech = true)
        assertEquals(UiState.NoSpeech, vm.state.value)
    }

    @Test fun theKeyAgainEndsDictationOnlyWhenTheUserEndsIt() = runTest {
        val vm = vm()
        assertFalse(vm.endDictation()) // not listening: the key starts it
        vm.listen()
        assertTrue(vm.endDictation())
        assertEquals("stopVoice", calls.last())
        phone.update { it.copy(pauseEnds = true) }
        runCurrent()
        assertFalse(vm.endDictation())
    }

    @Test fun aForgottenMicStops() = runTest {
        val vm = vm()
        vm.listen()
        advanceTimeBy(QUIET_LIMIT_MS - 1)
        vm.onPartial("hello") // a new word starts the wait again
        advanceTimeBy(QUIET_LIMIT_MS - 1)
        vm.onVoiceError(noSpeech = true) // the recognizer starting over does not
        assertFalse("stopVoice" in calls)
        advanceTimeBy(2)
        runCurrent()
        assertEquals("stopVoice", calls.last())
        vm.onVoiceError(noSpeech = true)
        runCurrent()
        assertEquals(listOf("hello"), sent.map { it.text })
    }

    @Test fun endlessTalkStops() = runTest {
        val vm = vm()
        vm.listen()
        repeat(100) {
            vm.onPartial("word $it")
            advanceTimeBy(TALK_LIMIT_MS / 90)
        }
        assertTrue("stopVoice" in calls)
    }

    @Test fun aRecognizerThatNeverAnswersDoesNotKeepListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("hello")
        vm.onEdgeButton()
        advanceTimeBy(RESULT_TIMEOUT_MS + 1)
        runCurrent()
        assertEquals(listOf("hello"), sent.map { it.text })
        phone.update { it.copy(messages = emptyList()) }
        vm.listen()
        vm.onEdgeButton()
        advanceTimeBy(RESULT_TIMEOUT_MS + 1)
        runCurrent()
        assertEquals(UiState.NoSpeech, vm.state.value)
    }

    @Test fun tappingOnDoesNotKeepAStuckRecognizerListening() = runTest {
        val vm = vm()
        vm.listen()
        vm.onPartial("hello")
        repeat(3) {
            vm.onEdgeButton()
            advanceTimeBy(RESULT_TIMEOUT_MS / 2)
        }
        runCurrent()
        assertEquals(listOf("hello"), sent.map { it.text })
    }

    @Test fun leavingTheVoiceScreenEndsListeningWithoutSending() = runTest {
        val vm = vm()
        vm.listen()
        vm.cancelListening()
        assertEquals(UiState.Idle, vm.state.value)
        vm.onSpeech("late result") // from a recognizer that is already gone
        runCurrent()
        assertTrue(sent.isEmpty())
    }

    @Test fun screenStaysOnOnlyWhileSomethingIsLive() {
        val on = listOf(UiState.Listening(), UiState.Sending("a"), UiState.Waiting("a"))
        val off = listOf(
            UiState.Idle, UiState.Waiting("a", late = true), UiState.Answer(emptyList()), UiState.PhoneNotConnected,
            UiState.SetupNeeded, UiState.SendFailed, UiState.NotConfirmed, UiState.NeedsPhone, UiState.PhoneLocked, UiState.NoSpeech,
            UiState.NoInput,
        )
        assertTrue(on.all { it.keepsScreenOn })
        assertTrue(off.none { it.keepsScreenOn })
    }
}
