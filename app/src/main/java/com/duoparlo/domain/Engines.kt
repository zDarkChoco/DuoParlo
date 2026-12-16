package com.duoparlo.domain

import kotlinx.coroutines.flow.StateFlow

interface ModelAssetManager {
    val progress: StateFlow<ModelReadinessState>
    fun isAlreadyExtracted(): Boolean
    suspend fun ensureModelsExtracted(): ExtractedModelPaths
}

interface SpeechRecognizerEngine {
    suspend fun initialize(paths: ExtractedModelPaths)
    suspend fun preloadLanguage(language: Language)
    suspend fun startListening(language: Language, onPartialResult: (String) -> Unit)
    suspend fun stopAndFinalize(): String
    fun cancel()
    fun close()
}

interface TranslationEngine {
    suspend fun initialize(paths: ExtractedModelPaths)
    suspend fun translate(text: String, direction: TranslationDirection): String
    fun close()
}
