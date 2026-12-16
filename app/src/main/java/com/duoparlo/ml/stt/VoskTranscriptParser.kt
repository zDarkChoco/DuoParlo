package com.duoparlo.ml.stt

import com.duoparlo.domain.Language
import org.json.JSONObject

object VoskTranscriptParser {

    private val CJK_INNER_SPACE_REGEX = Regex("(?<=[\\u4e00-\\u9fff])\\s+(?=[\\u4e00-\\u9fff])")
    private val MULTI_SPACE_REGEX = Regex("\\s+")

    fun extractPartial(json: String): String {
        if (json.isBlank()) return ""
        return try {
            JSONObject(json).optString("partial", "").trim()
        } catch (_: Throwable) {
            ""
        }
    }

    fun extractFinalText(json: String): String {
        if (json.isBlank()) return ""
        return try {
            JSONObject(json).optString("text", "").trim()
        } catch (_: Throwable) {
            ""
        }
    }

    fun normalizeTranscript(text: String, language: Language): String {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return ""
        return when (language) {
            Language.ENGLISH -> MULTI_SPACE_REGEX.replace(trimmed, " ").trim()
            Language.CHINESE -> {
                val noInnerCjkSpaces = CJK_INNER_SPACE_REGEX.replace(trimmed, "")
                MULTI_SPACE_REGEX.replace(noInnerCjkSpaces, " ").trim()
            }
        }
    }
}
