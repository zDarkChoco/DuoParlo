package com.duoparlo.ml.stt

import com.duoparlo.domain.Language

object TranscriptCleaner {

    private val SPECIAL_TOKEN_REGEX = Regex("<\\|[^|]+\\|>")
    private val BRACKET_NOISE_REGEX = Regex(
        "\\[(?:BLANK_AUDIO|MUSIC|APPLAUSE|LAUGHTER|SILENCE|NOISE|INAUDIBLE)[^\\]]*]|" +
            "\\((?:music|applause|laughter|silence|blank audio|inaudible)[^)]*\\)",
        RegexOption.IGNORE_CASE,
    )
    private val MULTI_SPACE_REGEX = Regex("\\s+")
    private val CJK_INNER_SPACE_REGEX =
        Regex("(?<=[\\u3040-\\u30ff\\u3400-\\u9fff])\\s+(?=[\\u3040-\\u30ff\\u3400-\\u9fff])")
    private val SPACE_BEFORE_CJK_PUNCT_REGEX =
        Regex("\\s+(?=[，。！？；：、）」》】”’])")

    fun clean(rawText: String, language: Language): String {
        if (rawText.isBlank()) return ""
        var text = SPECIAL_TOKEN_REGEX.replace(rawText, " ")
        text = BRACKET_NOISE_REGEX.replace(text, " ")
        text = MULTI_SPACE_REGEX.replace(text, " ").trim()
        if (text.isEmpty()) return ""

        if (language.isCjkNoSpaceScript) {
            text = CJK_INNER_SPACE_REGEX.replace(text, "")
            text = SPACE_BEFORE_CJK_PUNCT_REGEX.replace(text, "")
            text = MULTI_SPACE_REGEX.replace(text, " ").trim()
        }
        return text
    }
}
