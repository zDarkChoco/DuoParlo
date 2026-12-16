package com.duoparlo.ml

import com.duoparlo.assets.ModelCatalog
import com.duoparlo.audio.AudioPreprocessor
import com.duoparlo.domain.Language
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.TranslationPair
import com.duoparlo.ml.mt.MarianTokenizer
import com.duoparlo.ml.mt.OpusMtTranslator
import com.duoparlo.ml.mt.SentencePieceModelParser
import com.duoparlo.ml.stt.TranscriptCleaner
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.sin

class TranslationPipelineTest {

    private fun resolveTestModelsBaseDir(): File {
        val candidates = listOf(
            File("../.test-models"),
            File(".test-models"),
            File("src/main/assets/models"),
            File("app/src/main/assets/models"),
        )
        return candidates.firstOrNull { File(it, "mt/en-zh/config.json").isFile }
            ?: error("Could not find test models directory from ${File(".").absolutePath}. Run bash scripts/download_models.sh")
    }

    @Test
    fun transcriptCleanerStripsSherpaTagsAndNormalizesCjkSpaces() {
        assertEquals(
            "Hello, how are you?",
            TranscriptCleaner.clean("<|en|><|NEUTRAL|><|Speech|><|withitn|> Hello, how are you?", Language.ENGLISH),
        )
        assertEquals(
            "",
            TranscriptCleaner.clean("[BLANK_AUDIO] (music)", Language.ENGLISH),
        )
        assertEquals(
            "你好世界。",
            TranscriptCleaner.clean("<|zh|><|Speech|> 你 好 世 界 。", Language.CHINESE),
        )
        assertEquals(
            "こんにちは世界",
            TranscriptCleaner.clean("こ ん に ち は 世 界", Language.JAPANESE),
        )
    }

    @Test
    fun audioPreprocessorNormalizesQuietSpeechAndFiltersSilence() {
        val silence = FloatArray(16_000) { 0.0002f }
        assertFalse(AudioPreprocessor.hasSpeechEnergy(silence))
        assertEquals(0, AudioPreprocessor.normalizeAndTrim(silence).size)

        // Quiet 440Hz tone in the middle of silence
        val quietSpeech = FloatArray(32_000) { i ->
            if (i in 8_000 until 24_000) {
                (0.05 * sin(2.0 * Math.PI * 440.0 * i / 16_000.0)).toFloat()
            } else {
                0f
            }
        }
        assertTrue(AudioPreprocessor.hasSpeechEnergy(quietSpeech))
        val processed = AudioPreprocessor.normalizeAndTrim(quietSpeech)
        assertTrue("Expected silence trimmed, got ${processed.size}", processed.size < quietSpeech.size)
        val peak = processed.maxOf { kotlin.math.abs(it) }
        assertTrue("Expected quiet signal boosted, peak=$peak", peak > 0.15f)
    }

    @Test
    fun modelCatalogCoversAllDownloadableSpeechEnginesAndLanguages() {
        for (engine in SpeechEngineType.entries) {
            val files = ModelCatalog.speechEngineFiles(engine)
            assertTrue("Expected files for $engine", files.isNotEmpty())
            assertTrue(files.all { it.url.startsWith("https://huggingface.co/") })
            assertTrue(files.any { it.relativePath == "tokens.txt" })
        }

        assertEquals(6, ModelCatalog.languagePacks.size)
        for (pack in ModelCatalog.languagePacks) {
            val forward = ModelCatalog.translationDirectionFiles(pack.enToLangRepo)
            val reverse = ModelCatalog.translationDirectionFiles(pack.langToEnRepo)
            assertEquals(5, forward.size)
            assertEquals(5, reverse.size)
        }
    }

    @Test
    fun sentencePieceModelParserParsesBothModels() {
        val base = resolveTestModelsBaseDir()
        val enZhPieces = SentencePieceModelParser.parse(File(base, "mt/en-zh/source.spm"))
        val zhEnPieces = SentencePieceModelParser.parse(File(base, "mt/zh-en/source.spm"))

        assertEquals(32_000, enZhPieces.size)
        assertEquals(32_000, zhEnPieces.size)
        assertEquals("<unk>", enZhPieces[0].piece)
        assertEquals(SentencePieceModelParser.PieceType.UNKNOWN, enZhPieces[0].type)
        assertEquals("</s>", enZhPieces[2].piece)
        assertEquals(SentencePieceModelParser.PieceType.CONTROL, enZhPieces[2].type)
    }

    @Test
    fun marianTokenizerEncodesWithPrefixAndDecodesCleanly() {
        val base = resolveTestModelsBaseDir()
        val enZhTokenizer = MarianTokenizer(File(base, "mt/en-zh"))
        val zhEnTokenizer = MarianTokenizer(File(base, "mt/zh-en"))

        val enToZh = TranslationPair(Language.ENGLISH, Language.CHINESE)
        val zhToEn = TranslationPair(Language.CHINESE, Language.ENGLISH)

        val enEncoded = enZhTokenizer.encode("Hello, how are you?", enToZh)
        assertTrue(enEncoded.size > 2)
        assertEquals(5, enEncoded.first())
        assertEquals(0, enEncoded.last())

        val zhEncoded = zhEnTokenizer.encode("你好，谢谢你。", zhToEn)
        assertTrue(zhEncoded.size > 2)
        assertNotEquals(5, zhEncoded.first())
        assertEquals(0, zhEncoded.last())

        val decodedZh = enZhTokenizer.decode(
            listOf(65_000, 5, 5359, 2, 143, 7581, 25, 0),
            Language.CHINESE,
        )
        assertFalse(decodedZh.contains("cmn_Hans"))
        assertTrue(decodedZh.contains(Regex("[\\u4e00-\\u9fff]")))
    }

    @Test
    fun opusMtTranslatorTranslatesEnglishAndChineseBidirectionally() = runBlocking {
        val base = resolveTestModelsBaseDir()
        val enZhDir = File(base, "mt/en-zh")
        val zhEnDir = File(base, "mt/zh-en")
        val enToZh = TranslationPair(Language.ENGLISH, Language.CHINESE)
        val zhToEn = TranslationPair(Language.CHINESE, Language.ENGLISH)

        val translator = OpusMtTranslator()
        try {
            assertEquals("", translator.translate("", enToZh, enZhDir))

            val greetingZh = translator.translate("Hello, how are you?", enToZh, enZhDir)
            assertTrue("Expected Chinese characters in '$greetingZh'", greetingZh.contains(Regex("[\\u4e00-\\u9fff]")))

            val thanksEn = translator.translate("你好，谢谢你。", zhToEn, zhEnDir)
            assertTrue("Expected English letters in '$thanksEn'", thanksEn.contains(Regex("[A-Za-z]")))

            val stationZh = translator.translate("Where is the train station?", enToZh, enZhDir)
            assertTrue("Expected Chinese characters in '$stationZh'", stationZh.contains(Regex("[\\u4e00-\\u9fff]")))
        } finally {
            translator.close()
        }
    }
}
