package com.duoparlo.assets

import android.content.Context
import com.duoparlo.domain.DownloadState
import com.duoparlo.domain.DownloadableFileSpec
import com.duoparlo.domain.Language
import com.duoparlo.domain.ModelDownloadRepository
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.SpeechModelPaths
import com.duoparlo.domain.TranslationPair
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class HttpModelDownloadRepository(
    private val rootDir: File,
) : ModelDownloadRepository {

    constructor(context: Context) : this(File(context.filesDir, ROOT_DIR_NAME))

    private val speechCancelFlags = ConcurrentHashMap<SpeechEngineType, AtomicBoolean>()
    private val languageCancelFlags = ConcurrentHashMap<Language, AtomicBoolean>()

    private val _speechDownloads = MutableStateFlow(initialSpeechStates())
    override val speechDownloads: StateFlow<Map<SpeechEngineType, DownloadState>> =
        _speechDownloads.asStateFlow()

    private val _languageDownloads = MutableStateFlow(initialLanguageStates())
    override val languageDownloads: StateFlow<Map<Language, DownloadState>> =
        _languageDownloads.asStateFlow()

    private val _totalStorageBytes = MutableStateFlow(computeStorageBytes())
    override val totalStorageBytes: StateFlow<Long> = _totalStorageBytes.asStateFlow()

    override fun refreshInstalledStates() {
        _speechDownloads.update { current ->
            SpeechEngineType.entries.associateWith { engine ->
                when (val existing = current[engine]) {
                    is DownloadState.Downloading -> existing
                    else -> if (isSpeechInstalled(engine)) {
                        DownloadState.Downloaded
                    } else {
                        DownloadState.NotDownloaded
                    }
                }
            }
        }
        _languageDownloads.update { current ->
            Language.downloadableLocalLanguages.associateWith { lang ->
                when (val existing = current[lang]) {
                    is DownloadState.Downloading -> existing
                    else -> if (isLanguagePackInstalled(lang)) {
                        DownloadState.Downloaded
                    } else {
                        DownloadState.NotDownloaded
                    }
                }
            }
        }
        _totalStorageBytes.value = computeStorageBytes()
    }

    override fun getSpeechModelPaths(engine: SpeechEngineType): SpeechModelPaths? {
        val dir = speechEngineDir(engine)
        return if (isDirReady(dir)) {
            SpeechModelPaths(engineType = engine, directory = dir)
        } else {
            null
        }
    }

    override fun getTranslationModelDir(pair: TranslationPair): File? {
        val dir = translationDir(pair)
        return if (isDirReady(dir)) dir else null
    }

    override suspend fun downloadSpeechEngine(engine: SpeechEngineType) {
        if (isSpeechInstalled(engine)) {
            updateSpeechState(engine, DownloadState.Downloaded)
            return
        }

        val cancelFlag = AtomicBoolean(false)
        speechCancelFlags[engine] = cancelFlag

        val files = ModelCatalog.speechEngineFiles(engine)
        val targetDir = speechEngineDir(engine)
        val totalApprox = files.sumOf { it.approximateBytes }.coerceAtLeast(1L)

        updateSpeechState(
            engine,
            DownloadState.Downloading(
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = totalApprox,
                detail = "Connecting...",
            ),
        )

        withContext(Dispatchers.IO) {
            try {
                downloadFilesIntoDirectory(
                    files = files,
                    targetDir = targetDir,
                    cancelFlag = cancelFlag,
                    onProgress = { downloaded, total, label ->
                        updateSpeechState(
                            engine,
                            DownloadState.Downloading(
                                progress = (downloaded.toDouble() / total.coerceAtLeast(1L).toDouble())
                                    .toFloat()
                                    .coerceIn(0f, 1f),
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                detail = label,
                            ),
                        )
                    },
                )
                updateSpeechState(engine, DownloadState.Downloaded)
            } catch (_: DownloadCancelledException) {
                updateSpeechState(engine, DownloadState.NotDownloaded)
            } catch (ce: CancellationException) {
                updateSpeechState(engine, DownloadState.NotDownloaded)
                throw ce
            } catch (t: Throwable) {
                updateSpeechState(
                    engine,
                    DownloadState.Failed(
                        t.message?.takeIf { it.isNotBlank() } ?: "Download failed. Check internet connection.",
                    ),
                )
            } finally {
                speechCancelFlags.remove(engine, cancelFlag)
                _totalStorageBytes.value = computeStorageBytes()
            }
        }
    }

    override fun cancelSpeechDownload(engine: SpeechEngineType) {
        speechCancelFlags[engine]?.set(true)
    }

    override suspend fun deleteSpeechEngine(engine: SpeechEngineType) {
        cancelSpeechDownload(engine)
        withContext(Dispatchers.IO) {
            speechEngineDir(engine).deleteRecursively()
            File(speechEngineDir(engine).parentFile, "${engine.id}.staging").deleteRecursively()
            updateSpeechState(engine, DownloadState.NotDownloaded)
            _totalStorageBytes.value = computeStorageBytes()
        }
    }

    override suspend fun downloadLanguagePack(language: Language) {
        val pack = ModelCatalog.languagePackFor(language) ?: return
        if (isLanguagePackInstalled(language)) {
            updateLanguageState(language, DownloadState.Downloaded)
            return
        }

        val cancelFlag = AtomicBoolean(false)
        languageCancelFlags[language] = cancelFlag

        val enToLangPair = TranslationPair(Language.ENGLISH, language)
        val langToEnPair = TranslationPair(language, Language.ENGLISH)
        val enToLangFiles = ModelCatalog.translationDirectionFiles(pack.enToLangRepo)
        val langToEnFiles = ModelCatalog.translationDirectionFiles(pack.langToEnRepo)

        val enToLangApprox = enToLangFiles.sumOf { it.approximateBytes }
        val langToEnApprox = langToEnFiles.sumOf { it.approximateBytes }
        val grandTotal = (enToLangApprox + langToEnApprox).coerceAtLeast(1L)

        updateLanguageState(
            language,
            DownloadState.Downloading(
                progress = 0f,
                downloadedBytes = 0L,
                totalBytes = grandTotal,
                detail = "Preparing ${language.englishName} pack...",
            ),
        )

        withContext(Dispatchers.IO) {
            try {
                var completedBeforeSecond = 0L

                if (!isDirReady(translationDir(enToLangPair))) {
                    downloadFilesIntoDirectory(
                        files = enToLangFiles,
                        targetDir = translationDir(enToLangPair),
                        cancelFlag = cancelFlag,
                        onProgress = { downloaded, total, _ ->
                            val combinedTotal = total + langToEnApprox
                            updateLanguageState(
                                language,
                                DownloadState.Downloading(
                                    progress = (downloaded.toDouble() / combinedTotal.coerceAtLeast(1L).toDouble())
                                        .toFloat()
                                        .coerceIn(0f, 1f),
                                    downloadedBytes = downloaded,
                                    totalBytes = combinedTotal,
                                    detail = "Downloading English → ${language.englishName}...",
                                ),
                            )
                        },
                    )
                    completedBeforeSecond = dirSizeBytes(translationDir(enToLangPair))
                } else {
                    completedBeforeSecond = dirSizeBytes(translationDir(enToLangPair))
                }

                if (!isDirReady(translationDir(langToEnPair))) {
                    downloadFilesIntoDirectory(
                        files = langToEnFiles,
                        targetDir = translationDir(langToEnPair),
                        cancelFlag = cancelFlag,
                        onProgress = { downloaded, total, _ ->
                            val combinedDownloaded = completedBeforeSecond + downloaded
                            val combinedTotal = completedBeforeSecond + total
                            updateLanguageState(
                                language,
                                DownloadState.Downloading(
                                    progress = (combinedDownloaded.toDouble() / combinedTotal.coerceAtLeast(1L).toDouble())
                                        .toFloat()
                                        .coerceIn(0f, 1f),
                                    downloadedBytes = combinedDownloaded,
                                    totalBytes = combinedTotal,
                                    detail = "Downloading ${language.englishName} → English...",
                                ),
                            )
                        },
                    )
                }

                updateLanguageState(language, DownloadState.Downloaded)
            } catch (_: DownloadCancelledException) {
                updateLanguageState(language, DownloadState.NotDownloaded)
            } catch (ce: CancellationException) {
                updateLanguageState(language, DownloadState.NotDownloaded)
                throw ce
            } catch (t: Throwable) {
                updateLanguageState(
                    language,
                    DownloadState.Failed(
                        t.message?.takeIf { it.isNotBlank() } ?: "Download failed. Check internet connection.",
                    ),
                )
            } finally {
                languageCancelFlags.remove(language, cancelFlag)
                _totalStorageBytes.value = computeStorageBytes()
            }
        }
    }

    override fun cancelLanguageDownload(language: Language) {
        languageCancelFlags[language]?.set(true)
    }

    override suspend fun deleteLanguagePack(language: Language) {
        cancelLanguageDownload(language)
        withContext(Dispatchers.IO) {
            val forward = translationDir(TranslationPair(Language.ENGLISH, language))
            val reverse = translationDir(TranslationPair(language, Language.ENGLISH))
            forward.deleteRecursively()
            reverse.deleteRecursively()
            File(forward.parentFile, "${forward.name}.staging").deleteRecursively()
            File(reverse.parentFile, "${reverse.name}.staging").deleteRecursively()
            updateLanguageState(language, DownloadState.NotDownloaded)
            _totalStorageBytes.value = computeStorageBytes()
        }
    }

    private suspend fun downloadFilesIntoDirectory(
        files: List<DownloadableFileSpec>,
        targetDir: File,
        cancelFlag: AtomicBoolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long, detail: String) -> Unit,
    ) {
        val parentDir = targetDir.parentFile ?: rootDir
        if (!parentDir.exists() && !parentDir.mkdirs()) {
            throw IOException("Could not create model directory: ${parentDir.absolutePath}")
        }

        val stagingDir = File(parentDir, "${targetDir.name}.staging")
        if (stagingDir.exists()) {
            stagingDir.deleteRecursively()
        }
        if (!stagingDir.mkdirs()) {
            throw IOException("Could not create staging directory: ${stagingDir.absolutePath}")
        }

        val expectedSizes = files.map { it.approximateBytes }.toLongArray()
        var totalEstimated = expectedSizes.sum().coerceAtLeast(1L)
        var bytesBeforeCurrentFile = 0L
        var lastEmitTimeMs = 0L

        try {
            for ((index, spec) in files.withIndex()) {
                checkNotCancelled(cancelFlag)
                val outFile = File(stagingDir, spec.relativePath)
                outFile.parentFile?.mkdirs()

                val actualSize = downloadSingleFile(
                    urlString = spec.url,
                    destination = outFile,
                    cancelFlag = cancelFlag,
                    onContentLength = { contentLen ->
                        if (contentLen > 0L) {
                            expectedSizes[index] = contentLen
                            totalEstimated = expectedSizes.sum().coerceAtLeast(1L)
                        }
                    },
                    onBytesRead = { fileRead ->
                        val now = System.currentTimeMillis()
                        if (now - lastEmitTimeMs >= PROGRESS_THROTTLE_MS) {
                            lastEmitTimeMs = now
                            onProgress(
                                bytesBeforeCurrentFile + fileRead,
                                totalEstimated,
                                "Downloading ${spec.relativePath}...",
                            )
                        }
                    },
                )
                bytesBeforeCurrentFile += actualSize
                onProgress(
                    bytesBeforeCurrentFile,
                    totalEstimated.coerceAtLeast(bytesBeforeCurrentFile),
                    "Downloaded ${spec.relativePath}",
                )
            }

            checkNotCancelled(cancelFlag)
            File(stagingDir, READY_MARKER_FILE).writeText("v1\n")

            if (targetDir.exists() && !targetDir.deleteRecursively()) {
                throw IOException("Failed to replace old model folder: ${targetDir.absolutePath}")
            }
            if (!stagingDir.renameTo(targetDir)) {
                throw IOException("Failed to finalize model folder: ${targetDir.absolutePath}")
            }
        } catch (t: Throwable) {
            stagingDir.deleteRecursively()
            throw t
        }
    }

    private suspend fun downloadSingleFile(
        urlString: String,
        destination: File,
        cancelFlag: AtomicBoolean,
        onContentLength: (Long) -> Unit,
        onBytesRead: (Long) -> Unit,
    ): Long {
        val connection = openConnectionFollowingRedirects(urlString, cancelFlag)
        try {
            val contentLength = connection.contentLengthLong
            if (contentLength > 0L) {
                onContentLength(contentLength)
            }
            val buffer = ByteArray(BUFFER_SIZE_BYTES)
            var totalRead = 0L
            BufferedInputStream(connection.inputStream, BUFFER_SIZE_BYTES).use { input ->
                FileOutputStream(destination).use { output ->
                    while (true) {
                        checkNotCancelled(cancelFlag)
                        val count = input.read(buffer)
                        if (count == -1) break
                        output.write(buffer, 0, count)
                        totalRead += count
                        onBytesRead(totalRead)
                    }
                    output.flush()
                }
            }
            if (totalRead <= 0L) {
                throw IOException("Downloaded empty file from $urlString")
            }
            return totalRead
        } finally {
            connection.disconnect()
        }
    }

    private suspend fun openConnectionFollowingRedirects(
        initialUrl: String,
        cancelFlag: AtomicBoolean,
    ): HttpURLConnection {
        var currentUrl = initialUrl
        for (hop in 0 until MAX_REDIRECTS) {
            checkNotCancelled(cancelFlag)
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "DuoParlo-Android/2.0")
            }
            val status = connection.responseCode
            if (status in REDIRECT_CODES) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    throw IOException("Redirect ($status) missing Location header for $currentUrl")
                }
                currentUrl = URL(URL(currentUrl), location).toString()
                continue
            }
            if (status !in 200..299) {
                connection.disconnect()
                throw IOException("HTTP $status while downloading $currentUrl")
            }
            return connection
        }
        throw IOException("Too many redirects while downloading $initialUrl")
    }

    private suspend fun checkNotCancelled(cancelFlag: AtomicBoolean) {
        currentCoroutineContext().ensureActive()
        if (cancelFlag.get()) {
            throw DownloadCancelledException()
        }
    }

    private fun initialSpeechStates(): Map<SpeechEngineType, DownloadState> =
        SpeechEngineType.entries.associateWith { engine ->
            if (isSpeechInstalled(engine)) DownloadState.Downloaded else DownloadState.NotDownloaded
        }

    private fun initialLanguageStates(): Map<Language, DownloadState> =
        Language.downloadableLocalLanguages.associateWith { lang ->
            if (isLanguagePackInstalled(lang)) DownloadState.Downloaded else DownloadState.NotDownloaded
        }

    private fun updateSpeechState(engine: SpeechEngineType, state: DownloadState) {
        _speechDownloads.update { it + (engine to state) }
    }

    private fun updateLanguageState(language: Language, state: DownloadState) {
        _languageDownloads.update { it + (language to state) }
    }

    private fun speechEngineDir(engine: SpeechEngineType): File =
        File(rootDir, "stt/${engine.id}")

    private fun translationDir(pair: TranslationPair): File =
        File(rootDir, "mt/${pair.dirName}")

    private fun isSpeechInstalled(engine: SpeechEngineType): Boolean =
        isDirReady(speechEngineDir(engine))

    private fun isLanguagePackInstalled(language: Language): Boolean =
        isDirReady(translationDir(TranslationPair(Language.ENGLISH, language))) &&
            isDirReady(translationDir(TranslationPair(language, Language.ENGLISH)))

    private fun isDirReady(dir: File): Boolean =
        dir.isDirectory && File(dir, READY_MARKER_FILE).isFile

    private fun computeStorageBytes(): Long = dirSizeBytes(rootDir)

    private fun dirSizeBytes(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isFile) return file.length()
        return file.listFiles()?.sumOf { dirSizeBytes(it) } ?: 0L
    }

    private class DownloadCancelledException : Exception("Download cancelled by user")

    companion object {
        private const val ROOT_DIR_NAME = "duoparlo_models"
        private const val READY_MARKER_FILE = ".ready_v1"
        private const val BUFFER_SIZE_BYTES = 64 * 1024
        private const val CONNECT_TIMEOUT_MS = 20_000
        private const val READ_TIMEOUT_MS = 45_000
        private const val MAX_REDIRECTS = 8
        private const val PROGRESS_THROTTLE_MS = 120L
        private val REDIRECT_CODES = setOf(301, 302, 303, 307, 308)
    }
}
