package com.duoparlo.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duoparlo.assets.HttpModelDownloadRepository
import com.duoparlo.domain.Language
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ml.mt.OpusMtTranslator
import com.duoparlo.ml.stt.SherpaOnnxSpeechRecognizerEngine
import kotlinx.coroutines.flow.StateFlow

class DuoParloViewModel(application: Application) : AndroidViewModel(application) {

    private val modelRepository = HttpModelDownloadRepository(application.applicationContext)
    private val speechEngine = SherpaOnnxSpeechRecognizerEngine()
    private val translationEngine = OpusMtTranslator()
    private val stateMachine = TranslatorStateMachine(
        modelRepository = modelRepository,
        speechEngine = speechEngine,
        translationEngine = translationEngine,
        scope = viewModelScope,
    )

    val uiState: StateFlow<TranslatorUiState> = stateMachine.uiState

    init {
        modelRepository.refreshInstalledStates()
    }

    fun onStartListening(side: SpeakerSide) = stateMachine.onStartListening(side)

    fun onLockHandsFree(side: SpeakerSide) = stateMachine.onLockHandsFree(side)

    fun onStopListening(side: SpeakerSide) = stateMachine.onStopListening(side)

    fun onSwapLanguages() = stateMachine.onSwapLanguages()

    fun onSelectLanguagePair(nonEnglishLanguage: Language) =
        stateMachine.onSelectLanguagePair(nonEnglishLanguage)

    fun onSelectSpeechEngine(engine: SpeechEngineType) =
        stateMachine.onSelectSpeechEngine(engine)

    fun onClearHistory() = stateMachine.onClearHistory()

    fun onOpenLanguageManager() = stateMachine.onOpenLanguageManager()

    fun onDismissLanguageManager() = stateMachine.onDismissLanguageManager()

    fun onDownloadSpeechEngine(engine: SpeechEngineType) =
        stateMachine.onDownloadSpeechEngine(engine)

    fun onCancelSpeechDownload(engine: SpeechEngineType) =
        stateMachine.onCancelSpeechDownload(engine)

    fun onDeleteSpeechEngine(engine: SpeechEngineType) =
        stateMachine.onDeleteSpeechEngine(engine)

    fun onDownloadLanguagePack(language: Language) =
        stateMachine.onDownloadLanguagePack(language)

    fun onCancelLanguageDownload(language: Language) =
        stateMachine.onCancelLanguageDownload(language)

    fun onDeleteLanguagePack(language: Language) =
        stateMachine.onDeleteLanguagePack(language)

    fun onMicPermissionResult(granted: Boolean, permanentlyDenied: Boolean = false) =
        stateMachine.onMicPermissionResult(granted, permanentlyDenied)

    fun onDismissError() = stateMachine.onDismissError()

    override fun onCleared() {
        super.onCleared()
        runCatching { speechEngine.cancel() }
        runCatching { speechEngine.close() }
        runCatching { translationEngine.close() }
    }
}
