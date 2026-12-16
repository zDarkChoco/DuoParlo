package com.duoparlo.ml.stt

import android.util.Log
import com.duoparlo.audio.AudioRecordCaptureEngine
import com.duoparlo.domain.ExtractedModelPaths
import com.duoparlo.domain.Language
import com.duoparlo.domain.SpeechRecognizerEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import java.util.concurrent.atomic.AtomicBoolean

class VoskSpeechRecognizerEngine() : SpeechRecognizerEngine {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateMutex = Mutex()
    private val recognizerLock = Any()
    private val captureEngine = AudioRecordCaptureEngine()
    private val abortPendingStart = AtomicBoolean(false)

    private var extractedPaths: ExtractedModelPaths? = null
    private var loadedLanguage: Language? = null
    private var loadedModel: Model? = null

    private var activeRecognizer: Recognizer? = null
    private var activeLanguage: Language? = null
    private val committedSegments = mutableListOf<String>()
    private var lastEmittedPartial: String = ""

    @Volatile
    private var isClosed: Boolean = false

    override suspend fun initialize(paths: ExtractedModelPaths) {
        stateMutex.withLock {
            extractedPaths = paths
            withContext(Dispatchers.IO) {
                try {
                    LibVosk.setLogLevel(LogLevel.WARNINGS)
                } catch (_: Throwable) {
                }
            }
        }
    }

    override suspend fun preloadLanguage(language: Language) {
        if (isClosed) return
        stateMutex.withLock {
            if (isClosed) return@withLock
            withContext(Dispatchers.IO) {
                ensureModelLoadedLocked(language)
            }
        }
    }

    override suspend fun startListening(
        language: Language,
        onPartialResult: (String) -> Unit,
    ) {
        if (isClosed) return
        abortPendingStart.set(false)

        stateMutex.withLock {
            if (isClosed) return@withLock
            if (abortPendingStart.getAndSet(false)) {
                return@withLock
            }

            withContext(Dispatchers.IO) {
                stopAndReleaseActiveSessionLocked()

                if (abortPendingStart.getAndSet(false)) {
                    return@withContext
                }

                val model = ensureModelLoadedLocked(language)
                if (abortPendingStart.getAndSet(false)) {
                    return@withContext
                }

                val recognizer = Recognizer(model, SAMPLE_RATE_HZ)
                synchronized(recognizerLock) {
                    activeRecognizer = recognizer
                    activeLanguage = language
                    committedSegments.clear()
                    lastEmittedPartial = ""
                }

                val started = captureEngine.start(
                    scope = engineScope,
                    onAudioChunk = { buffer, count ->
                        val emitted = synchronized(recognizerLock) {
                            val currentRecognizer = activeRecognizer ?: return@synchronized null
                            val currentLang = activeLanguage ?: language
                            val endpointReached = currentRecognizer.acceptWaveForm(buffer, count)
                            val combinedRaw = if (endpointReached) {
                                val segment = VoskTranscriptParser.extractFinalText(currentRecognizer.result)
                                if (segment.isNotBlank()) {
                                    committedSegments.add(segment)
                                }
                                committedSegments.joinToString(" ")
                            } else {
                                val partial = VoskTranscriptParser.extractPartial(currentRecognizer.partialResult)
                                if (partial.isNotBlank()) {
                                    (committedSegments + partial).joinToString(" ")
                                } else {
                                    committedSegments.joinToString(" ")
                                }
                            }
                            val normalized = VoskTranscriptParser.normalizeTranscript(combinedRaw, currentLang)
                            if (normalized != lastEmittedPartial) {
                                lastEmittedPartial = normalized
                                normalized
                            } else {
                                null
                            }
                        }
                        if (emitted != null) {
                            onPartialResult(emitted)
                        }
                    },
                )

                if (!started) {
                    synchronized(recognizerLock) {
                        closeRecognizerSafely(activeRecognizer)
                        activeRecognizer = null
                        activeLanguage = null
                        committedSegments.clear()
                        lastEmittedPartial = ""
                    }
                    Log.w(TAG, "AudioRecordCaptureEngine failed to start")
                }
            }
        }
    }

    override suspend fun stopAndFinalize(): String {
        abortPendingStart.set(true)
        captureEngine.stop()

        return stateMutex.withLock {
            abortPendingStart.set(false)
            withContext(Dispatchers.IO) {
                captureEngine.stop()
                synchronized(recognizerLock) {
                    val recognizer = activeRecognizer ?: return@synchronized ""
                    val language = activeLanguage ?: Language.ENGLISH
                    try {
                        val tail = VoskTranscriptParser.extractFinalText(recognizer.finalResult)
                        val combinedRaw = if (tail.isNotBlank()) {
                            (committedSegments + tail).joinToString(" ")
                        } else {
                            committedSegments.joinToString(" ")
                        }
                        VoskTranscriptParser.normalizeTranscript(combinedRaw, language)
                    } finally {
                        closeRecognizerSafely(recognizer)
                        activeRecognizer = null
                        activeLanguage = null
                        committedSegments.clear()
                        lastEmittedPartial = ""
                    }
                }
            }
        }
    }

    override fun cancel() {
        abortPendingStart.set(true)
        captureEngine.cancel()
        synchronized(recognizerLock) {
            closeRecognizerSafely(activeRecognizer)
            activeRecognizer = null
            activeLanguage = null
            committedSegments.clear()
            lastEmittedPartial = ""
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        cancel()
        engineScope.cancel()
        if (stateMutex.tryLock()) {
            try {
                synchronized(recognizerLock) {
                    closeRecognizerSafely(activeRecognizer)
                    activeRecognizer = null
                    activeLanguage = null
                    committedSegments.clear()
                    lastEmittedPartial = ""
                    try {
                        loadedModel?.close()
                    } catch (_: Throwable) {
                    } finally {
                        loadedModel = null
                        loadedLanguage = null
                    }
                }
            } finally {
                stateMutex.unlock()
            }
        }
    }

    private suspend fun stopAndReleaseActiveSessionLocked() {
        captureEngine.stop()
        synchronized(recognizerLock) {
            closeRecognizerSafely(activeRecognizer)
            activeRecognizer = null
            activeLanguage = null
            committedSegments.clear()
            lastEmittedPartial = ""
        }
    }

    private fun ensureModelLoadedLocked(language: Language): Model {
        val existingModel = loadedModel
        if (loadedLanguage == language && existingModel != null) {
            return existingModel
        }

        val paths = extractedPaths
            ?: throw IllegalStateException("VoskSpeechRecognizerEngine has not been initialized")

        if (existingModel != null) {
            try {
                existingModel.close()
            } catch (_: Throwable) {
            }
            loadedModel = null
            loadedLanguage = null
        }

        val modelDir = when (language) {
            Language.ENGLISH -> paths.sttEnDir
            Language.CHINESE -> paths.sttZhDir
        }
        val newModel = Model(modelDir.absolutePath)
        if (isClosed) {
            try {
                newModel.close()
            } catch (_: Throwable) {
            }
            throw IllegalStateException("VoskSpeechRecognizerEngine closed during model load")
        }
        loadedModel = newModel
        loadedLanguage = language
        return newModel
    }

    private fun closeRecognizerSafely(recognizer: Recognizer?) {
        if (recognizer == null) return
        try {
            recognizer.close()
        } catch (_: Throwable) {
        }
    }

    companion object {
        private const val TAG = "VoskSpeechRecognizer"
        private const val SAMPLE_RATE_HZ = 16_000f
    }
}
