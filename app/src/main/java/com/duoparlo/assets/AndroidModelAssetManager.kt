package com.duoparlo.assets

import android.content.Context
import com.duoparlo.domain.ExtractedModelPaths
import com.duoparlo.domain.ModelAssetManager
import com.duoparlo.domain.ModelReadinessState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream

class AndroidModelAssetManager(
    private val context: Context,
) : ModelAssetManager {

    private val extractMutex = Mutex()

    private val rootDir: File
        get() = File(context.filesDir, ROOT_DIR_NAME)

    private val sttEnDir: File
        get() = File(rootDir, "stt/en")

    private val sttZhDir: File
        get() = File(rootDir, "stt/zh")

    private val mtEnZhDir: File
        get() = File(rootDir, "mt/en-zh")

    private val mtZhEnDir: File
        get() = File(rootDir, "mt/zh-en")

    private val _progress = MutableStateFlow<ModelReadinessState>(
        if (isAlreadyExtracted()) {
            ModelReadinessState.Ready
        } else {
            ModelReadinessState.Loading(
                progress = 0f,
                stepDescription = "Preparing offline models...",
            )
        }
    )

    override val progress: StateFlow<ModelReadinessState> = _progress.asStateFlow()

    override fun isAlreadyExtracted(): Boolean =
        isDirReady(sttEnDir) &&
            isDirReady(sttZhDir) &&
            isDirReady(mtEnZhDir) &&
            isDirReady(mtZhEnDir)

    override suspend fun ensureModelsExtracted(): ExtractedModelPaths = extractMutex.withLock {
        withContext(Dispatchers.IO) {
            if (isAlreadyExtracted()) {
                _progress.value = ModelReadinessState.Ready
                return@withContext currentPaths()
            }

            try {
                var lastReportedProgress = 0f
                _progress.value = ModelReadinessState.Loading(
                    progress = 0f,
                    stepDescription = "Preparing offline models...",
                )

                val emitProgress: (Float, String) -> Unit = { value, step ->
                    val clamped = value.coerceIn(0f, 1f)
                    if (clamped - lastReportedProgress >= PROGRESS_STEP_THRESHOLD || clamped >= 1f) {
                        lastReportedProgress = clamped
                        _progress.value = ModelReadinessState.Loading(
                            progress = clamped,
                            stepDescription = step,
                        )
                    }
                }

                if (!isDirReady(sttEnDir)) {
                    extractVoskZip(
                        assetPath = ASSET_VOSK_EN_ZIP,
                        targetDir = sttEnDir,
                        stepDescription = "Extracting English speech model...",
                        startProgress = 0.00f,
                        endProgress = 0.25f,
                        onProgress = emitProgress,
                    )
                }
                emitProgress(0.25f, "English speech model ready")

                if (!isDirReady(sttZhDir)) {
                    extractVoskZip(
                        assetPath = ASSET_VOSK_ZH_ZIP,
                        targetDir = sttZhDir,
                        stepDescription = "Extracting Chinese speech model...",
                        startProgress = 0.25f,
                        endProgress = 0.50f,
                        onProgress = emitProgress,
                    )
                }
                emitProgress(0.50f, "Chinese speech model ready")

                if (!isDirReady(mtEnZhDir)) {
                    extractAssetDirectory(
                        assetDir = ASSET_MT_EN_ZH_DIR,
                        targetDir = mtEnZhDir,
                        fileNames = MT_MODEL_FILES,
                        stepDescription = "Extracting English -> Chinese translator...",
                        startProgress = 0.50f,
                        endProgress = 0.75f,
                        onProgress = emitProgress,
                    )
                }
                emitProgress(0.75f, "English -> Chinese translator ready")

                if (!isDirReady(mtZhEnDir)) {
                    extractAssetDirectory(
                        assetDir = ASSET_MT_ZH_EN_DIR,
                        targetDir = mtZhEnDir,
                        fileNames = MT_MODEL_FILES,
                        stepDescription = "Extracting Chinese -> English translator...",
                        startProgress = 0.75f,
                        endProgress = 1.00f,
                        onProgress = emitProgress,
                    )
                }
                emitProgress(1.00f, "Offline models ready")

                _progress.value = ModelReadinessState.Ready
                currentPaths()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                _progress.value = ModelReadinessState.Error(
                    t.message ?: "Failed to extract offline models"
                )
                throw t
            }
        }
    }

    private fun currentPaths(): ExtractedModelPaths = ExtractedModelPaths(
        sttEnDir = sttEnDir,
        sttZhDir = sttZhDir,
        mtEnZhDir = mtEnZhDir,
        mtZhEnDir = mtZhEnDir,
    )

    private fun isDirReady(dir: File): Boolean =
        dir.isDirectory && File(dir, READY_MARKER_FILE).isFile

    private fun extractVoskZip(
        assetPath: String,
        targetDir: File,
        stepDescription: String,
        startProgress: Float,
        endProgress: Float,
        onProgress: (Float, String) -> Unit,
    ) {
        onProgress(startProgress, stepDescription)
        val totalZipBytes = assetLengthOrFallback(assetPath, DEFAULT_VOSK_ZIP_BYTES)
        val buffer = ByteArray(BUFFER_SIZE_BYTES)

        stageAtomically(targetDir) { stagingDir ->
            val canonicalRoot = stagingDir.canonicalPath + File.separator
            context.assets.open(assetPath).use { rawStream ->
                val countingStream = CountingInputStream(rawStream)
                ZipInputStream(BufferedInputStream(countingStream, BUFFER_SIZE_BYTES)).use { zipIn ->
                    while (true) {
                        val entry = zipIn.nextEntry ?: break
                        val normalized = entry.name.replace('\\', '/').trimStart('/')
                        if (normalized.split('/').any { it == ".." }) {
                            throw SecurityException("Unsafe zip entry path: ${entry.name}")
                        }

                        val strippedPath = if (normalized.contains('/')) {
                            normalized.substringAfter('/')
                        } else {
                            normalized
                        }

                        if (strippedPath.isEmpty()) {
                            zipIn.closeEntry()
                            continue
                        }

                        val outFile = File(stagingDir, strippedPath)
                        val canonicalOut = outFile.canonicalPath
                        if (!canonicalOut.startsWith(canonicalRoot)) {
                            throw SecurityException("Blocked Zip Slip entry: ${entry.name}")
                        }

                        if (entry.isDirectory) {
                            if (!outFile.exists() && !outFile.mkdirs()) {
                                throw IOException("Failed to create directory: ${outFile.absolutePath}")
                            }
                        } else {
                            outFile.parentFile?.let { parent ->
                                if (!parent.exists() && !parent.mkdirs()) {
                                    throw IOException("Failed to create parent directory: ${parent.absolutePath}")
                                }
                            }
                            FileOutputStream(outFile).use { out ->
                                while (true) {
                                    val read = zipIn.read(buffer)
                                    if (read == -1) break
                                    out.write(buffer, 0, read)
                                    val fraction = (countingStream.bytesRead.toDouble() / totalZipBytes.toDouble())
                                        .toFloat()
                                        .coerceIn(0f, 1f)
                                    val mapped = startProgress + (endProgress - startProgress) * fraction
                                    onProgress(mapped, stepDescription)
                                }
                                out.flush()
                            }
                        }
                        zipIn.closeEntry()
                    }
                }
            }
        }
    }

    private fun extractAssetDirectory(
        assetDir: String,
        targetDir: File,
        fileNames: List<String>,
        stepDescription: String,
        startProgress: Float,
        endProgress: Float,
        onProgress: (Float, String) -> Unit,
    ) {
        onProgress(startProgress, stepDescription)
        val totalBytes = fileNames.sumOf { name ->
            assetLengthOrFallback("$assetDir/$name", DEFAULT_MT_FILE_BYTES)
        }.coerceAtLeast(1L)

        var copiedBytes = 0L
        val buffer = ByteArray(BUFFER_SIZE_BYTES)

        stageAtomically(targetDir) { stagingDir ->
            val canonicalRoot = stagingDir.canonicalPath + File.separator
            for (name in fileNames) {
                val outFile = File(stagingDir, name)
                if (!outFile.canonicalPath.startsWith(canonicalRoot)) {
                    throw SecurityException("Unsafe asset path: $name")
                }
                outFile.parentFile?.let { parent ->
                    if (!parent.exists() && !parent.mkdirs()) {
                        throw IOException("Failed to create directory: ${parent.absolutePath}")
                    }
                }

                context.assets.open("$assetDir/$name").use { input ->
                    BufferedInputStream(input, BUFFER_SIZE_BYTES).use { bufferedIn ->
                        FileOutputStream(outFile).use { out ->
                            while (true) {
                                val read = bufferedIn.read(buffer)
                                if (read == -1) break
                                out.write(buffer, 0, read)
                                copiedBytes += read
                                val fraction = (copiedBytes.toDouble() / totalBytes.toDouble())
                                    .toFloat()
                                    .coerceIn(0f, 1f)
                                val mapped = startProgress + (endProgress - startProgress) * fraction
                                onProgress(mapped, stepDescription)
                            }
                            out.flush()
                        }
                    }
                }
            }
        }
    }

    private inline fun stageAtomically(
        targetDir: File,
        block: (stagingDir: File) -> Unit,
    ) {
        val parentDir = targetDir.parentFile ?: rootDir
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw IOException("Failed to create parent directory: ${parentDir.absolutePath}")
        }
        val stagingDir = File(parentDir, "${targetDir.name}.staging")
        if (stagingDir.exists() && !stagingDir.deleteRecursively()) {
            throw IOException("Failed to clean staging directory: ${stagingDir.absolutePath}")
        }
        if (!stagingDir.mkdirs()) {
            throw IOException("Failed to create staging directory: ${stagingDir.absolutePath}")
        }

        try {
            block(stagingDir)
            File(stagingDir, READY_MARKER_FILE).writeText("v1\n")

            if (targetDir.exists() && !targetDir.deleteRecursively()) {
                throw IOException("Failed to clear stale model directory: ${targetDir.absolutePath}")
            }
            if (!stagingDir.renameTo(targetDir)) {
                throw IOException("Failed to move staged models to: ${targetDir.absolutePath}")
            }
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        }
    }

    private fun assetLengthOrFallback(assetPath: String, fallback: Long): Long =
        try {
            context.assets.openFd(assetPath).use { afd ->
                if (afd.length > 0L) afd.length else fallback
            }
        } catch (_: Throwable) {
            fallback
        }

    private class CountingInputStream(input: InputStream) : FilterInputStream(input) {
        var bytesRead: Long = 0L
            private set

        override fun read(): Int {
            val b = super.read()
            if (b != -1) bytesRead++
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = super.read(b, off, len)
            if (count > 0) bytesRead += count
            return count
        }
    }

    companion object {
        private const val ROOT_DIR_NAME = "duoparlo_models"
        private const val READY_MARKER_FILE = ".ready_v1"
        private const val BUFFER_SIZE_BYTES = 64 * 1024
        private const val PROGRESS_STEP_THRESHOLD = 0.01f
        private const val DEFAULT_VOSK_ZIP_BYTES = 42L * 1024L * 1024L
        private const val DEFAULT_MT_FILE_BYTES = 20L * 1024L * 1024L

        private const val ASSET_VOSK_EN_ZIP = "models/stt/vosk-model-small-en-us-0.15.zip"
        private const val ASSET_VOSK_ZH_ZIP = "models/stt/vosk-model-small-cn-0.22.zip"
        private const val ASSET_MT_EN_ZH_DIR = "models/mt/en-zh"
        private const val ASSET_MT_ZH_EN_DIR = "models/mt/zh-en"

        private val MT_MODEL_FILES = listOf(
            "encoder_model_quantized.onnx",
            "decoder_model_merged_quantized.onnx",
            "source.spm",
            "vocab.json",
            "config.json",
        )
    }
}
