package com.duoparlo.domain

import java.io.File

enum class Language(
    val code: String,
    val englishName: String,
    val nativeName: String,
    val whisperCode: String,
    val senseVoiceCode: String?,
) {
    ENGLISH("en", "English", "English", "en", "en"),
    CHINESE("zh", "Chinese", "中文", "zh", "zh"),
    JAPANESE("ja", "Japanese", "日本語", "ja", "ja"),
    INDONESIAN("id", "Indonesian", "Bahasa", "id", null),
    SPANISH("es", "Spanish", "Español", "es", null),
    FRENCH("fr", "French", "Français", "fr", null),
    GERMAN("de", "German", "Deutsch", "de", null);

    val isCjkNoSpaceScript: Boolean
        get() = this == CHINESE || this == JAPANESE

    companion object {
        val downloadableLocalLanguages: List<Language> = listOf(
            CHINESE,
            JAPANESE,
            INDONESIAN,
            SPANISH,
            FRENCH,
            GERMAN,
        )

        fun fromCode(code: String): Language? = entries.firstOrNull { it.code == code }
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

data class TranslationPair(
    val source: Language,
    val target: Language,
) {
    init {
        require(source != target) { "Source and target languages must differ" }
    }

    val dirName: String
        get() = "${source.code}-${target.code}"

    val nonEnglishLanguage: Language
        get() = when {
            source == Language.ENGLISH -> target
            target == Language.ENGLISH -> source
            else -> target
        }

    fun reversed(): TranslationPair = TranslationPair(source = target, target = source)
}

enum class SpeechEngineType(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val approximateSizeMb: Int,
    val supportedLanguages: Set<Language>,
) {
    WHISPER_BASE(
        id = "whisper-base",
        displayName = "Whisper Base (Recommended)",
        subtitle = "Best for non-native English accents • Supports all languages",
        approximateSizeMb = 153,
        supportedLanguages = Language.entries.toSet(),
    ),
    SENSE_VOICE(
        id = "sense-voice",
        displayName = "SenseVoice Multilingual",
        subtitle = "Ultra-fast real-time • English, Chinese & Japanese",
        approximateSizeMb = 226,
        supportedLanguages = setOf(Language.ENGLISH, Language.CHINESE, Language.JAPANESE),
    ),
    WHISPER_TINY(
        id = "whisper-tiny",
        displayName = "Whisper Tiny (Compact)",
        subtitle = "Smallest download • Supports all languages",
        approximateSizeMb = 99,
        supportedLanguages = Language.entries.toSet(),
    );

    fun supports(language: Language): Boolean = language in supportedLanguages

    companion object {
        fun fromId(id: String): SpeechEngineType? = entries.firstOrNull { it.id == id }
    }
}

sealed interface DownloadState {
    data object NotDownloaded : DownloadState
    data class Downloading(
        val progress: Float,
        val downloadedBytes: Long,
        val totalBytes: Long,
        val detail: String,
    ) : DownloadState

    data object Downloaded : DownloadState
    data class Failed(val message: String) : DownloadState
}

data class DownloadableFileSpec(
    val url: String,
    val relativePath: String,
    val approximateBytes: Long,
)

data class LanguagePackSpec(
    val language: Language,
    val approximateSizeMb: Int,
    val enToLangRepo: String,
    val langToEnRepo: String,
) {
    val id: String get() = "lang-${language.code}"
}

data class SpeechModelPaths(
    val engineType: SpeechEngineType,
    val directory: File,
)

enum class SessionPhase {
    IDLE,
    LISTENING,
    TRANSLATING,
    SWITCHED,
}

data class ConversationTurn(
    val id: Long,
    val speakerSide: SpeakerSide,
    val sourceLanguage: Language,
    val targetLanguage: Language,
    val sourceText: String,
    val translatedText: String,
)

data class PaneLayoutSpec(
    val userWeight: Float,
    val localWeight: Float,
    val userExpanded: Boolean,
    val localExpanded: Boolean,
    val userShowsLanguageBar: Boolean,
    val localShowsLanguageBar: Boolean,
)

data class TranslatorUiState(
    val phase: SessionPhase = SessionPhase.IDLE,
    val activePane: SpeakerSide = SpeakerSide.USER,
    val userLanguage: Language = Language.ENGLISH,
    val localLanguage: Language = Language.CHINESE,
    val activeSpeaker: SpeakerSide? = null,
    val isHandsFreeLocked: Boolean = false,
    val audioLevel: Float = 0f,
    val partialTranscript: String = "",
    val liveTranslatedText: String = "",
    val isLiveTranslating: Boolean = false,
    val history: List<ConversationTurn> = emptyList(),
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val hasMicPermission: Boolean = false,
    val permissionPermanentlyDenied: Boolean = false,
    val selectedSpeechEngine: SpeechEngineType = SpeechEngineType.WHISPER_BASE,
    val speechDownloads: Map<SpeechEngineType, DownloadState> = SpeechEngineType.entries.associateWith {
        DownloadState.NotDownloaded
    },
    val languageDownloads: Map<Language, DownloadState> = Language.downloadableLocalLanguages.associateWith {
        DownloadState.NotDownloaded
    },
    val showLanguageManager: Boolean = false,
    val totalStorageBytes: Long = 0L,
) {
    fun languageFor(side: SpeakerSide): Language = when (side) {
        SpeakerSide.USER -> userLanguage
        SpeakerSide.LOCAL -> localLanguage
    }

    val activeNonEnglishLanguage: Language
        get() = if (userLanguage == Language.ENGLISH) localLanguage else userLanguage

    val downloadedLanguages: Set<Language>
        get() = languageDownloads.filterValues { it is DownloadState.Downloaded }.keys

    val downloadedSpeechEngines: Set<SpeechEngineType>
        get() = speechDownloads.filterValues { it is DownloadState.Downloaded }.keys

    fun resolvedSpeechEngineFor(language: Language): SpeechEngineType? {
        if (selectedSpeechEngine in downloadedSpeechEngines && selectedSpeechEngine.supports(language)) {
            return selectedSpeechEngine
        }
        return SpeechEngineType.entries.firstOrNull { engine ->
            engine in downloadedSpeechEngines && engine.supports(language)
        }
    }

    fun isActivePairReady(): Boolean {
        val pairDownloaded = activeNonEnglishLanguage in downloadedLanguages
        val userSttReady = resolvedSpeechEngineFor(userLanguage) != null
        val localSttReady = resolvedSpeechEngineFor(localLanguage) != null
        return pairDownloaded && userSttReady && localSttReady
    }

    fun missingRequirementMessage(): String? {
        val pairDownloaded = activeNonEnglishLanguage in downloadedLanguages
        val userStt = resolvedSpeechEngineFor(userLanguage)
        val localStt = resolvedSpeechEngineFor(localLanguage)
        return when {
            downloadedSpeechEngines.isEmpty() && !pairDownloaded ->
                "Download a Speech Engine and ${activeNonEnglishLanguage.englishName} pack to start translating offline."
            userStt == null || localStt == null -> {
                val missingLang = if (userStt == null) userLanguage else localLanguage
                "Download Whisper Base (or Tiny) to recognize ${missingLang.englishName} offline."
            }
            !pairDownloaded ->
                "Download the ${activeNonEnglishLanguage.englishName} translation pack to translate offline."
            else -> null
        }
    }

    fun paneLayoutSpec(): PaneLayoutSpec = when (activePane) {
        SpeakerSide.USER -> PaneLayoutSpec(
            userWeight = 0.75f,
            localWeight = 0.25f,
            userExpanded = true,
            localExpanded = false,
            userShowsLanguageBar = true,
            localShowsLanguageBar = false,
        )
        SpeakerSide.LOCAL -> PaneLayoutSpec(
            userWeight = 0.25f,
            localWeight = 0.75f,
            userExpanded = false,
            localExpanded = true,
            userShowsLanguageBar = false,
            localShowsLanguageBar = false,
        )
    }
}
