package com.duoparlo.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.duoparlo.assets.AndroidModelAssetManager
import com.duoparlo.domain.ModelReadinessState
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ml.mt.OpusMtTranslator
import com.duoparlo.ml.stt.VoskSpeechRecognizerEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class DuoParloViewModel(application: Application) : AndroidViewModel(application) {

    private val assetManager = AndroidModelAssetManager(application.applicationContext)
    private val speechEngine = VoskSpeechRecognizerEngine()
    private val translationEngine = OpusMtTranslator()
    private val stateMachine = TranslatorStateMachine(
        speechEngine = speechEngine,
        translationEngine = translationEngine,
        scope = viewModelScope,
    )

    val uiState: StateFlow<TranslatorUiState> = stateMachine.uiState

    private var modelSetupJob: Job? = null

    @Volatile
    private var enginesInitializing: Boolean = false

    init {
        viewModelScope.launch {
            assetManager.progress.collect { assetState ->
                when (assetState) {
                    is ModelReadinessState.Loading -> {
                        if (!enginesInitializing) {
                            stateMachine.onModelStateChanged(
                                assetState.copy(
                                    progress = (assetState.progress * 0.8f).coerceIn(0f, 0.8f),
                                )
                            )
                        }
                    }

                    is ModelReadinessState.Ready -> {
                        // Delay Ready until both engines are initialized and initial language is preloaded.
                    }

                    is ModelReadinessState.Error -> {
                        if (!enginesInitializing) {
                            stateMachine.onModelStateChanged(assetState)
                        }
                    }
                }
            }
        }
        startModelSetup()
    }

    fun startModelSetup() {
        if (uiState.value.modelState is ModelReadinessState.Ready) return
        if (modelSetupJob?.isActive == true) return

        enginesInitializing = false
        stateMachine.onModelStateChanged(
            ModelReadinessState.Loading(
                progress = 0f,
                stepDescription = "Preparing offline models...",
            )
        )

        modelSetupJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                val paths = assetManager.ensureModelsExtracted()
                enginesInitializing = true

                stateMachine.onModelStateChanged(
                    ModelReadinessState.Loading(
                        progress = 0.85f,
                        stepDescription = "Initializing speech engine...",
                    )
                )
                speechEngine.initialize(paths)

                stateMachine.onModelStateChanged(
                    ModelReadinessState.Loading(
                        progress = 0.92f,
                        stepDescription = "Initializing offline translator...",
                    )
                )
                translationEngine.initialize(paths)

                stateMachine.onModelStateChanged(
                    ModelReadinessState.Loading(
                        progress = 0.97f,
                        stepDescription = "Loading initial speech model...",
                    )
                )
                val initialLanguage = uiState.value.languageFor(uiState.value.activePane)
                speechEngine.preloadLanguage(initialLanguage)

                stateMachine.onModelStateChanged(ModelReadinessState.Ready)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                enginesInitializing = false
                stateMachine.onModelStateChanged(
                    ModelReadinessState.Error(
                        message = e.message?.takeIf { it.isNotBlank() }
                            ?: "Failed to prepare offline models",
                    )
                )
            }
        }
    }

    fun retryModelSetup() {
        if (uiState.value.modelState is ModelReadinessState.Ready) return
        if (modelSetupJob?.isActive == true) return
        startModelSetup()
    }

    fun onPushToSpeakPressed(side: SpeakerSide) {
        stateMachine.onPushToSpeakPressed(side)
    }

    fun onPushToSpeakReleased(side: SpeakerSide) {
        stateMachine.onPushToSpeakReleased(side)
    }

    fun onSwapLanguages() {
        stateMachine.onSwapLanguages()
    }

    fun onMicPermissionResult(granted: Boolean, permanentlyDenied: Boolean = false) {
        stateMachine.onMicPermissionResult(granted, permanentlyDenied)
    }

    fun onDismissError() {
        stateMachine.onDismissError()
    }

    override fun onCleared() {
        super.onCleared()
        modelSetupJob?.cancel()
        runCatching { speechEngine.cancel() }
        runCatching { speechEngine.close() }
        runCatching { translationEngine.close() }
    }
}
