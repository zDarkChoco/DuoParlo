package com.duoparlo.state

import com.duoparlo.domain.ExtractedModelPaths
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ModelReadinessState
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechRecognizerEngine
import com.duoparlo.domain.TranslationDirection
import com.duoparlo.domain.TranslationEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranslatorStateMachineTest {

    private class FakeSpeechRecognizerEngine : SpeechRecognizerEngine {
        val preloadedLanguages = mutableListOf<Language>()
        val startedLanguages = mutableListOf<Language>()
        var partialToEmit: String? = null
        var finalResult: String = ""
        var stopError: Throwable? = null
        var lastPartialCallback: ((String) -> Unit)? = null

        override suspend fun initialize(paths: ExtractedModelPaths) = Unit

        override suspend fun preloadLanguage(language: Language) {
            preloadedLanguages += language
        }

        override suspend fun startListening(
            language: Language,
            onPartialResult: (String) -> Unit,
        ) {
            startedLanguages += language
            lastPartialCallback = onPartialResult
            partialToEmit?.let(onPartialResult)
        }

        override suspend fun stopAndFinalize(): String {
            stopError?.let { throw it }
            return finalResult
        }

        override fun cancel() = Unit

        override fun close() = Unit
    }

    private class FakeTranslationEngine : TranslationEngine {
        val calls = mutableListOf<Pair<String, TranslationDirection>>()
        var nextResult: String = ""
        var nextError: Throwable? = null
        var translateGate: CompletableDeferred<Unit>? = null

        override suspend fun initialize(paths: ExtractedModelPaths) = Unit

        override suspend fun translate(text: String, direction: TranslationDirection): String {
            calls += text to direction
            translateGate?.await()
            nextError?.let { throw it }
            return nextResult
        }

        override fun close() = Unit
    }

    private fun TestScope.createReadyStateMachine(
        speechEngine: FakeSpeechRecognizerEngine = FakeSpeechRecognizerEngine(),
        translationEngine: FakeTranslationEngine = FakeTranslationEngine(),
    ): Triple<TranslatorStateMachine, FakeSpeechRecognizerEngine, FakeTranslationEngine> {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val machine = TranslatorStateMachine(
            speechEngine = speechEngine,
            translationEngine = translationEngine,
            scope = this,
            ioDispatcher = dispatcher,
        )
        machine.onModelStateChanged(ModelReadinessState.Ready)
        machine.onMicPermissionResult(granted = true)
        return Triple(machine, speechEngine, translationEngine)
    }

    @Test
    fun initialState_isIdleUserActiveThreeQuarterSplitEnglishAndChinese() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val machine = TranslatorStateMachine(
            speechEngine = FakeSpeechRecognizerEngine(),
            translationEngine = FakeTranslationEngine(),
            scope = this,
            ioDispatcher = dispatcher,
        )

        val state = machine.uiState.value
        assertEquals(SessionPhase.IDLE, state.phase)
        assertEquals(SpeakerSide.USER, state.activePane)
        assertEquals(Language.ENGLISH, state.userLanguage)
        assertEquals(Language.CHINESE, state.localLanguage)
        assertNull(state.activeSpeaker)
        assertEquals(0.75f, state.paneLayoutSpec().userWeight, 0.001f)
        assertEquals(0.25f, state.paneLayoutSpec().localWeight, 0.001f)
        assertTrue(state.paneLayoutSpec().userShowsLanguageSelector)
        assertFalse(state.paneLayoutSpec().localShowsLanguageSelector)
        assertFalse(state.hasMicPermission)
        assertTrue(state.modelState is ModelReadinessState.Loading)
    }

    @Test
    fun userSpeaks_transitionsListeningTranslatingSwitchedToLocalPaneAndCallsEnToZh() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        speech.partialToEmit = "Hello"
        speech.finalResult = "Hello, how are you?"
        mt.nextResult = "你好，你好吗？"
        val gate = CompletableDeferred<Unit>()
        mt.translateGate = gate

        machine.onPushToSpeakPressed(SpeakerSide.USER)
        // Active pane stays USER while holding so button doesn't jump under finger
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activeSpeaker)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)

        runCurrent()
        assertEquals(listOf(Language.ENGLISH), speech.startedLanguages)
        assertEquals("Hello", machine.uiState.value.partialTranscript)

        machine.onPushToSpeakReleased(SpeakerSide.USER)
        runCurrent()

        assertEquals(SessionPhase.TRANSLATING, machine.uiState.value.phase)
        assertEquals("Hello, how are you?", machine.uiState.value.sourceTranscript)
        assertEquals("", machine.uiState.value.partialTranscript)

        // Late partial callback after release must not overwrite partialTranscript
        speech.lastPartialCallback?.invoke("stale partial")
        assertEquals("", machine.uiState.value.partialTranscript)

        gate.complete(Unit)
        advanceUntilIdle()

        val switched = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, switched.phase)
        assertEquals(SpeakerSide.LOCAL, switched.activePane)
        assertNull(switched.activeSpeaker)
        assertEquals("Hello, how are you?", switched.sourceTranscript)
        assertEquals("你好，你好吗？", switched.translatedText)
        assertNull(switched.statusMessage)
        assertNull(switched.errorMessage)
        assertEquals(0.25f, switched.paneLayoutSpec().userWeight, 0.001f)
        assertEquals(0.75f, switched.paneLayoutSpec().localWeight, 0.001f)
        assertEquals(
            listOf("Hello, how are you?" to TranslationDirection.EN_TO_ZH),
            mt.calls,
        )
        assertTrue(speech.preloadedLanguages.contains(Language.CHINESE))
    }

    @Test
    fun localReplies_transitionsBackToUserPaneAndCallsZhToEn() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()

        // Turn 1: User speaks -> Local pane becomes active 3/4
        speech.finalResult = "Where is the exit?"
        mt.nextResult = "出口在哪里？"
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)

        // Turn 2: Local replies -> User pane becomes active 3/4
        speech.finalResult = "请直走然后左转。"
        mt.nextResult = "Please go straight and turn left."
        val gate = CompletableDeferred<Unit>()
        mt.translateGate = gate

        machine.onPushToSpeakPressed(SpeakerSide.LOCAL)
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activeSpeaker)
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)
        runCurrent()

        machine.onPushToSpeakReleased(SpeakerSide.LOCAL)
        runCurrent()
        assertEquals(SessionPhase.TRANSLATING, machine.uiState.value.phase)

        gate.complete(Unit)
        advanceUntilIdle()

        val finalState = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, finalState.phase)
        assertEquals(SpeakerSide.USER, finalState.activePane)
        assertNull(finalState.activeSpeaker)
        assertEquals("请直走然后左转。", finalState.sourceTranscript)
        assertEquals("Please go straight and turn left.", finalState.translatedText)
        assertEquals(0.75f, finalState.paneLayoutSpec().userWeight, 0.001f)
        assertEquals(0.25f, finalState.paneLayoutSpec().localWeight, 0.001f)
        assertEquals(
            "请直走然后左转。" to TranslationDirection.ZH_TO_EN,
            mt.calls.last(),
        )
        assertEquals(Language.ENGLISH, speech.preloadedLanguages.last())
    }

    @Test
    fun inactiveQuarterPaneSpeaker_speakingDirectlyTriggersOppositeThreeQuarterPane() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()

        // Initially activePane == USER (0.75), so LOCAL is in the inactive 0.25 pane.
        speech.finalResult = "你好"
        mt.nextResult = "Hello"
        machine.onPushToSpeakPressed(SpeakerSide.LOCAL)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.LOCAL)
        advanceUntilIdle()

        assertEquals(SessionPhase.SWITCHED, machine.uiState.value.phase)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)
        assertEquals(0.75f, machine.uiState.value.paneLayoutSpec().userWeight, 0.001f)
        assertEquals("Hello", machine.uiState.value.translatedText)
        assertEquals("你好" to TranslationDirection.ZH_TO_EN, mt.calls.last())

        // Now switch to LOCAL active (0.75), putting USER in the inactive 0.25 pane.
        speech.finalResult = "Thank you"
        mt.nextResult = "谢谢"
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)
        assertEquals(0.25f, machine.uiState.value.paneLayoutSpec().userWeight, 0.001f)

        // USER speaks directly from the inactive 0.25 pane -> switches to opposite 0.75 pane (LOCAL).
        speech.finalResult = "Excuse me"
        mt.nextResult = "打扰一下"
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()

        val state = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, state.phase)
        assertEquals(SpeakerSide.LOCAL, state.activePane)
        assertEquals(0.75f, state.paneLayoutSpec().localWeight, 0.001f)
        assertEquals("打扰一下", state.translatedText)
        assertEquals("Excuse me" to TranslationDirection.EN_TO_ZH, mt.calls.last())
    }

    @Test
    fun swapLanguages_swapsAndClearsWhenResting_andIsBlockedDuringListeningAndTranslating() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        val gate = CompletableDeferred<Unit>()
        mt.translateGate = gate
        speech.finalResult = "Good morning"
        mt.nextResult = "早上好"

        // Blocked during LISTENING
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        runCurrent()
        machine.onSwapLanguages()
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(Language.ENGLISH, machine.uiState.value.userLanguage)
        assertEquals(Language.CHINESE, machine.uiState.value.localLanguage)

        // Blocked during TRANSLATING
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        runCurrent()
        assertEquals(SessionPhase.TRANSLATING, machine.uiState.value.phase)
        machine.onSwapLanguages()
        assertEquals(SessionPhase.TRANSLATING, machine.uiState.value.phase)
        assertEquals(Language.ENGLISH, machine.uiState.value.userLanguage)

        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(SessionPhase.SWITCHED, machine.uiState.value.phase)
        assertEquals("早上好", machine.uiState.value.translatedText)

        // Allowed in SWITCHED: swaps languages, clears translation, resets to IDLE, preloads new active language
        speech.preloadedLanguages.clear()
        machine.onSwapLanguages()
        advanceUntilIdle()

        val swapped = machine.uiState.value
        assertEquals(SessionPhase.IDLE, swapped.phase)
        assertEquals(Language.CHINESE, swapped.userLanguage)
        assertEquals(Language.ENGLISH, swapped.localLanguage)
        assertEquals("", swapped.partialTranscript)
        assertEquals("", swapped.sourceTranscript)
        assertEquals("", swapped.translatedText)
        assertNull(swapped.statusMessage)
        assertNull(swapped.errorMessage)
        assertEquals(listOf(swapped.languageFor(swapped.activePane)), speech.preloadedLanguages)
    }

    @Test
    fun emptySpeechRecovery_setsNoSpeechHintWithoutSwitchingPanes() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()

        // Blank speech from IDLE -> stays IDLE on USER pane
        speech.finalResult = "   "
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()

        val idleRecovery = machine.uiState.value
        assertEquals(SessionPhase.IDLE, idleRecovery.phase)
        assertEquals(SpeakerSide.USER, idleRecovery.activePane)
        assertNull(idleRecovery.activeSpeaker)
        assertEquals(LocalizedStrings.noSpeechHint(Language.ENGLISH), idleRecovery.statusMessage)
        assertTrue(mt.calls.isEmpty())

        // Valid turn puts us in SWITCHED on LOCAL pane
        speech.finalResult = "Water please"
        mt.nextResult = "请给我水"
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.SWITCHED, machine.uiState.value.phase)
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)

        // Blank speech from SWITCHED -> restores SWITCHED on LOCAL pane without losing translation
        speech.finalResult = ""
        machine.onPushToSpeakPressed(SpeakerSide.LOCAL)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.LOCAL)
        advanceUntilIdle()

        val switchedRecovery = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, switchedRecovery.phase)
        assertEquals(SpeakerSide.LOCAL, switchedRecovery.activePane)
        assertNull(switchedRecovery.activeSpeaker)
        assertEquals("请给我水", switchedRecovery.translatedText)
        assertEquals(LocalizedStrings.noSpeechHint(Language.CHINESE), switchedRecovery.statusMessage)
    }

    @Test
    fun translationFailure_setsErrorMessageAndRecoversToIdle() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        speech.finalResult = "Hello"
        mt.nextError = IllegalStateException("ONNX runtime failure")

        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onPushToSpeakReleased(SpeakerSide.USER)
        advanceUntilIdle()

        val failedState = machine.uiState.value
        assertEquals(SessionPhase.IDLE, failedState.phase)
        assertEquals(SpeakerSide.USER, failedState.activePane)
        assertNull(failedState.activeSpeaker)
        assertEquals("ONNX runtime failure", failedState.errorMessage)

        machine.onDismissError()
        assertNull(machine.uiState.value.errorMessage)
    }

    @Test
    fun permissionAndModelReadinessGating_preventsListeningUntilReadyAndGranted() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val speech = FakeSpeechRecognizerEngine()
        val machine = TranslatorStateMachine(
            speechEngine = speech,
            translationEngine = FakeTranslationEngine(),
            scope = this,
            ioDispatcher = dispatcher,
        )

        // Loading + no permission
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertTrue(speech.startedLanguages.isEmpty())

        // Ready + no permission
        machine.onModelStateChanged(ModelReadinessState.Ready)
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertTrue(speech.startedLanguages.isEmpty())

        // Loading + permission granted
        machine.onModelStateChanged(ModelReadinessState.Loading(0.5f, "Extracting"))
        machine.onMicPermissionResult(granted = true)
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertTrue(speech.startedLanguages.isEmpty())

        // Error + permission granted
        machine.onModelStateChanged(ModelReadinessState.Error("Corrupt asset"))
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertTrue(speech.startedLanguages.isEmpty())

        // Ready + permission granted -> succeeds
        machine.onModelStateChanged(ModelReadinessState.Ready)
        machine.onPushToSpeakPressed(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(listOf(Language.ENGLISH), speech.startedLanguages)
    }
}
