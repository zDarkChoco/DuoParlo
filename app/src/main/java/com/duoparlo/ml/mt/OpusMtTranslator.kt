package com.duoparlo.ml.mt

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import com.duoparlo.domain.ExtractedModelPaths
import com.duoparlo.domain.TranslationDirection
import com.duoparlo.domain.TranslationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.FloatBuffer
import java.nio.LongBuffer

class OpusMtTranslator() : TranslationEngine {

    private val mutex = Mutex()

    private var extractedPaths: ExtractedModelPaths? = null
    private var loadedDirection: TranslationDirection? = null
    private var tokenizer: MarianTokenizer? = null
    private var encoderSession: OrtSession? = null
    private var decoderSession: OrtSession? = null

    @Volatile
    private var isClosed: Boolean = false

    override suspend fun initialize(paths: ExtractedModelPaths) {
        mutex.withLock {
            extractedPaths = paths
        }
    }

    override suspend fun translate(
        text: String,
        direction: TranslationDirection,
    ): String {
        if (text.isBlank()) return ""
        if (isClosed) {
            throw IllegalStateException("OpusMtTranslator is closed")
        }

        return mutex.withLock {
            if (isClosed) {
                throw IllegalStateException("OpusMtTranslator is closed")
            }
            withContext(Dispatchers.IO) {
                try {
                    ensureDirectionLoadedLocked(direction)
                    val activeTokenizer = tokenizer
                        ?: throw IllegalStateException("MarianTokenizer not loaded")
                    val encoder = encoderSession
                        ?: throw IllegalStateException("Encoder OrtSession not loaded")
                    val decoder = decoderSession
                        ?: throw IllegalStateException("Decoder OrtSession not loaded")

                    val encodedIds = activeTokenizer.encode(text, direction)
                    if (encodedIds.isEmpty()) return@withContext ""

                    runGreedyInference(
                        env = OrtEnvironment.getEnvironment(),
                        tokenizer = activeTokenizer,
                        encoder = encoder,
                        decoder = decoder,
                        inputTokenIds = encodedIds,
                        direction = direction,
                    )
                } finally {
                    if (isClosed) {
                        closeActiveDirectionLocked()
                    }
                }
            }
        }
    }

    override fun close() {
        if (isClosed) return
        isClosed = true
        if (mutex.tryLock()) {
            try {
                closeActiveDirectionLocked()
            } finally {
                mutex.unlock()
            }
        }
    }

    private fun ensureDirectionLoadedLocked(direction: TranslationDirection) {
        if (loadedDirection == direction &&
            tokenizer != null &&
            encoderSession != null &&
            decoderSession != null
        ) {
            return
        }

        val paths = extractedPaths
            ?: throw IllegalStateException("OpusMtTranslator has not been initialized")

        closeActiveDirectionLocked()

        val modelDir = when (direction) {
            TranslationDirection.EN_TO_ZH -> paths.mtEnZhDir
            TranslationDirection.ZH_TO_EN -> paths.mtZhEnDir
        }

        val loadedTokenizer = MarianTokenizer(modelDir)
        val env = OrtEnvironment.getEnvironment()
        val options = OrtSession.SessionOptions().apply {
            setIntraOpNumThreads(INTRA_OP_THREADS)
            setInterOpNumThreads(INTER_OP_THREADS)
            setCPUArenaAllocator(false)
            setMemoryPatternOptimization(true)
        }

        var createdEncoder: OrtSession? = null
        var createdDecoder: OrtSession? = null
        try {
            options.use { sessionOptions ->
                val encoderPath = File(modelDir, ENCODER_MODEL_FILE).absolutePath
                val decoderPath = File(modelDir, DECODER_MODEL_FILE).absolutePath
                createdEncoder = env.createSession(encoderPath, sessionOptions)
                createdDecoder = env.createSession(decoderPath, sessionOptions)
            }
            if (isClosed) {
                runCatching { createdDecoder?.close() }
                runCatching { createdEncoder?.close() }
                throw IllegalStateException("OpusMtTranslator closed while loading sessions")
            }
            tokenizer = loadedTokenizer
            encoderSession = createdEncoder
            decoderSession = createdDecoder
            loadedDirection = direction
        } catch (t: Throwable) {
            runCatching { createdDecoder?.close() }
            runCatching { createdEncoder?.close() }
            throw t
        }
    }

