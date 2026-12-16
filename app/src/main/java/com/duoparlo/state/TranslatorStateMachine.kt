package com.duoparlo.state

import com.duoparlo.domain.ConversationTurn
import com.duoparlo.domain.DownloadState
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ModelDownloadRepository
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.SpeechRecognizerEngine
import com.duoparlo.domain.TranslationEngine
import com.duoparlo.domain.TranslationPair
import com.duoparlo.domain.TranslatorUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TranslatorStateMachine(
    private val modelRepository: ModelDownloadRepository,
    private val speechEngine: SpeechRecognizerEngine,
    private val translationEngine: TranslationEngine,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val observerScope: CoroutineScope = scope,
) {
    private val stateLock = Any()
    private val _uiState = MutableStateFlow(
        TranslatorUiState(
            speechDownloads = modelRepository.speechDownloads.value,
            languageDownloads = modelRepository.languageDownloads.value,
            totalStorageBytes = modelRepository.totalStorageBytes.value,
        )
    )
    val uiState: StateFlow<TranslatorUiState> = _uiState.asStateFlow()

    private var activeSessionId: Long = 0L
    private var nextTurnId: Long = 0L
    private var isFinalizing: Boolean = false
    private var preloadJob: Job? = null
    private var liveTranslateJob: Job? = null
    private var lastLiveSourceText: String = ""
    private var lastLiveTranslatedResult: String = ""
    private var lastLiveDirection: TranslationPair? = null

    init {
        observeDownloads()
    }

    private fun observeDownloads() {
        observerScope.launch {
            modelRepository.speechDownloads.collect { map ->
                synchronized(stateLock) {
                    val current = _uiState.value
                    val updatedPreferred =
                        if (map[current.selectedSpeechEngine] is DownloadState.Downloaded) {
                            current.selectedSpeechEngine
                        } else {
                            SpeechEngineType.entries.firstOrNull { map[it] is DownloadState.Downloaded }
                                ?: current.selectedSpeechEngine
                        }
                    _uiState.value = current.copy(
                        speechDownloads = map,
                        selectedSpeechEngine = updatedPreferred,
                    )
                }
            }
        }
        observerScope.launch {
            modelRepository.languageDownloads.collect { map ->
                synchronized(stateLock) {
                    val current = _uiState.value
                    var nextUserLang = current.userLanguage
                    var nextLocalLang = current.localLanguage
                    val currentNonEn = current.activeNonEnglishLanguage
                    if (map[currentNonEn] !is DownloadState.Downloaded) {
                        val firstDownloaded = Language.downloadableLocalLanguages.firstOrNull {
                            map[it] is DownloadState.Downloaded
                        }
                        if (firstDownloaded != null) {
                            if (current.userLanguage == Language.ENGLISH) {
                                nextLocalLang = firstDownloaded
                            } else {
                                nextUserLang = firstDownloaded
                            }
                        }
                    }
                    _uiState.value = current.copy(
                        languageDownloads = map,
                        userLanguage = nextUserLang,
                        localLanguage = nextLocalLang,
                    )
                }
            }
        }
        observerScope.launch {
            modelRepository.totalStorageBytes.collect { bytes ->
                synchronized(stateLock) {
                    _uiState.value = _uiState.value.copy(totalStorageBytes = bytes)
                }
            }
        }
    }

    fun onMicPermissionResult(granted: Boolean, permanentlyDenied: Boolean = false) {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(
                hasMicPermission = granted,
                permissionPermanentlyDenied = if (granted) false else permanentlyDenied,
            )
        }
    }

    fun onOpenLanguageManager() {
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            _uiState.value = current.copy(showLanguageManager = true)
        }
    }

    fun onDismissLanguageManager() {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(showLanguageManager = false)
        }
    }

    fun onSelectSpeechEngine(engine: SpeechEngineType) {
        val shouldPreload: Pair<SpeechEngineType, Language>?
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            if (current.speechDownloads[engine] !is DownloadState.Downloaded) return
            _uiState.value = current.copy(selectedSpeechEngine = engine)
            shouldPreload = engine to current.languageFor(current.activePane)
        }
        shouldPreload?.let { (eng, lang) -> launchPreload(eng, lang) }
    }

    fun onSelectLanguagePair(nonEnglishLanguage: Language) {
        if (nonEnglishLanguage == Language.ENGLISH) return
        val preloadRequest: Pair<SpeechEngineType, Language>?
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            if (isFinalizing) return

            val userSpeaksEnglish = current.userLanguage == Language.ENGLISH
            val newUserLang = if (userSpeaksEnglish) Language.ENGLISH else nonEnglishLanguage
            val newLocalLang = if (userSpeaksEnglish) nonEnglishLanguage else Language.ENGLISH
            val pairChanged = newUserLang != current.userLanguage || newLocalLang != current.localLanguage

            val updated = current.copy(
                phase = if (pairChanged) SessionPhase.IDLE else current.phase,
                activePane = if (pairChanged) SpeakerSide.USER else current.activePane,
                userLanguage = newUserLang,
                localLanguage = newLocalLang,
                history = if (pairChanged) emptyList() else current.history,
                partialTranscript = "",
                liveTranslatedText = "",
                isLiveTranslating = false,
                statusMessage = null,
                errorMessage = null,
            )
            _uiState.value = updated
            val activeLang = updated.languageFor(updated.activePane)
            val resolvedEngine = updated.resolvedSpeechEngineFor(activeLang)
            preloadRequest = resolvedEngine?.let { it to activeLang }
        }
        preloadRequest?.let { (engine, lang) -> launchPreload(engine, lang) }
    }

    fun onSwapLanguages() {
        val preloadRequest: Pair<SpeechEngineType, Language>?
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase != SessionPhase.IDLE && current.phase != SessionPhase.SWITCHED) return
            if (isFinalizing) return

            val updated = current.copy(
                phase = if (current.history.isNotEmpty()) SessionPhase.SWITCHED else SessionPhase.IDLE,
                userLanguage = current.localLanguage,
                localLanguage = current.userLanguage,
                activeSpeaker = null,
                isHandsFreeLocked = false,
                audioLevel = 0f,
                partialTranscript = "",
                liveTranslatedText = "",
                isLiveTranslating = false,
                statusMessage = null,
                errorMessage = null,
            )
            _uiState.value = updated
            val activeLang = updated.languageFor(updated.activePane)
            val resolvedEngine = updated.resolvedSpeechEngineFor(activeLang)
            preloadRequest = resolvedEngine?.let { it to activeLang }
        }
        preloadRequest?.let { (engine, lang) -> launchPreload(engine, lang) }
    }

    fun onClearHistory() {
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            _uiState.value = current.copy(
                phase = SessionPhase.IDLE,
                activePane = SpeakerSide.USER,
                history = emptyList(),
                partialTranscript = "",
                liveTranslatedText = "",
                statusMessage = null,
                errorMessage = null,
            )
        }
    }

    fun onStartListening(side: SpeakerSide) {
        val sessionId: Long
        val sourceLang: Language
        val targetLang: Language
        val engineType: SpeechEngineType
        val modelDir = synchronized(stateLock) {
            val current = _uiState.value
            if (!current.hasMicPermission) return
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            if (isFinalizing) return

            if (!current.isActivePairReady()) {
                _uiState.value = current.copy(showLanguageManager = true)
                return
            }

            sourceLang = current.languageFor(side)
            targetLang = current.languageFor(side.opposite())
            val resolvedEngine = current.resolvedSpeechEngineFor(sourceLang) ?: run {
                _uiState.value = current.copy(showLanguageManager = true)
                return
            }
            val speechPaths = modelRepository.getSpeechModelPaths(resolvedEngine) ?: run {
                _uiState.value = current.copy(showLanguageManager = true)
                return
            }
            engineType = resolvedEngine
            sessionId = ++activeSessionId
            lastLiveSourceText = ""
            lastLiveTranslatedResult = ""
            lastLiveDirection = null

            // Switch active pane to the speaking side immediately so:
            // - User speaking switches back to 3/4 User (showing live realtime translation + history)
            // - Local speaking switches to 3/4 Local (showing live local speech recognition facing Local)
            _uiState.value = current.copy(
                phase = SessionPhase.LISTENING,
                activePane = side,
                activeSpeaker = side,
                isHandsFreeLocked = false,
                audioLevel = 0f,
                partialTranscript = "",
                liveTranslatedText = "",
                isLiveTranslating = false,
                statusMessage = null,
                errorMessage = null,
            )
            speechPaths.directory
        }

        scope.launch(ioDispatcher) {
            try {
                speechEngine.startListening(
                    engineType = engineType,
                    modelDir = modelDir,
                    language = sourceLang,
                    onPartialResult = { partial ->
                        val accepted = synchronized(stateLock) {
                            val current = _uiState.value
                            if (activeSessionId == sessionId &&
                                !isFinalizing &&
                                current.phase == SessionPhase.LISTENING &&
                                current.activeSpeaker == side
                            ) {
                                _uiState.value = current.copy(partialTranscript = partial)
                                true
                            } else {
                                false
                            }
                        }
                        if (accepted && partial.isNotBlank()) {
                            scheduleLiveTranslation(
                                sessionId = sessionId,
                                side = side,
                                text = partial,
                                pair = TranslationPair(sourceLang, targetLang),
                            )
                        }
                    },
                    onAudioLevel = { level ->
                        synchronized(stateLock) {
                            val current = _uiState.value
                            if (activeSessionId == sessionId &&
                                !isFinalizing &&
                                current.phase == SessionPhase.LISTENING &&
                                current.activeSpeaker == side
                            ) {
                                _uiState.value = current.copy(audioLevel = level)
                            }
                        }
                    },
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(stateLock) {
                    val current = _uiState.value
                    if (activeSessionId == sessionId &&
                        !isFinalizing &&
                        current.phase == SessionPhase.LISTENING &&
                        current.activeSpeaker == side
                    ) {
                        val restingPhase = if (current.history.isNotEmpty()) {
                            SessionPhase.SWITCHED
                        } else {
                            SessionPhase.IDLE
                        }
                        _uiState.value = current.copy(
                            phase = restingPhase,
                            activeSpeaker = null,
                            isHandsFreeLocked = false,
                            audioLevel = 0f,
                            partialTranscript = "",
                            liveTranslatedText = "",
                            isLiveTranslating = false,
                            errorMessage = e.message?.takeIf { it.isNotBlank() }
                                ?: "Failed to start speech recognition",
                        )
                    }
                }
            }
        }
    }

    fun onLockHandsFree(side: SpeakerSide) {
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase == SessionPhase.LISTENING &&
                current.activeSpeaker == side &&
                !isFinalizing
            ) {
                _uiState.value = current.copy(isHandsFreeLocked = true)
            }
        }
    }

    fun onStopListening(side: SpeakerSide) {
        val sessionId: Long
        val sourceLang: Language
        val targetLang: Language
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase != SessionPhase.LISTENING || current.activeSpeaker != side) return
            if (isFinalizing) return
            isFinalizing = true
            sessionId = activeSessionId
            sourceLang = current.languageFor(side)
            targetLang = current.languageFor(side.opposite())
            liveTranslateJob?.cancel()
            liveTranslateJob = null
            // Immediately enter TRANSLATING so the user sees instant progress feedback
            // while final STT decoding and neural translation finish.
            _uiState.value = current.copy(
                phase = SessionPhase.TRANSLATING,
                isHandsFreeLocked = false,
                audioLevel = 0f,
                isLiveTranslating = false,
                statusMessage = null,
                errorMessage = null,
            )
        }

        scope.launch(ioDispatcher) {
            try {
                val transcript = kotlinx.coroutines.withTimeout(FINALIZE_TIMEOUT_MS) {
                    speechEngine.stopAndFinalize().trim()
                }
                if (transcript.isBlank()) {
                    synchronized(stateLock) {
                        if (activeSessionId == sessionId) {
                            val current = _uiState.value
                            val restingPhase = if (current.history.isNotEmpty()) {
                                SessionPhase.SWITCHED
                            } else {
                                SessionPhase.IDLE
                            }
                            _uiState.value = current.copy(
                                phase = restingPhase,
                                activeSpeaker = null,
                                isHandsFreeLocked = false,
                                audioLevel = 0f,
                                partialTranscript = "",
                                liveTranslatedText = "",
                                isLiveTranslating = false,
                                statusMessage = LocalizedStrings.noSpeechHint(sourceLang),
                            )
                        }
                    }
                    return@launch
                }

                val pair = TranslationPair(sourceLang, targetLang)
                val cachedLiveTranslation: String?
                synchronized(stateLock) {
                    if (activeSessionId != sessionId) return@launch
                    val current = _uiState.value
                    cachedLiveTranslation = if (
                        lastLiveSourceText == transcript &&
                        lastLiveDirection == pair &&
                        lastLiveTranslatedResult.isNotBlank()
                    ) {
                        lastLiveTranslatedResult
                    } else {
                        null
                    }
                    _uiState.value = current.copy(
                        phase = SessionPhase.TRANSLATING,
                        partialTranscript = transcript,
                        isLiveTranslating = false,
                        statusMessage = null,
                        errorMessage = null,
                    )
                }

                val translated = cachedLiveTranslation ?: run {
                    val mtDir = modelRepository.getTranslationModelDir(pair)
                        ?: throw IllegalStateException(
                            "Translation pack for ${pair.nonEnglishLanguage.englishName} is not downloaded"
                        )
                    kotlinx.coroutines.withTimeout(TRANSLATE_TIMEOUT_MS) {
                        translationEngine.translate(transcript, pair, mtDir)
                    }
                }

                var preloadRequest: Pair<SpeechEngineType, Language>? = null
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        val current = _uiState.value
                        val nextPane = side.opposite()
                        val newTurn = ConversationTurn(
                            id = ++nextTurnId,
                            speakerSide = side,
                            sourceLanguage = sourceLang,
                            targetLanguage = targetLang,
                            sourceText = transcript,
                            translatedText = translated,
                        )
                        val updatedHistory = (current.history + newTurn).takeLast(MAX_HISTORY_ITEMS)
                        val updated = current.copy(
                            phase = SessionPhase.SWITCHED,
                            activePane = nextPane,
                            activeSpeaker = null,
                            isHandsFreeLocked = false,
                            audioLevel = 0f,
                            partialTranscript = "",
                            liveTranslatedText = "",
                            isLiveTranslating = false,
                            history = updatedHistory,
                            statusMessage = null,
                            errorMessage = null,
                        )
                        _uiState.value = updated
                        val nextLang = updated.languageFor(nextPane)
                        val nextEngine = updated.resolvedSpeechEngineFor(nextLang)
                        preloadRequest = nextEngine?.let { it to nextLang }
                    }
                }
                preloadRequest?.let { (engine, lang) -> launchPreload(engine, lang) }
            } catch (e: CancellationException) {
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        val current = _uiState.value
                        val restingPhase = if (current.history.isNotEmpty()) {
                            SessionPhase.SWITCHED
                        } else {
                            SessionPhase.IDLE
                        }
                        _uiState.value = current.copy(
                            phase = restingPhase,
                            activeSpeaker = null,
                            isHandsFreeLocked = false,
                            audioLevel = 0f,
                            partialTranscript = "",
                            liveTranslatedText = "",
                            isLiveTranslating = false,
                        )
                    }
                }
                throw e
            } catch (e: Exception) {
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        val current = _uiState.value
                        val restingPhase = if (current.history.isNotEmpty()) {
                            SessionPhase.SWITCHED
                        } else {
                            SessionPhase.IDLE
                        }
                        _uiState.value = current.copy(
                            phase = restingPhase,
                            activeSpeaker = null,
                            isHandsFreeLocked = false,
                            audioLevel = 0f,
                            partialTranscript = "",
                            liveTranslatedText = "",
                            isLiveTranslating = false,
                            errorMessage = e.message?.takeIf { it.isNotBlank() }
                                ?: "Translation failed",
                        )
                    }
                }
            } finally {
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        isFinalizing = false
                    }
                }
            }
        }
    }

    fun onDismissError() {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(errorMessage = null)
        }
    }

    fun onDownloadSpeechEngine(engine: SpeechEngineType) {
        scope.launch(ioDispatcher) {
            modelRepository.downloadSpeechEngine(engine)
        }
    }

    fun onCancelSpeechDownload(engine: SpeechEngineType) {
        modelRepository.cancelSpeechDownload(engine)
    }

    fun onDeleteSpeechEngine(engine: SpeechEngineType) {
        scope.launch(ioDispatcher) {
            modelRepository.deleteSpeechEngine(engine)
        }
    }

    fun onDownloadLanguagePack(language: Language) {
        scope.launch(ioDispatcher) {
            modelRepository.downloadLanguagePack(language)
        }
    }

    fun onCancelLanguageDownload(language: Language) {
        modelRepository.cancelLanguageDownload(language)
    }

    fun onDeleteLanguagePack(language: Language) {
        scope.launch(ioDispatcher) {
            modelRepository.deleteLanguagePack(language)
        }
    }

    private fun scheduleLiveTranslation(
        sessionId: Long,
        side: SpeakerSide,
        text: String,
        pair: TranslationPair,
    ) {
        val mtDir = modelRepository.getTranslationModelDir(pair) ?: return
        synchronized(stateLock) {
            if (activeSessionId != sessionId || isFinalizing) return
            liveTranslateJob?.cancel()
            liveTranslateJob = scope.launch(ioDispatcher) {
                delay(LIVE_TRANSLATE_DEBOUNCE_MS)
                val stillActive = synchronized(stateLock) {
                    val c = _uiState.value
                    activeSessionId == sessionId &&
                        !isFinalizing &&
                        c.phase == SessionPhase.LISTENING &&
                        c.activeSpeaker == side
                }
                if (!stillActive) return@launch

                synchronized(stateLock) {
                    if (activeSessionId == sessionId && !isFinalizing) {
                        _uiState.value = _uiState.value.copy(isLiveTranslating = true)
                    }
                }

                try {
                    val liveResult = translationEngine.translate(text, pair, mtDir)
                    synchronized(stateLock) {
                        val c = _uiState.value
                        if (activeSessionId == sessionId &&
                            !isFinalizing &&
                            c.phase == SessionPhase.LISTENING &&
                            c.activeSpeaker == side
                        ) {
                            lastLiveSourceText = text
                            lastLiveTranslatedResult = liveResult
                            lastLiveDirection = pair
                            _uiState.value = c.copy(
                                liveTranslatedText = liveResult,
                                isLiveTranslating = false,
                            )
                        }
                    }
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Throwable) {
                    synchronized(stateLock) {
                        if (activeSessionId == sessionId) {
                            _uiState.value = _uiState.value.copy(isLiveTranslating = false)
                        }
                    }
                }
            }
        }
    }

    private fun launchPreload(engineType: SpeechEngineType, language: Language) {
        val paths = modelRepository.getSpeechModelPaths(engineType) ?: return
        synchronized(stateLock) {
            preloadJob?.cancel()
            preloadJob = null
        }
        val job = scope.launch(ioDispatcher) {
            try {
                speechEngine.preload(engineType, paths.directory, language)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Best-effort preload; real errors surface when listening begins.
            }
        }
        synchronized(stateLock) {
            if (preloadJob == null) {
                preloadJob = job
            } else {
                job.cancel()
            }
        }
    }

    companion object {
        private const val LIVE_TRANSLATE_DEBOUNCE_MS = 180L
        private const val MAX_HISTORY_ITEMS = 40
        private const val FINALIZE_TIMEOUT_MS = 25_000L
        private const val TRANSLATE_TIMEOUT_MS = 25_000L
    }
}
