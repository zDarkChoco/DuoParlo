package com.duoparlo.ml.stt

import android.util.Log
import com.duoparlo.audio.AudioPreprocessor
import com.duoparlo.audio.AudioRecordCaptureEngine
import com.duoparlo.domain.Language
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.SpeechRecognizerEngine
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class SherpaOnnxSpeechRecognizerEngine : SpeechRecognizerEngine {

    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val captureMutex = Mutex()
    private val recognizerMutex = Mutex()
    private val captureEngine = AudioRecordCaptureEngine()
    private val isStopping = AtomicBoolean(false)

    private val audioLock = Any()
    private var pcmSamples = FloatArray(INITIAL_BUFFER_CAPACITY)
    private var pcmCount = 0

    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: RecognizerKey? = null

    @Volatile
    private var activeEngineType: SpeechEngineType? = null

    @Volatile
    private var activeModelDir: File? = null

    @Volatile
    private var activeLanguage: Language? = null

    private var partialLoopJob: Job? = null

    @Volatile
    private var lastPartialText: String = ""

    @Volatile
    private var lastDecodedSampleCount: Int = 0

    @Volatile
    private var isClosed: Boolean = false

    override suspend fun preload(
        engineType: SpeechEngineType,
        modelDir: File,
        language: Language,
    ) {
        if (isClosed) return
        withContext(Dispatchers.IO) {
            recognizerMutex.withLock {
                if (isClosed) return@withLock
                ensureRecognizerLoadedLocked(engineType, modelDir, language)
            }
        }
    }

    override suspend fun startListening(
        engineType: SpeechEngineType,
        modelDir: File,
        language: Language,
        onPartialResult: (String) -> Unit,
        onAudioLevel: (Float) -> Unit,
    ) {
        if (isClosed) return
        isStopping.set(false)

        captureMutex.withLock {
            if (isClosed || isStopping.get()) return@withLock

            withContext(Dispatchers.IO) {
                stopCaptureAndPartialLoopLocked()
                if (isClosed || isStopping.get()) return@withContext

                resetAudioBuffer()
                activeEngineType = engineType
                activeModelDir = modelDir
                activeLanguage = language
                lastPartialText = ""
                lastDecodedSampleCount = 0

                // Start microphone capture IMMEDIATELY before waiting on model load/switch
                // so the first words are never dropped!
                val started = captureEngine.start(
                    scope = engineScope,
                    onAudioChunk = { shorts, count, level ->
                        appendSamples(shorts, count)
                        onAudioLevel(level)
                    },
                )
                if (!started) {
                    activeEngineType = null
                    activeModelDir = null
                    activeLanguage = null
                    throw IllegalStateException("Could not start microphone capture")
                }

                val pollIntervalMs = when (engineType) {
                    SpeechEngineType.SENSE_VOICE -> SENSE_VOICE_PARTIAL_INTERVAL_MS
                    SpeechEngineType.WHISPER_TINY -> WHISPER_TINY_PARTIAL_INTERVAL_MS
                    SpeechEngineType.WHISPER_BASE -> WHISPER_BASE_PARTIAL_INTERVAL_MS
                }

                partialLoopJob = engineScope.launch {
                    // Ensure recognizer is loaded/configured for the target language in the background
                    // while AudioRecord is already capturing audio!
                    try {
                        recognizerMutex.withLock {
                            if (!isClosed) {
                                ensureRecognizerLoadedLocked(engineType, modelDir, language)
                            }
                        }
                    } catch (ce: CancellationException) {
                        throw ce
                    } catch (t: Throwable) {
                        Log.w(TAG, "Recognizer load in partial loop failed: ${t.message}")
                        return@launch
                    }

                    while (isActive && captureEngine.isCapturing() && !isStopping.get() && !isClosed) {
                        delay(pollIntervalMs)
                        if (!captureEngine.isCapturing() || isStopping.get() || isClosed) break

                        val snapshot = snapshotSamplesIfNew(
                            lastCount = lastDecodedSampleCount,
                            minDeltaSamples = MIN_PARTIAL_DELTA_SAMPLES,
                        ) ?: continue

                        if (!AudioPreprocessor.hasSpeechEnergy(snapshot.samples)) continue
                        if (isStopping.get() || isClosed) break

                        val decoded = try {
                            decodeSamples(snapshot.samples, language)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            Log.w(TAG, "Incremental decode skipped: ${t.message}")
                            ""
                        }

                        lastDecodedSampleCount = snapshot.totalCount
                        if (decoded.isNotBlank() && decoded != lastPartialText) {
                            lastPartialText = decoded
                            if (!isStopping.get()) {
                                onPartialResult(decoded)
                            }
                        }
                    }
                }
            }
        }
    }

    override suspend fun stopAndFinalize(): String {
        isStopping.set(true)
        captureEngine.stop()

        return captureMutex.withLock {
            withContext(Dispatchers.IO) {
                stopCaptureAndPartialLoopLocked()

                val engineType = activeEngineType
                val modelDir = activeModelDir
                val language = activeLanguage ?: Language.ENGLISH
                val captured = snapshotAllSamplesAndClear()
                val fallbackPartial = lastPartialText
                val alreadyDecodedCount = lastDecodedSampleCount

                activeEngineType = null
                activeModelDir = null
                activeLanguage = null
                lastPartialText = ""
                lastDecodedSampleCount = 0
                isStopping.set(false)

                if (captured.isEmpty()) return@withContext fallbackPartial

                // If incremental decode already covered almost the entire utterance (within 0.30s),
                // reuse it immediately so the user doesn't wait for a redundant second Whisper decode!
                if (fallbackPartial.isNotBlank() &&
                    captured.size - alreadyDecodedCount <= REUSE_PARTIAL_TAIL_SAMPLES
                ) {
                    return@withContext fallbackPartial
                }

                // Make sure recognizer is loaded for this exact session (handles fast tap-stop before partialLoop loaded)
                if (engineType != null && modelDir != null) {
                    recognizerMutex.withLock {
                        if (!isClosed) {
                            ensureRecognizerLoadedLocked(engineType, modelDir, language)
                        }
                    }
                }

                val processed = AudioPreprocessor.normalizeAndTrim(captured)
                if (processed.isEmpty()) {
                    return@withContext fallbackPartial
                }

                val finalDecoded = decodeSamples(processed, language)
                if (finalDecoded.isNotBlank()) finalDecoded else fallbackPartial
            }
        }
    }

    override fun cancel() {
        isStopping.set(true)
        partialLoopJob?.cancel()
        partialLoopJob = null
        captureEngine.cancel()
        resetAudioBuffer()
        activeEngineType = null
        activeModelDir = null
        activeLanguage = null
        lastPartialText = ""
        lastDecodedSampleCount = 0
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        cancel()
        engineScope.cancel()
        if (recognizerMutex.tryLock()) {
            try {
                releaseRecognizerLocked()
            } finally {
                recognizerMutex.unlock()
            }
        }
    }

    private suspend fun stopCaptureAndPartialLoopLocked() {
        val job = partialLoopJob
        partialLoopJob = null
        job?.cancel()
        captureEngine.stop()
        job?.join()
    }

    private suspend fun decodeSamples(samples: FloatArray, language: Language): String {
        return recognizerMutex.withLock {
            val active = recognizer ?: return@withLock ""
            val stream = active.createStream()
            try {
                stream.acceptWaveform(samples, SAMPLE_RATE_HZ)
                active.decode(stream)
                val raw = active.getResult(stream).text
                TranscriptCleaner.clean(raw, language)
            } finally {
                stream.release()
            }
        }
    }

    private fun ensureRecognizerLoadedLocked(
        engineType: SpeechEngineType,
        modelDir: File,
        language: Language,
    ) {
        val targetKey = RecognizerKey(
            engineType = engineType,
            modelPath = modelDir.canonicalPath,
            languageCode = resolveModelLanguageCode(engineType, language),
        )
        if (loadedKey == targetKey && recognizer != null) {
            return
        }

        val config = buildRecognizerConfig(engineType, modelDir, targetKey.languageCode)
        val existing = recognizer
        // Sherpa-ONNX setConfig supports hot-updating Whisper language without reloading weights.
        if (existing != null &&
            (engineType == SpeechEngineType.WHISPER_BASE || engineType == SpeechEngineType.WHISPER_TINY) &&
            loadedKey?.engineType == targetKey.engineType &&
            loadedKey?.modelPath == targetKey.modelPath
        ) {
            try {
                existing.setConfig(config)
                loadedKey = targetKey
                return
            } catch (t: Throwable) {
                Log.w(TAG, "setConfig failed; recreating OfflineRecognizer: ${t.message}")
            }
        }

        releaseRecognizerLocked()
        val created = OfflineRecognizer(assetManager = null, config = config)
        if (isClosed) {
            runCatching { created.release() }
            throw IllegalStateException("SherpaOnnxSpeechRecognizerEngine closed during load")
        }
        recognizer = created
        loadedKey = targetKey
    }

    private fun buildRecognizerConfig(
        engineType: SpeechEngineType,
        modelDir: File,
        languageCode: String,
    ): OfflineRecognizerConfig {
        val numThreads = Runtime.getRuntime().availableProcessors().coerceIn(2, 4)
        val tokensPath = File(modelDir, "tokens.txt").absolutePath

        val modelConfig = when (engineType) {
            SpeechEngineType.SENSE_VOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = File(modelDir, "model.int8.onnx").absolutePath,
                    language = languageCode,
                    useInverseTextNormalization = true,
                ),
                tokens = tokensPath,
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
            )

            SpeechEngineType.WHISPER_BASE,
            SpeechEngineType.WHISPER_TINY -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(modelDir, "encoder.int8.onnx").absolutePath,
                    decoder = File(modelDir, "decoder.int8.onnx").absolutePath,
                    language = languageCode,
                    task = "transcribe",
                ),
                tokens = tokensPath,
                numThreads = numThreads,
                debug = false,
                provider = "cpu",
            )
        }

        return OfflineRecognizerConfig(
            featConfig = FeatureConfig(
                sampleRate = SAMPLE_RATE_HZ,
                featureDim = 80,
            ),
            modelConfig = modelConfig,
            decodingMethod = "greedy_search",
        )
    }

    private fun resolveModelLanguageCode(engineType: SpeechEngineType, language: Language): String =
        when (engineType) {
            // SenseVoice native "auto" handles EN/ZH/JA/KO/YUE seamlessly with zero reload delay
            SpeechEngineType.SENSE_VOICE -> "auto"
            SpeechEngineType.WHISPER_BASE,
            SpeechEngineType.WHISPER_TINY -> language.whisperCode
        }

    private fun releaseRecognizerLocked() {
        runCatching { recognizer?.release() }
        recognizer = null
        loadedKey = null
    }

    private fun resetAudioBuffer() {
        synchronized(audioLock) {
            pcmCount = 0
        }
    }

    private fun appendSamples(shorts: ShortArray, count: Int) {
        synchronized(audioLock) {
            if (pcmCount >= MAX_BUFFER_SAMPLES) return
            val available = (MAX_BUFFER_SAMPLES - pcmCount).coerceAtLeast(0)
            val toCopy = minOf(count, available)
            if (toCopy <= 0) return

            val needed = pcmCount + toCopy
            if (needed > pcmSamples.size) {
                val newSize = maxOf(pcmSamples.size * 2, needed).coerceAtMost(MAX_BUFFER_SAMPLES)
                pcmSamples = pcmSamples.copyOf(newSize)
            }
            for (i in 0 until toCopy) {
                pcmSamples[pcmCount + i] = shorts[i] / 32768.0f
            }
            pcmCount += toCopy
        }
    }

    private fun snapshotSamplesIfNew(lastCount: Int, minDeltaSamples: Int): AudioSnapshot? {
        synchronized(audioLock) {
            if (pcmCount - lastCount < minDeltaSamples || pcmCount < MIN_UTTERANCE_SAMPLES) {
                return null
            }
            return AudioSnapshot(
                samples = pcmSamples.copyOf(pcmCount),
                totalCount = pcmCount,
            )
        }
    }

    private fun snapshotAllSamplesAndClear(): FloatArray {
        synchronized(audioLock) {
            val copy = if (pcmCount > 0) pcmSamples.copyOf(pcmCount) else FloatArray(0)
            pcmCount = 0
            return copy
        }
    }

    private data class RecognizerKey(
        val engineType: SpeechEngineType,
        val modelPath: String,
        val languageCode: String,
    )

    private class AudioSnapshot(
        val samples: FloatArray,
        val totalCount: Int,
    )

    companion object {
        private const val TAG = "SherpaOnnxSTT"
        private const val SAMPLE_RATE_HZ = 16_000
        private const val INITIAL_BUFFER_CAPACITY = 16_000 * 8 // 8 seconds initial
        private const val MAX_BUFFER_SAMPLES = 16_000 * 30 // 30 seconds max (~1.9 MB)
        private const val MIN_UTTERANCE_SAMPLES = 16_000 / 2 // 0.5 seconds
        private const val MIN_PARTIAL_DELTA_SAMPLES = 16_000 * 4 / 10 // 0.4 seconds
        private const val REUSE_PARTIAL_TAIL_SAMPLES = 16_000 * 3 / 10 // 0.3 seconds
        private const val SENSE_VOICE_PARTIAL_INTERVAL_MS = 650L
        private const val WHISPER_TINY_PARTIAL_INTERVAL_MS = 950L
        private const val WHISPER_BASE_PARTIAL_INTERVAL_MS = 1_150L
    }
}