    private fun closeActiveDirectionLocked() {
        runCatching { decoderSession?.close() }
        runCatching { encoderSession?.close() }
        decoderSession = null
        encoderSession = null
        tokenizer = null
        loadedDirection = null
    }

    private fun runGreedyInference(
        env: OrtEnvironment,
        tokenizer: MarianTokenizer,
        encoder: OrtSession,
        decoder: OrtSession,
        inputTokenIds: IntArray,
        direction: TranslationDirection,
    ): String {
        val seqLen = inputTokenIds.size
        val inputIdsArray = LongArray(seqLen) { inputTokenIds[it].toLong() }
        val attentionMaskArray = LongArray(seqLen) { 1L }
        val encoderShape = longArrayOf(1L, seqLen.toLong())

        val encoderHiddenState: OwnedFloatTensor = runEncoder(
            env = env,
            encoder = encoder,
            inputIds = inputIdsArray,
            attentionMask = attentionMaskArray,
            shape = encoderShape,
        )

        val numLayers = tokenizer.numHiddenLayers
        val numHeads = tokenizer.decoderAttentionHeads
        val headDim = tokenizer.headDim

        val emptyKvShape = longArrayOf(1L, numHeads.toLong(), 0L, headDim.toLong())
        val emptyKvData = FloatArray(0)

        val decoderKeys = Array(numLayers) { OwnedFloatTensor(emptyKvData, emptyKvShape) }
        val decoderValues = Array(numLayers) { OwnedFloatTensor(emptyKvData, emptyKvShape) }
        val encoderKeys = Array(numLayers) { OwnedFloatTensor(emptyKvData, emptyKvShape) }
        val encoderValues = Array(numLayers) { OwnedFloatTensor(emptyKvData, emptyKvShape) }

        val generatedIds = ArrayList<Int>(32)
        var currentTokenId = tokenizer.decoderStartTokenId.toLong()
        var previousTokenId = -1
        var consecutiveRepeatCount = 0

        for (step in 0 until MAX_NEW_TOKENS) {
            if (isClosed) break

            val stepTensors = ArrayList<OnnxTensor>(4 + numLayers * 4)
            try {
                val inputs = HashMap<String, OnnxTensor>(4 + numLayers * 4)

                val decoderInputIdsTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(longArrayOf(currentTokenId)),
                    longArrayOf(1L, 1L),
                )
                stepTensors.add(decoderInputIdsTensor)
                inputs["input_ids"] = decoderInputIdsTensor

                val encoderHiddenTensor = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(encoderHiddenState.data),
                    encoderHiddenState.shape,
                )
                stepTensors.add(encoderHiddenTensor)
                inputs["encoder_hidden_states"] = encoderHiddenTensor

                val encoderMaskTensor = OnnxTensor.createTensor(
                    env,
                    LongBuffer.wrap(attentionMaskArray),
                    encoderShape,
                )
                stepTensors.add(encoderMaskTensor)
                inputs["encoder_attention_mask"] = encoderMaskTensor

                val useCacheTensor = OnnxTensor.createTensor(
                    env,
                    booleanArrayOf(step > 0),
                )
                stepTensors.add(useCacheTensor)
                inputs["use_cache_branch"] = useCacheTensor

                for (layer in 0 until numLayers) {
                    val decKeyTensor = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(decoderKeys[layer].data),
                        decoderKeys[layer].shape,
                    )
                    val decValTensor = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(decoderValues[layer].data),
                        decoderValues[layer].shape,
                    )
                    val encKeyTensor = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(encoderKeys[layer].data),
                        encoderKeys[layer].shape,
                    )
                    val encValTensor = OnnxTensor.createTensor(
                        env,
                        FloatBuffer.wrap(encoderValues[layer].data),
                        encoderValues[layer].shape,
                    )
                    stepTensors.add(decKeyTensor)
                    stepTensors.add(decValTensor)
                    stepTensors.add(encKeyTensor)
                    stepTensors.add(encValTensor)

                    inputs["past_key_values.$layer.decoder.key"] = decKeyTensor
                    inputs["past_key_values.$layer.decoder.value"] = decValTensor
                    inputs["past_key_values.$layer.encoder.key"] = encKeyTensor
                    inputs["past_key_values.$layer.encoder.value"] = encValTensor
                }

                decoder.run(inputs).use { result ->
                    val logitsTensor = result.get("logits").orElseThrow {
                        IllegalStateException("Decoder output missing 'logits'")
                    } as OnnxTensor

                    val logitsInfo = logitsTensor.info as TensorInfo
                    val logitsShape = logitsInfo.shape
                    val vocabSize = logitsShape.last().toInt()
                    val logitsBuffer = logitsTensor.floatBuffer
                    val totalFloats = logitsBuffer.remaining()
                    val offset = (totalFloats - vocabSize).coerceAtLeast(0)
                    val allLogits = FloatArray(totalFloats)
                    logitsBuffer.get(allLogits)

                    for (badId in tokenizer.badWordsIds) {
                        val idx = offset + badId
                        if (idx in allLogits.indices) {
                            allLogits[idx] = Float.NEGATIVE_INFINITY
                        }
                    }

                    var nextTokenId = 0
                    var bestLogit = Float.NEGATIVE_INFINITY
                    for (v in 0 until vocabSize) {
                        val score = allLogits[offset + v]
                        if (score > bestLogit) {
                            bestLogit = score
                            nextTokenId = v
                        }
                    }

                    if (nextTokenId == tokenizer.eosTokenId) {
                        return tokenizer.decode(generatedIds, direction.target)
                    }

                    if (nextTokenId == previousTokenId) {
                        consecutiveRepeatCount++
                        if (consecutiveRepeatCount > MAX_CONSECUTIVE_IDENTICAL_TOKENS) {
                            return tokenizer.decode(generatedIds, direction.target)
                        }
                    } else {
                        previousTokenId = nextTokenId
                        consecutiveRepeatCount = 1
                    }

                    generatedIds.add(nextTokenId)
                    currentTokenId = nextTokenId.toLong()

                    for (layer in 0 until numLayers) {
                        decoderKeys[layer] = extractOwnedFloatTensor(result, "present.$layer.decoder.key")
                        decoderValues[layer] = extractOwnedFloatTensor(result, "present.$layer.decoder.value")
                        if (step == 0) {
                            encoderKeys[layer] = extractOwnedFloatTensor(result, "present.$layer.encoder.key")
                            encoderValues[layer] = extractOwnedFloatTensor(result, "present.$layer.encoder.value")
                        }
                    }
                }
            } finally {
                for (tensor in stepTensors) {
                    runCatching { tensor.close() }
                }
            }
        }

        return tokenizer.decode(generatedIds, direction.target)
    }

    private fun runEncoder(
        env: OrtEnvironment,
        encoder: OrtSession,
        inputIds: LongArray,
        attentionMask: LongArray,
        shape: LongArray,
    ): OwnedFloatTensor {
        var idsTensor: OnnxTensor? = null
        var maskTensor: OnnxTensor? = null
        try {
            idsTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(inputIds), shape)
            maskTensor = OnnxTensor.createTensor(env, LongBuffer.wrap(attentionMask), shape)
            val inputs = mapOf(
                "input_ids" to idsTensor,
                "attention_mask" to maskTensor,
            )
            encoder.run(inputs).use { result ->
                return extractOwnedFloatTensor(result, "last_hidden_state")
            }
        } finally {
            runCatching { maskTensor?.close() }
            runCatching { idsTensor?.close() }
        }
    }

    private fun extractOwnedFloatTensor(
        result: OrtSession.Result,
        outputName: String,
    ): OwnedFloatTensor {
        val tensor = result.get(outputName).orElseThrow {
            IllegalStateException("ONNX output missing '$outputName'")
        } as OnnxTensor
        val info = tensor.info as TensorInfo
        val shape = info.shape.clone()
        val buffer = tensor.floatBuffer
        val copy = FloatArray(buffer.remaining())
        buffer.get(copy)
        return OwnedFloatTensor(data = copy, shape = shape)
    }

    private class OwnedFloatTensor(
        val data: FloatArray,
        val shape: LongArray,
    )

    companion object {
        private const val ENCODER_MODEL_FILE = "encoder_model_quantized.onnx"
        private const val DECODER_MODEL_FILE = "decoder_model_merged_quantized.onnx"
        private const val INTRA_OP_THREADS = 2
        private const val INTER_OP_THREADS = 1
        private const val MAX_NEW_TOKENS = 128
        private const val MAX_CONSECUTIVE_IDENTICAL_TOKENS = 6
    }
}
