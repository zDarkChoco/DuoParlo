package com.duoparlo.state

import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ModelReadinessState
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechRecognizerEngine
import com.duoparlo.domain.TranslationDirection
import com.duoparlo.domain.TranslationEngine
import com.duoparlo.domain.TranslatorUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class TranslatorStateMachine(
    private val speechEngine: SpeechRecognizerEngine,
    private val translationEngine: TranslationEngine,
    private val scope: CoroutineScope,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
    private val stateLock = Any()
    private val _uiState = MutableStateFlow(TranslatorUiState())
    val uiState: StateFlow<TranslatorUiState> = _uiState.asStateFlow()

    private var activeSessionId: Long = 0L
    private var isFinalizing: Boolean = false
    private var preloadJob: Job? = null

    fun onModelStateChanged(state: ModelReadinessState) {
        synchronized(stateLock) {
            _uiState.value = _uiState.value.copy(modelState = state)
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

    fun onSwapLanguages() {
        val languageToPreload: Language
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase != SessionPhase.IDLE && current.phase != SessionPhase.SWITCHED) return
            if (isFinalizing) return

            val updated = current.copy(
                phase = SessionPhase.IDLE,
                userLanguage = current.localLanguage,
                localLanguage = current.userLanguage,
                activeSpeaker = null,
                partialTranscript = "",
                sourceTranscript = "",
                translatedText = "",
                statusMessage = null,
                errorMessage = null,
            )
            _uiState.value = updated
            languageToPreload = updated.languageFor(updated.activePane)
        }
        launchPreload(languageToPreload)
    }

    fun onPushToSpeakPressed(side: SpeakerSide) {
        val sessionId: Long
        val language: Language
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.modelState !is ModelReadinessState.Ready) return
            if (!current.hasMicPermission) return
            if (current.phase == SessionPhase.LISTENING || current.phase == SessionPhase.TRANSLATING) return
            if (isFinalizing) return

            sessionId = ++activeSessionId
            language = current.languageFor(side)
            _uiState.value = current.copy(
                phase = SessionPhase.LISTENING,
                activeSpeaker = side,
                partialTranscript = "",
                statusMessage = null,
                errorMessage = null,
            )
        }

        scope.launch(ioDispatcher) {
            try {
                speechEngine.startListening(language) { partial ->
                    synchronized(stateLock) {
                        val current = _uiState.value
                        if (activeSessionId == sessionId &&
                            !isFinalizing &&
                            current.phase == SessionPhase.LISTENING &&
                            current.activeSpeaker == side
                        ) {
                            _uiState.value = current.copy(partialTranscript = partial)
                        }
                    }
                }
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
                        val restingPhase = if (current.translatedText.isNotBlank()) {
                            SessionPhase.SWITCHED
                        } else {
                            SessionPhase.IDLE
                        }
                        _uiState.value = current.copy(
                            phase = restingPhase,
                            activeSpeaker = null,
                            partialTranscript = "",
                            errorMessage = e.message?.takeIf { it.isNotBlank() }
                                ?: "Failed to start speech recognition",
                        )
                    }
                }
            }
        }
    }

    fun onPushToSpeakReleased(side: SpeakerSide) {
        val sessionId: Long
        synchronized(stateLock) {
            val current = _uiState.value
            if (current.phase != SessionPhase.LISTENING || current.activeSpeaker != side) return
            if (isFinalizing) return
            isFinalizing = true
            sessionId = activeSessionId
        }

        scope.launch(ioDispatcher) {
            try {
                val transcript = speechEngine.stopAndFinalize().trim()
                if (transcript.isBlank()) {
                    synchronized(stateLock) {
                        if (activeSessionId == sessionId) {
                            val current = _uiState.value
                            val restingPhase = if (current.translatedText.isNotBlank()) {
                                SessionPhase.SWITCHED
                            } else {
                                SessionPhase.IDLE
                            }
                            _uiState.value = current.copy(
                                phase = restingPhase,
                                activeSpeaker = null,
                                partialTranscript = "",
                                statusMessage = LocalizedStrings.noSpeechHint(current.languageFor(side)),
                            )
                        }
                    }
                    return@launch
                }

                val sourceLang: Language
                val targetLang: Language
                synchronized(stateLock) {
                    if (activeSessionId != sessionId) return@launch
                    val current = _uiState.value
                    sourceLang = current.languageFor(side)
                    targetLang = current.languageFor(side.opposite())
                    _uiState.value = current.copy(
                        phase = SessionPhase.TRANSLATING,
                        sourceTranscript = transcript,
                        partialTranscript = "",
                        statusMessage = null,
                        errorMessage = null,
                    )
                }

                val direction = TranslationDirection.from(sourceLang, targetLang)
                val translated = translationEngine.translate(transcript, direction)

                var preloadLanguage: Language? = null
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        val current = _uiState.value
                        val nextPane = side.opposite()
                        preloadLanguage = current.languageFor(nextPane)
                        _uiState.value = current.copy(
                            phase = SessionPhase.SWITCHED,
                            activePane = nextPane,
                            activeSpeaker = null,
                            sourceTranscript = transcript,
                            translatedText = translated,
                            statusMessage = null,
                            errorMessage = null,
                        )
                    }
                }
                preloadLanguage?.let(::launchPreload)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(stateLock) {
                    if (activeSessionId == sessionId) {
                        val current = _uiState.value
                        _uiState.value = current.copy(
                            phase = SessionPhase.IDLE,
                            activeSpeaker = null,
                            partialTranscript = "",
                            sourceTranscript = "",
                            translatedText = "",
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

    private fun launchPreload(language: Language) {
        synchronized(stateLock) {
            preloadJob?.cancel()
            preloadJob = null
        }
        val job = scope.launch(ioDispatcher) {
            try {
                speechEngine.preloadLanguage(language)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Background preload is best-effort; active listening surfaces real errors.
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
}
