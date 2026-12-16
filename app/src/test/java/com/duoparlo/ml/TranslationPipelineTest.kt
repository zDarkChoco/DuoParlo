package com.duoparlo.ml

import com.duoparlo.domain.ExtractedModelPaths
import com.duoparlo.domain.Language
import com.duoparlo.domain.TranslationDirection
import com.duoparlo.ml.mt.MarianTokenizer
import com.duoparlo.ml.mt.OpusMtTranslator
import com.duoparlo.ml.mt.SentencePieceModelParser
import com.duoparlo.ml.stt.VoskTranscriptParser
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class TranslationPipelineTest {

    private fun resolveModelsBaseDir(): File {
        val candidates = listOf(
            File("src/main/assets/models"),
            File("app/src/main/assets/models"),
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("Could not find downloaded models directory from ${File(".").absolutePath}")
    }

    private fun testModelPaths(): ExtractedModelPaths {
        val base = resolveModelsBaseDir()
        return ExtractedModelPaths(
            sttEnDir = File(base, "stt"),
            sttZhDir = File(base, "stt"),
            mtEnZhDir = File(base, "mt/en-zh"),
            mtZhEnDir = File(base, "mt/zh-en"),
        )
    }

    @Test
    fun voskTranscriptParserExtractsAndNormalizes() {
        assertEquals(
            "hello world",
            VoskTranscriptParser.extractPartial("""{"partial": "hello world"}"""),
        )
        assertEquals("", VoskTranscriptParser.extractPartial(""))
        assertEquals("", VoskTranscriptParser.extractPartial("not json"))

        val rawChinese = VoskTranscriptParser.extractFinalText("""{"text": "你 好   世 界"}""")
        assertEquals("你 好   世 界", rawChinese)
        assertEquals(
            "你好世界",
            VoskTranscriptParser.normalizeTranscript(rawChinese, Language.CHINESE),
        )
        assertEquals(
            "你好 hello 世界",
            VoskTranscriptParser.normalizeTranscript("你 好  hello  世 界", Language.CHINESE),
        )
        assertEquals(
            "hello world",
            VoskTranscriptParser.normalizeTranscript("  hello   world  ", Language.ENGLISH),
        )
    }

    @Test
    fun sentencePieceModelParserParsesBothModels() {
        val paths = testModelPaths()
        val enZhPieces = SentencePieceModelParser.parse(File(paths.mtEnZhDir, "source.spm"))
        val zhEnPieces = SentencePieceModelParser.parse(File(paths.mtZhEnDir, "source.spm"))

        assertEquals(32_000, enZhPieces.size)
        assertEquals(32_000, zhEnPieces.size)

        assertEquals("<unk>", enZhPieces[0].piece)
        assertEquals(SentencePieceModelParser.PieceType.UNKNOWN, enZhPieces[0].type)
        assertEquals("</s>", enZhPieces[2].piece)
        assertEquals(SentencePieceModelParser.PieceType.CONTROL, enZhPieces[2].type)
        assertTrue(enZhPieces.any { it.type == SentencePieceModelParser.PieceType.NORMAL && it.score < 0f })
        assertTrue(zhEnPieces.any { it.type == SentencePieceModelParser.PieceType.NORMAL && it.score < 0f })
    }

    @Test
    fun marianTokenizerEncodesWithPrefixAndDecodesCleanly() {
        val paths = testModelPaths()
        val enZhTokenizer = MarianTokenizer(paths.mtEnZhDir)
        val zhEnTokenizer = MarianTokenizer(paths.mtZhEnDir)

        val enEncoded = enZhTokenizer.encode("Hello, how are you?", TranslationDirection.EN_TO_ZH)
        assertTrue(enEncoded.size > 2)
        assertEquals(5, enEncoded.first())
        assertEquals(0, enEncoded.last())

        val zhEncoded = zhEnTokenizer.encode("你好，谢谢你。", TranslationDirection.ZH_TO_EN)
        assertTrue(zhEncoded.size > 2)
        assertNotEquals(5, zhEncoded.first())
        assertEquals(0, zhEncoded.last())

        assertEquals(0, enZhTokenizer.encode("   ", TranslationDirection.EN_TO_ZH).size)

        // Consecutive unknown characters collapse into a single <unk> (ID 1)
        val unkEncoded = enZhTokenizer.encode("\uD83E\uDD84\uD83E\uDD84\uD83E\uDD84", TranslationDirection.EN_TO_ZH)
        val unkCount = unkEncoded.count { it == 1 }
        assertEquals(1, unkCount)

        // Decoding strips <pad>, </s>, >>cmn_Hans<<, and cleans CJK spacing
        val decodedZh = enZhTokenizer.decode(
            listOf(65_000, 5, 5359, 2, 143, 7581, 25, 0),
            Language.CHINESE,
        )
        assertFalse(decodedZh.contains("cmn_Hans"))
        assertFalse(decodedZh.contains("</s>"))
        assertFalse(decodedZh.contains("<pad>"))
        assertTrue(decodedZh.contains(Regex("[\\u4e00-\\u9fff]")))
    }

    @Test
    fun opusMtTranslatorTranslatesEnglishToChinese() = runBlocking {
        val translator = OpusMtTranslator()
        try {
            translator.initialize(testModelPaths())

            val greeting = translator.translate("Hello, how are you?", TranslationDirection.EN_TO_ZH)
            assertTrue("Expected non-blank Chinese output, got '$greeting'", greeting.isNotBlank())
            assertTrue(
                "Expected CJK characters in '$greeting'",
                greeting.contains(Regex("[\\u4e00-\\u9fff]")),
            )

            val question = translator.translate("Where is the train station?", TranslationDirection.EN_TO_ZH)
            assertTrue("Expected non-blank Chinese output, got '$question'", question.isNotBlank())
            assertTrue(
                "Expected CJK characters in '$question'",
                question.contains(Regex("[\\u4e00-\\u9fff]")),
            )
        } finally {
            translator.close()
        }
    }

    @Test
    fun opusMtTranslatorTranslatesChineseToEnglish() = runBlocking {
        val translator = OpusMtTranslator()
        try {
            translator.initialize(testModelPaths())

            val thanks = translator.translate("你好，谢谢你。", TranslationDirection.ZH_TO_EN)
            assertTrue("Expected non-blank English output, got '$thanks'", thanks.isNotBlank())
            assertTrue(
                "Expected ASCII letters in '$thanks'",
                thanks.contains(Regex("[A-Za-z]")),
            )

            val restroom = translator.translate("请问洗手间在哪里？", TranslationDirection.ZH_TO_EN)
            assertTrue("Expected non-blank English output, got '$restroom'", restroom.isNotBlank())
            assertTrue(
                "Expected ASCII letters in '$restroom'",
                restroom.contains(Regex("[A-Za-z]")),
            )
        } finally {
            translator.close()
        }
    }

    @Test
    fun opusMtTranslatorHandlesBlankInputAndDirectionSwapping() = runBlocking {
        val translator = OpusMtTranslator()
        try {
            translator.initialize(testModelPaths())

            assertEquals("", translator.translate("", TranslationDirection.EN_TO_ZH))
            assertEquals("", translator.translate("   \n\t  ", TranslationDirection.ZH_TO_EN))

            val zh = translator.translate("Hello, how are you?", TranslationDirection.EN_TO_ZH)
            assertTrue(zh.contains(Regex("[\\u4e00-\\u9fff]")))

            val en = translator.translate("你好，谢谢你。", TranslationDirection.ZH_TO_EN)
            assertTrue(en.contains(Regex("[A-Za-z]")))

            val zhAgain = translator.translate("Where is the train station?", TranslationDirection.EN_TO_ZH)
            assertTrue(zhAgain.contains(Regex("[\\u4e00-\\u9fff]")))
        } finally {
            translator.close()
        }
    }
}
