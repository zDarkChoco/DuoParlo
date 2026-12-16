package com.duoparlo.domain

object LocalizedStrings {
    fun pushToSpeak(language: Language): String = when (language) {
        Language.ENGLISH -> "Push to speak"
        Language.CHINESE -> "按住说话"
    }

    fun listening(language: Language): String = when (language) {
        Language.ENGLISH -> "Listening..."
        Language.CHINESE -> "正在聆听..."
    }

    fun translating(language: Language): String = when (language) {
        Language.ENGLISH -> "Translating..."
        Language.CHINESE -> "正在翻译..."
    }

    fun languageLabel(language: Language): String = when (language) {
        Language.ENGLISH -> "English"
        Language.CHINESE -> "Chinese"
    }

    fun nativeLanguageLabel(language: Language): String = when (language) {
        Language.ENGLISH -> "English"
        Language.CHINESE -> "中文"
    }

    fun idleHint(language: Language): String = when (language) {
        Language.ENGLISH -> "Hold the button below to speak"
        Language.CHINESE -> "按住下方按钮开始说话"
    }

    fun noSpeechHint(language: Language): String = when (language) {
        Language.ENGLISH -> "No speech detected. Hold while speaking."
        Language.CHINESE -> "未检测到语音，请按住说话。"
    }

    fun speakerPrompt(language: Language): String = when (language) {
        Language.ENGLISH -> "Release when finished"
        Language.CHINESE -> "说完后松开"
    }

    fun youSaidLabel(language: Language): String = when (language) {
        Language.ENGLISH -> "Original"
        Language.CHINESE -> "原文"
    }
}
