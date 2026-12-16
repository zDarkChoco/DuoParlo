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
    private val stateMutex = Mutex()
    private val recognizerMutex = Mutex()
    private val captureEngine = AudioRecordCaptureEngine()
    private val abortPendingStart = AtomicBoolean(false)

    private val audioLock = Any()
    private var pcmSamples = FloatArray(INITIAL_BUFFER_CAPACITY)
    private var pcmCount = 0

    private var recognizer: OfflineRecognizer? = null
    private var loadedKey: RecognizerKey? = null

    private var activeEngineType: SpeechEngineType? = null
    private var activeLanguage: Language? = null
    private var partialLoopJob: Job? = null
    private var lastPartialText: String = ""

    @Volatile
    private var isClosed: Boolean = false

    override suspend fun preload(
        engineType: SpeechEngineType,
        modelDir: File,
        language: Language,
    ) {
        if (isClosed) return
        stateMutex.withLock {
            if (isClosed) return@withLock
            withContext(Dispatchers.IO) {
                recognizerMutex.withLock {
                    ensureRecognizerLoadedLocked(engineType, modelDir, language)
                }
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
        abortPendingStart.set(false)

        stateMutex.withLock {
            if (isClosed) return@withLock
            if (abortPendingStart.getAndSet(false)) return@withLock

            withContext(Dispatchers.IO) {
                stopCaptureAndPartialLoopLocked()
                if (abortPendingStart.getAndSet(false)) return@withContext

                recognizerMutex.withLock {
                    ensureRecognizerLoadedLocked(engineType, modelDir, language)
                }
                if (abortPendingStart.getAndSet(false)) return@withContext

                resetAudioBuffer()
                activeEngineType = engineType
                activeLanguage = language
                lastPartialText = ""

                val started = captureEngine.start(
                    scope = engineScope,
                    onAudioChunk = { shorts, count, level ->
                        appendSamples(shorts, count)
                        onAudioLevel(level)
                    },
                )
                if (!started) {
                    activeEngineType = null
                    activeLanguage = null
                    throw IllegalStateException("Could not start microphone capture")
                }

                val pollIntervalMs = when (engineType) {
                    SpeechEngineType.SENSE_VOICE -> SENSE_VOICE_PARTIAL_INTERVAL_MS
                    SpeechEngineType.WHISPER_TINY -> WHISPER_TINY_PARTIAL_INTERVAL_MS
                    SpeechEngineType.WHISPER_BASE -> WHISPER_BASE_PARTIAL_INTERVAL_MS
                }

                partialLoopJob = engineScope.launch {
                    var lastDecodedSampleCount = 0
                    while (isActive && captureEngine.isCapturing() && !isClosed) {
                        delay(pollIntervalMs)
                        if (!captureEngine.isCapturing() || isClosed) break

                        val snapshot = snapshotSamplesIfNew(
                            lastCount = lastDecodedSampleCount,
                            minDeltaSamples = MIN_PARTIAL_DELTA_SAMPLES,
                        ) ?: continue

                        lastDecodedSampleCount = snapshot.totalCount
                        if (!AudioPreprocessor.hasSpeechEnergy(snapshot.samples)) continue

                        val decoded = try {
                            decodeSamples(snapshot.samples, language)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (t: Throwable) {
                            Log.w(TAG, "Incremental decode skipped: ${t.message}")
                            ""
                        }

                        if (decoded.isNotBlank() && decoded != lastPartialText) {
                            lastPartialText = decoded
                            onPartialResult(decoded)
                        }
                    }
                }
            }
        }
    }

    override suspend fun stopAndFinalize(): String {
        abortPendingStart.set(true)
        partialLoopJob?.cancel()
        captureEngine.stop()

        return stateMutex.withLock {
            abortPendingStart.set(false)
            withContext(Dispatchers.IO) {
                stopCaptureAndPartialLoopLocked()
                val language = activeLanguage ?: Language.ENGLISH
                val captured = snapshotAllSamplesAndClear()
                val fallbackPartial = lastPartialText
                activeEngineType = null
                activeLanguage = null
                lastPartialText = ""

                if (captured.isEmpty()) return@withContext ""
                val processed = AudioPreprocessor.normalizeAndTrim(captured)
                if (processed.isEmpty()) return@withContext ""

                val finalDecoded = decodeSamples(processed, language)
                if (finalDecoded.isNotBlank()) finalDecoded else fallbackPartial
            }
        }
    }

    override fun cancel() {
        abortPendingStart.set(true)
        partialLoopJob?.cancel()
        partialLoopJob = null
        captureEngine.cancel()
        resetAudioBuffer()
        activeEngineType = null
        activeLanguage = null
        lastPartialText = ""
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
        if (existing != null &&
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
            SpeechEngineType.SENSE_VOICE -> language.senseVoiceCode ?: "auto"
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
        private const val SENSE_VOICE_PARTIAL_INTERVAL_MS = 650L
        private const val WHISPER_TINY_PARTIAL_INTERVAL_MS = 950L
        private const val WHISPER_BASE_PARTIAL_INTERVAL_MS = 1_150L
    }
}
