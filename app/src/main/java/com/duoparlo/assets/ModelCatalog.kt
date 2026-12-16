package com.duoparlo.assets

import com.duoparlo.domain.DownloadableFileSpec
import com.duoparlo.domain.Language
import com.duoparlo.domain.LanguagePackSpec
import com.duoparlo.domain.SpeechEngineType

object ModelCatalog {

    private const val HF_BASE = "https://huggingface.co"

    val languagePacks: List<LanguagePackSpec> = listOf(
        LanguagePackSpec(
            language = Language.CHINESE,
            approximateSizeMb = 220,
            enToLangRepo = "Xenova/opus-mt-en-zh",
            langToEnRepo = "Xenova/opus-mt-zh-en",
        ),
        LanguagePackSpec(
            language = Language.JAPANESE,
            approximateSizeMb = 195,
            enToLangRepo = "Xenova/opus-mt-en-jap",
            langToEnRepo = "Xenova/opus-mt-ja-en",
        ),
        LanguagePackSpec(
            language = Language.INDONESIAN,
            approximateSizeMb = 198,
            enToLangRepo = "Xenova/opus-mt-en-id",
            langToEnRepo = "Xenova/opus-mt-id-en",
        ),
        LanguagePackSpec(
            language = Language.SPANISH,
            approximateSizeMb = 220,
            enToLangRepo = "Xenova/opus-mt-en-es",
            langToEnRepo = "Xenova/opus-mt-es-en",
        ),
        LanguagePackSpec(
            language = Language.FRENCH,
            approximateSizeMb = 208,
            enToLangRepo = "Xenova/opus-mt-en-fr",
            langToEnRepo = "Xenova/opus-mt-fr-en",
        ),
        LanguagePackSpec(
            language = Language.GERMAN,
            approximateSizeMb = 205,
            enToLangRepo = "Xenova/opus-mt-en-de",
            langToEnRepo = "Xenova/opus-mt-de-en",
        ),
    )

    fun languagePackFor(language: Language): LanguagePackSpec? =
        languagePacks.firstOrNull { it.language == language }

    fun speechEngineFiles(engine: SpeechEngineType): List<DownloadableFileSpec> = when (engine) {
        SpeechEngineType.WHISPER_BASE -> {
            val base = "$HF_BASE/csukuangfj/sherpa-onnx-whisper-base/resolve/main"
            listOf(
                DownloadableFileSpec(
                    url = "$base/base-encoder.int8.onnx",
                    relativePath = "encoder.int8.onnx",
                    approximateBytes = 29_120_534L,
                ),
                DownloadableFileSpec(
                    url = "$base/base-decoder.int8.onnx",
                    relativePath = "decoder.int8.onnx",
                    approximateBytes = 130_672_026L,
                ),
                DownloadableFileSpec(
                    url = "$base/base-tokens.txt",
                    relativePath = "tokens.txt",
                    approximateBytes = 816_730L,
                ),
            )
        }

        SpeechEngineType.SENSE_VOICE -> {
            val base = "$HF_BASE/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2025-09-09/resolve/main"
            listOf(
                DownloadableFileSpec(
                    url = "$base/model.int8.onnx",
                    relativePath = "model.int8.onnx",
                    approximateBytes = 237_115_547L,
                ),
                DownloadableFileSpec(
                    url = "$base/tokens.txt",
                    relativePath = "tokens.txt",
                    approximateBytes = 315_894L,
                ),
            )
        }

        SpeechEngineType.WHISPER_TINY -> {
            val base = "$HF_BASE/csukuangfj/sherpa-onnx-whisper-tiny/resolve/main"
            listOf(
                DownloadableFileSpec(
                    url = "$base/tiny-encoder.int8.onnx",
                    relativePath = "encoder.int8.onnx",
                    approximateBytes = 12_937_772L,
                ),
                DownloadableFileSpec(
                    url = "$base/tiny-decoder.int8.onnx",
                    relativePath = "decoder.int8.onnx",
                    approximateBytes = 89_855_401L,
                ),
                DownloadableFileSpec(
                    url = "$base/tiny-tokens.txt",
                    relativePath = "tokens.txt",
                    approximateBytes = 816_730L,
                ),
            )
        }
    }

    fun translationDirectionFiles(repo: String): List<DownloadableFileSpec> {
        val base = "$HF_BASE/$repo/resolve/main"
        return listOf(
            DownloadableFileSpec(
                url = "$base/onnx/encoder_model_quantized.onnx",
                relativePath = "encoder_model_quantized.onnx",
                approximateBytes = 51_000_000L,
            ),
            DownloadableFileSpec(
                url = "$base/onnx/decoder_model_merged_quantized.onnx",
                relativePath = "decoder_model_merged_quantized.onnx",
                approximateBytes = 58_000_000L,
            ),
            DownloadableFileSpec(
                url = "$base/source.spm",
                relativePath = "source.spm",
                approximateBytes = 800_000L,
            ),
            DownloadableFileSpec(
                url = "$base/vocab.json",
                relativePath = "vocab.json",
                approximateBytes = 1_650_000L,
            ),
            DownloadableFileSpec(
                url = "$base/config.json",
                relativePath = "config.json",
                approximateBytes = 1_500L,
            ),
        )
    }
}
