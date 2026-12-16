package com.duoparlo.state

import com.duoparlo.domain.DownloadState
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ModelDownloadRepository
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.SpeechModelPaths
import com.duoparlo.domain.SpeechRecognizerEngine
import com.duoparlo.domain.TranslationEngine
import com.duoparlo.domain.TranslationPair
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class TranslatorStateMachineTest {

    private class FakeModelDownloadRepository(
        initialSpeech: Map<SpeechEngineType, DownloadState> = mapOf(
            SpeechEngineType.WHISPER_BASE to DownloadState.Downloaded,
            SpeechEngineType.SENSE_VOICE to DownloadState.NotDownloaded,
            SpeechEngineType.WHISPER_TINY to DownloadState.NotDownloaded,
        ),
        initialLanguages: Map<Language, DownloadState> = Language.downloadableLocalLanguages.associateWith {
            if (it == Language.CHINESE) DownloadState.Downloaded else DownloadState.NotDownloaded
        },
    ) : ModelDownloadRepository {
        private val _speech = MutableStateFlow(initialSpeech)
        override val speechDownloads: StateFlow<Map<SpeechEngineType, DownloadState>> = _speech

        private val _langs = MutableStateFlow(initialLanguages)
        override val languageDownloads: StateFlow<Map<Language, DownloadState>> = _langs

        private val _storage = MutableStateFlow(370L * 1024L * 1024L)
        override val totalStorageBytes: StateFlow<Long> = _storage

        override fun refreshInstalledStates() = Unit

        override fun getSpeechModelPaths(engine: SpeechEngineType): SpeechModelPaths? =
            if (_speech.value[engine] is DownloadState.Downloaded) {
                SpeechModelPaths(engine, File("/tmp/fake-stt/${engine.id}"))
            } else {
                null
            }

        override fun getTranslationModelDir(pair: TranslationPair): File? =
            if (_langs.value[pair.nonEnglishLanguage] is DownloadState.Downloaded) {
                File("/tmp/fake-mt/${pair.dirName}")
            } else {
                null
            }

        override suspend fun downloadSpeechEngine(engine: SpeechEngineType) {
            _speech.value = _speech.value + (engine to DownloadState.Downloaded)
        }

        override fun cancelSpeechDownload(engine: SpeechEngineType) = Unit

        override suspend fun deleteSpeechEngine(engine: SpeechEngineType) {
            _speech.value = _speech.value + (engine to DownloadState.NotDownloaded)
        }

        override suspend fun downloadLanguagePack(language: Language) {
            _langs.value = _langs.value + (language to DownloadState.Downloaded)
        }

        override fun cancelLanguageDownload(language: Language) = Unit

        override suspend fun deleteLanguagePack(language: Language) {
            _langs.value = _langs.value + (language to DownloadState.NotDownloaded)
        }
    }

    private class FakeSpeechRecognizerEngine : SpeechRecognizerEngine {
        val preloaded = mutableListOf<Pair<SpeechEngineType, Language>>()
        val started = mutableListOf<Pair<SpeechEngineType, Language>>()
        var partialToEmit: String? = null
        var audioLevelToEmit: Float? = null
        var finalResult: String = ""
        var lastPartialCallback: ((String) -> Unit)? = null

        override suspend fun preload(engineType: SpeechEngineType, modelDir: File, language: Language) {
            preloaded += engineType to language
        }

        override suspend fun startListening(
            engineType: SpeechEngineType,
            modelDir: File,
            language: Language,
            onPartialResult: (String) -> Unit,
            onAudioLevel: (Float) -> Unit,
        ) {
            started += engineType to language
            lastPartialCallback = onPartialResult
            audioLevelToEmit?.let(onAudioLevel)
            partialToEmit?.let(onPartialResult)
        }

        override suspend fun stopAndFinalize(): String = finalResult
        override fun cancel() = Unit
        override fun close() = Unit
    }

    private class FakeTranslationEngine : TranslationEngine {
        val calls = mutableListOf<Pair<String, TranslationPair>>()
        var nextResult: String = ""
        var resultsByInput: MutableMap<String, String> = mutableMapOf()
        var nextError: Throwable? = null
        var translateGate: CompletableDeferred<Unit>? = null

        override suspend fun translate(text: String, pair: TranslationPair, modelDir: File): String {
            calls += text to pair
            translateGate?.await()
            nextError?.let { throw it }
            return resultsByInput[text] ?: nextResult
        }

        override fun close() = Unit
    }

    private fun TestScope.createReadyStateMachine(
        repo: FakeModelDownloadRepository = FakeModelDownloadRepository(),
        speech: FakeSpeechRecognizerEngine = FakeSpeechRecognizerEngine(),
        mt: FakeTranslationEngine = FakeTranslationEngine(),
    ): Triple<TranslatorStateMachine, FakeSpeechRecognizerEngine, FakeTranslationEngine> {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val machine = TranslatorStateMachine(
            modelRepository = repo,
            speechEngine = speech,
            translationEngine = mt,
            scope = this,
            ioDispatcher = dispatcher,
            observerScope = backgroundScope,
        )
        machine.onMicPermissionResult(granted = true)
        advanceUntilIdle()
        return Triple(machine, speech, mt)
    }

    @Test
    fun missingModels_opensLanguageManagerInsteadOfListening() = runTest {
        val emptyRepo = FakeModelDownloadRepository(
            initialSpeech = SpeechEngineType.entries.associateWith { DownloadState.NotDownloaded },
            initialLanguages = Language.downloadableLocalLanguages.associateWith { DownloadState.NotDownloaded },
        )
        val speech = FakeSpeechRecognizerEngine()
        val machine = TranslatorStateMachine(
            modelRepository = emptyRepo,
            speechEngine = speech,
            translationEngine = FakeTranslationEngine(),
            scope = this,
            ioDispatcher = StandardTestDispatcher(testScheduler),
            observerScope = backgroundScope,
        )
        machine.onMicPermissionResult(granted = true)
        advanceUntilIdle()

        assertFalse(machine.uiState.value.isActivePairReady())
        machine.onStartListening(SpeakerSide.USER)
        advanceUntilIdle()

        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertTrue(machine.uiState.value.showLanguageManager)
        assertTrue(speech.started.isEmpty())
    }

    @Test
    fun userSpeaks_showsRealtimeTranslationOnUserSideThenSwitchesToLocal() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        speech.partialToEmit = "Hello how are you"
        speech.audioLevelToEmit = 0.65f
        speech.finalResult = "Hello how are you today"
        mt.resultsByInput["Hello how are you"] = "你好吗"
        mt.resultsByInput["Hello how are you today"] = "你今天好吗"

        machine.onStartListening(SpeakerSide.USER)
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activeSpeaker)

        // Advance past live-translation debounce (180ms)
        advanceTimeBy(300)
        runCurrent()

        assertEquals("Hello how are you", machine.uiState.value.partialTranscript)
        assertEquals("你好吗", machine.uiState.value.liveTranslatedText)
        assertEquals(0.65f, machine.uiState.value.audioLevel, 0.01f)

        // Finish speaking -> switches to LOCAL 3/4 with turn added to history
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()

        val state = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, state.phase)
        assertEquals(SpeakerSide.LOCAL, state.activePane)
        assertEquals(0.75f, state.paneLayoutSpec().localWeight, 0.001f)
        assertEquals(1, state.history.size)
        assertEquals("Hello how are you today", state.history.first().sourceText)
        assertEquals("你今天好吗", state.history.first().translatedText)
    }

    @Test
    fun userTalksAgainAfterSwitchingToLocal_swapsBackToUserAndKeepsBothPreviousAndNewTranslations() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()

        // First User turn -> switches to LOCAL
        speech.finalResult = "Hello"
        mt.nextResult = "你好"
        machine.onStartListening(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)
        assertEquals(1, machine.uiState.value.history.size)

        // User wants to talk more -> pressing User Speak immediately switches back to USER 3/4
        speech.partialToEmit = "Where is the exit"
        speech.finalResult = "Where is the exit"
        mt.resultsByInput["Where is the exit"] = "出口在哪里"
        machine.onStartListening(SpeakerSide.USER)

        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)
        assertEquals(0.75f, machine.uiState.value.paneLayoutSpec().userWeight, 0.001f)

        advanceTimeBy(300)
        runCurrent()
        assertEquals("出口在哪里", machine.uiState.value.liveTranslatedText)

        // Release -> switches to LOCAL 3/4 showing BOTH previous ("你好") and new ("出口在哪里") translations
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()

        val state = machine.uiState.value
        assertEquals(SpeakerSide.LOCAL, state.activePane)
        assertEquals(2, state.history.size)
        assertEquals("你好", state.history[0].translatedText)
        assertEquals("出口在哪里", state.history[1].translatedText)
    }

    @Test
    fun localSpeakButton_immediatelySwitchesToLocalPaneShowsRealtimeListeningThenSwitchesToUser() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)

        // User taps/holds Local Speak button on User side -> screen immediately switches to LOCAL 3/4
        speech.partialToEmit = "请问洗手间在哪里"
        speech.finalResult = "请问洗手间在哪里"
        mt.resultsByInput["请问洗手间在哪里"] = "Where is the restroom?"

        machine.onStartListening(SpeakerSide.LOCAL)
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activePane)
        assertEquals(SpeakerSide.LOCAL, machine.uiState.value.activeSpeaker)
        assertEquals(0.75f, machine.uiState.value.paneLayoutSpec().localWeight, 0.001f)

        advanceTimeBy(300)
        runCurrent()
        assertEquals("请问洗手间在哪里", machine.uiState.value.partialTranscript)
        assertEquals("Where is the restroom?", machine.uiState.value.liveTranslatedText)

        machine.onStopListening(SpeakerSide.LOCAL)
        // Must immediately show TRANSLATING so UI never looks stuck while Whisper/SenseVoice finalizes
        assertEquals(SessionPhase.TRANSLATING, machine.uiState.value.phase)
        advanceUntilIdle()

        val state = machine.uiState.value
        assertEquals(SessionPhase.SWITCHED, state.phase)
        assertEquals(SpeakerSide.USER, state.activePane)
        assertEquals(0.75f, state.paneLayoutSpec().userWeight, 0.001f)
        assertEquals(1, state.history.size)
        assertEquals(SpeakerSide.LOCAL, state.history.first().speakerSide)
        assertEquals("Where is the restroom?", state.history.first().translatedText)
    }

    @Test
    fun handsFreeLock_keepsListeningUntilSecondStop() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        speech.finalResult = "Thank you very much"
        mt.nextResult = "非常感谢"

        machine.onStartListening(SpeakerSide.USER)
        runCurrent()
        assertFalse(machine.uiState.value.isHandsFreeLocked)

        machine.onLockHandsFree(SpeakerSide.USER)
        assertTrue(machine.uiState.value.isHandsFreeLocked)
        assertEquals(SessionPhase.LISTENING, machine.uiState.value.phase)

        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()

        assertFalse(machine.uiState.value.isHandsFreeLocked)
        assertEquals(SessionPhase.SWITCHED, machine.uiState.value.phase)
        assertEquals("非常感谢", machine.uiState.value.history.last().translatedText)
    }

    @Test
    fun emptySpeechAndTranslationErrorRecoverCleanly() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()

        // Blank speech
        speech.finalResult = "   "
        machine.onStartListening(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()

        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertEquals(LocalizedStrings.noSpeechHint(Language.ENGLISH), machine.uiState.value.statusMessage)
        assertTrue(machine.uiState.value.history.isEmpty())

        // Translation error
        speech.finalResult = "Hello"
        mt.nextError = IllegalStateException("Model error")
        machine.onStartListening(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()

        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertEquals("Model error", machine.uiState.value.errorMessage)
        machine.onDismissError()
        assertNull(machine.uiState.value.errorMessage)
    }

    @Test
    fun selectLanguagePairAndClearHistoryWorkCleanly() = runTest {
        val (machine, speech, mt) = createReadyStateMachine()
        speech.finalResult = "Good morning"
        mt.nextResult = "早上好"
        machine.onStartListening(SpeakerSide.USER)
        advanceUntilIdle()
        machine.onStopListening(SpeakerSide.USER)
        advanceUntilIdle()
        assertEquals(1, machine.uiState.value.history.size)

        machine.onClearHistory()
        assertTrue(machine.uiState.value.history.isEmpty())
        assertEquals(SessionPhase.IDLE, machine.uiState.value.phase)
        assertEquals(SpeakerSide.USER, machine.uiState.value.activePane)

        machine.onSelectLanguagePair(Language.JAPANESE)
        advanceUntilIdle()
        assertEquals(Language.ENGLISH, machine.uiState.value.userLanguage)
        assertEquals(Language.JAPANESE, machine.uiState.value.localLanguage)
    }
}
