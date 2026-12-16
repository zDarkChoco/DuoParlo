package com.duoparlo.domain

object LocalizedStrings {
    fun holdOrTapToSpeak(language: Language): String = when (language) {
        Language.ENGLISH -> "Hold or tap"
        Language.CHINESE -> "按住或点击说话"
        Language.JAPANESE -> "長押し・タップ"
        Language.INDONESIAN -> "Tahan / ketuk"
        Language.SPANISH -> "Mantén o toca"
        Language.FRENCH -> "Maintenir / toucher"
        Language.GERMAN -> "Halten / tippen"
    }

    fun pushToSpeak(language: Language): String = when (language) {
        Language.ENGLISH -> "Push to speak"
        Language.CHINESE -> "按住说话"
        Language.JAPANESE -> "押して話す"
        Language.INDONESIAN -> "Tekan untuk bicara"
        Language.SPANISH -> "Pulsa para hablar"
        Language.FRENCH -> "Appuyer pour parler"
        Language.GERMAN -> "Zum Sprechen drücken"
    }

    fun tapToStop(language: Language): String = when (language) {
        Language.ENGLISH -> "Tap to stop"
        Language.CHINESE -> "点击停止"
        Language.JAPANESE -> "タップで停止"
        Language.INDONESIAN -> "Ketuk berhenti"
        Language.SPANISH -> "Toca para parar"
        Language.FRENCH -> "Toucher pour arrêter"
        Language.GERMAN -> "Zum Stoppen tippen"
    }

    fun releaseToFinish(language: Language): String = when (language) {
        Language.ENGLISH -> "Release to send"
        Language.CHINESE -> "松开发送"
        Language.JAPANESE -> "離して翻訳"
        Language.INDONESIAN -> "Lepas untuk kirim"
        Language.SPANISH -> "Suelta para enviar"
        Language.FRENCH -> "Relâcher pour envoyer"
        Language.GERMAN -> "Loslassen zum Senden"
    }

    fun listening(language: Language): String = when (language) {
        Language.ENGLISH -> "Listening..."
        Language.CHINESE -> "正在聆听..."
        Language.JAPANESE -> "聞いています..."
        Language.INDONESIAN -> "Mendengarkan..."
        Language.SPANISH -> "Escuchando..."
        Language.FRENCH -> "Écoute..."
        Language.GERMAN -> "Hört zu..."
    }

    fun translating(language: Language): String = when (language) {
        Language.ENGLISH -> "Translating..."
        Language.CHINESE -> "正在翻译..."
        Language.JAPANESE -> "翻訳中..."
        Language.INDONESIAN -> "Menerjemahkan..."
        Language.SPANISH -> "Traduciendo..."
        Language.FRENCH -> "Traduction..."
        Language.GERMAN -> "Übersetze..."
    }

    fun liveTranslationLabel(language: Language): String = when (language) {
        Language.ENGLISH -> "Live translation"
        Language.CHINESE -> "实时翻译"
        Language.JAPANESE -> "リアルタイム翻訳"
        Language.INDONESIAN -> "Terjemahan langsung"
        Language.SPANISH -> "Traducción en vivo"
        Language.FRENCH -> "Traduction en direct"
        Language.GERMAN -> "Live-Übersetzung"
    }

    fun languageLabel(language: Language): String = language.englishName

    fun nativeLanguageLabel(language: Language): String = language.nativeName

    fun idleHint(language: Language): String = when (language) {
        Language.ENGLISH -> "Tap or hold a speaker button below to start"
        Language.CHINESE -> "点击或按住下方按钮开始对话"
        Language.JAPANESE -> "下のボタンをタップまたは長押ししてください"
        Language.INDONESIAN -> "Ketuk atau tahan tombol di bawah untuk mulai"
        Language.SPANISH -> "Toca o mantén un botón abajo para hablar"
        Language.FRENCH -> "Touchez ou maintenez un bouton ci-dessous"
        Language.GERMAN -> "Unten tippen oder halten zum Sprechen"
    }

    fun localWaitingHint(language: Language): String = when (language) {
        Language.ENGLISH -> "Ready for conversation"
        Language.CHINESE -> "准备就绪"
        Language.JAPANESE -> "会話の準備ができました"
        Language.INDONESIAN -> "Siap untuk percakapan"
        Language.SPANISH -> "Listo para conversar"
        Language.FRENCH -> "Prêt pour la conversation"
        Language.GERMAN -> "Bereit zum Gespräch"
    }

    fun noSpeechHint(language: Language): String = when (language) {
        Language.ENGLISH -> "No speech detected. Speak clearly closer to the mic."
        Language.CHINESE -> "未检测到语音，请靠近麦克风清晰说话。"
        Language.JAPANESE -> "音声が検出されませんでした。もう一度お試しください。"
        Language.INDONESIAN -> "Suara tidak terdeteksi. Coba bicara lebih jelas."
        Language.SPANISH -> "No se detectó voz. Habla más cerca del micrófono."
        Language.FRENCH -> "Aucune voix détectée. Parlez plus près du micro."
        Language.GERMAN -> "Keine Sprache erkannt. Bitte deutlicher sprechen."
    }

    fun speakerPrompt(language: Language): String = when (language) {
        Language.ENGLISH -> "Release when finished, or tap to stop"
        Language.CHINESE -> "说完后松开或点击停止"
        Language.JAPANESE -> "話し終えたら離すかタップしてください"
        Language.INDONESIAN -> "Lepas atau ketuk saat selesai"
        Language.SPANISH -> "Suelta o toca al terminar"
        Language.FRENCH -> "Relâchez ou touchez quand vous avez fini"
        Language.GERMAN -> "Loslassen oder tippen wenn fertig"
    }

    fun youSaidLabel(language: Language): String = when (language) {
        Language.ENGLISH -> "Original"
        Language.CHINESE -> "原文"
        Language.JAPANESE -> "原文"
        Language.INDONESIAN -> "Asli"
        Language.SPANISH -> "Original"
        Language.FRENCH -> "Original"
        Language.GERMAN -> "Original"
    }
}
