package com.duoparlo.domain

import java.io.File

enum class Language(val code: String) {
    ENGLISH("en"),
    CHINESE("zh");

    fun opposite(): Language = when (this) {
        ENGLISH -> CHINESE
        CHINESE -> ENGLISH
    }
}

enum class SpeakerSide {
    USER,
    LOCAL;

    fun opposite(): SpeakerSide = when (this) {
        USER -> LOCAL
        LOCAL -> USER
    }
}

enum class TranslationDirection(
    val source: Language,
    val target: Language,
) {
    EN_TO_ZH(Language.ENGLISH, Language.CHINESE),
    ZH_TO_EN(Language.CHINESE, Language.ENGLISH);

    companion object {
        fun from(source: Language, target: Language): TranslationDirection {
            require(source != target) { "Source and target languages must differ" }
            return when (source) {
                Language.ENGLISH -> EN_TO_ZH
                Language.CHINESE -> ZH_TO_EN
            }
        }
    }
}

enum class SessionPhase {
    IDLE,
    LISTENING,
    TRANSLATING,
    SWITCHED,
}

sealed interface ModelReadinessState {
    data class Loading(
        val progress: Float,
        val stepDescription: String,
    ) : ModelReadinessState

    data object Ready : ModelReadinessState

    data class Error(
        val message: String,
    ) : ModelReadinessState
}

data class ExtractedModelPaths(
    val sttEnDir: File,
    val sttZhDir: File,
    val mtEnZhDir: File,
    val mtZhEnDir: File,
)

data class PaneLayoutSpec(
    val userWeight: Float,
    val localWeight: Float,
    val userShowsLanguageSelector: Boolean,
    val localShowsLanguageSelector: Boolean,
    val userShowsTextArea: Boolean,
    val localShowsTextArea: Boolean,
)

data class TranslatorUiState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val activePane: SpeakerSide = SpeakerSide.USER,
    val userLanguage: Language = Language.ENGLISH,
    val localLanguage: Language = Language.CHINESE,
    val activeSpeaker: SpeakerSide? = null,
    val partialTranscript: String = "",
    val sourceTranscript: String = "",
    val translatedText: String = "",
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val modelState: ModelReadinessState = ModelReadinessState.Loading(
        progress = 0f,
        stepDescription = "Preparing offline models...",
    ),
    val hasMicPermission: Boolean = false,
    val permissionPermanentlyDenied: Boolean = false,
) {
    fun languageFor(side: SpeakerSide): Language = when (side) {
        SpeakerSide.USER -> userLanguage
        SpeakerSide.LOCAL -> localLanguage
    }

    fun paneLayoutSpec(): PaneLayoutSpec = when (activePane) {
        SpeakerSide.USER -> PaneLayoutSpec(
            userWeight = 0.75f,
            localWeight = 0.25f,
            userShowsLanguageSelector = true,
            localShowsLanguageSelector = false,
            userShowsTextArea = true,
            localShowsTextArea = false,
        )
        SpeakerSide.LOCAL -> PaneLayoutSpec(
            userWeight = 0.25f,
            localWeight = 0.75f,
            userShowsLanguageSelector = false,
            localShowsLanguageSelector = false,
            userShowsTextArea = false,
            localShowsTextArea = true,
        )
    }
}
