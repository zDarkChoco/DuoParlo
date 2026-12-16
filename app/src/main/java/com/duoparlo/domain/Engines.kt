package com.duoparlo.domain

import kotlinx.coroutines.flow.StateFlow
import java.io.File

interface ModelDownloadRepository {
    val speechDownloads: StateFlow<Map<SpeechEngineType, DownloadState>>
    val languageDownloads: StateFlow<Map<Language, DownloadState>>
    val totalStorageBytes: StateFlow<Long>

    fun refreshInstalledStates()
    fun getSpeechModelPaths(engine: SpeechEngineType): SpeechModelPaths?
    fun getTranslationModelDir(pair: TranslationPair): File?

    suspend fun downloadSpeechEngine(engine: SpeechEngineType)
    fun cancelSpeechDownload(engine: SpeechEngineType)
    suspend fun deleteSpeechEngine(engine: SpeechEngineType)

    suspend fun downloadLanguagePack(language: Language)
    fun cancelLanguageDownload(language: Language)
    suspend fun deleteLanguagePack(language: Language)
}

interface SpeechRecognizerEngine {
    suspend fun preload(engineType: SpeechEngineType, modelDir: File, language: Language)
    suspend fun startListening(
        engineType: SpeechEngineType,
        modelDir: File,
        language: Language,
        onPartialResult: (String) -> Unit,
        onAudioLevel: (Float) -> Unit = {},
    )
    suspend fun stopAndFinalize(): String
    fun cancel()
    fun close()
}

interface TranslationEngine {
    suspend fun translate(text: String, pair: TranslationPair, modelDir: File): String
    fun close()
}
