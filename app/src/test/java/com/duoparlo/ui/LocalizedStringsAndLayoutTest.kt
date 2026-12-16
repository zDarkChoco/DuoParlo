package com.duoparlo.ui

import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.TranslationDirection
import com.duoparlo.domain.TranslatorUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizedStringsAndLayoutTest {

    @Test
    fun pushToSpeakLabelsMatchExpectedEnglishAndChineseStrings() {
        assertEquals("Push to speak", LocalizedStrings.pushToSpeak(Language.ENGLISH))
        assertEquals("按住说话", LocalizedStrings.pushToSpeak(Language.CHINESE))
    }

    @Test
    fun listeningAndTranslatingLabelsAreLocalized() {
        assertEquals("Listening...", LocalizedStrings.listening(Language.ENGLISH))
        assertEquals("正在聆听...", LocalizedStrings.listening(Language.CHINESE))
        assertEquals("Translating...", LocalizedStrings.translating(Language.ENGLISH))
        assertEquals("正在翻译...", LocalizedStrings.translating(Language.CHINESE))
    }

    @Test
    fun additionalUiLabelsAreLocalized() {
        assertEquals("English", LocalizedStrings.languageLabel(Language.ENGLISH))
        assertEquals("Chinese", LocalizedStrings.languageLabel(Language.CHINESE))
        assertEquals("English", LocalizedStrings.nativeLanguageLabel(Language.ENGLISH))
        assertEquals("中文", LocalizedStrings.nativeLanguageLabel(Language.CHINESE))
        assertEquals("Original", LocalizedStrings.youSaidLabel(Language.ENGLISH))
        assertEquals("原文", LocalizedStrings.youSaidLabel(Language.CHINESE))
        assertTrue(LocalizedStrings.idleHint(Language.ENGLISH).isNotBlank())
        assertTrue(LocalizedStrings.idleHint(Language.CHINESE).isNotBlank())
        assertTrue(LocalizedStrings.noSpeechHint(Language.ENGLISH).isNotBlank())
        assertTrue(LocalizedStrings.noSpeechHint(Language.CHINESE).isNotBlank())
        assertTrue(LocalizedStrings.speakerPrompt(Language.ENGLISH).isNotBlank())
        assertTrue(LocalizedStrings.speakerPrompt(Language.CHINESE).isNotBlank())
    }

    @Test
    fun defaultUiStateUsesUserThreeQuartersAndLocalOneQuarter() {
        val state = TranslatorUiState()
        assertEquals(SessionPhase.IDLE, state.phase)
        assertEquals(SpeakerSide.USER, state.activePane)
        assertEquals(Language.ENGLISH, state.userLanguage)
        assertEquals(Language.CHINESE, state.localLanguage)

        val spec = state.paneLayoutSpec()
        assertEquals(0.75f, spec.userWeight, 0.0001f)
        assertEquals(0.25f, spec.localWeight, 0.0001f)
        assertTrue(spec.userShowsLanguageSelector)
        assertFalse(spec.localShowsLanguageSelector)
        assertTrue(spec.userShowsTextArea)
        assertFalse(spec.localShowsTextArea)
    }

    @Test
    fun switchedActivePaneLocalUsesUserOneQuarterAndLocalThreeQuarters() {
        val state = TranslatorUiState(
            phase = SessionPhase.SWITCHED,
            activePane = SpeakerSide.LOCAL,
        )

        val spec = state.paneLayoutSpec()
        assertEquals(0.25f, spec.userWeight, 0.0001f)
        assertEquals(0.75f, spec.localWeight, 0.0001f)
        assertFalse(spec.localShowsLanguageSelector)
        assertFalse(spec.userShowsLanguageSelector)
        assertFalse(spec.userShowsTextArea)
        assertTrue(spec.localShowsTextArea)
    }

    @Test
    fun languageForSideAndDirectionHelpersFollowSwappedLanguages() {
        val swappedState = TranslatorUiState(
            userLanguage = Language.CHINESE,
            localLanguage = Language.ENGLISH,
        )
        assertEquals(Language.CHINESE, swappedState.languageFor(SpeakerSide.USER))
        assertEquals(Language.ENGLISH, swappedState.languageFor(SpeakerSide.LOCAL))
        assertEquals(Language.CHINESE, Language.ENGLISH.opposite())
        assertEquals(Language.ENGLISH, Language.CHINESE.opposite())
        assertEquals(SpeakerSide.LOCAL, SpeakerSide.USER.opposite())
        assertEquals(SpeakerSide.USER, SpeakerSide.LOCAL.opposite())
        assertEquals(
            TranslationDirection.EN_TO_ZH,
            TranslationDirection.from(Language.ENGLISH, Language.CHINESE),
        )
        assertEquals(
            TranslationDirection.ZH_TO_EN,
            TranslationDirection.from(Language.CHINESE, Language.ENGLISH),
        )
    }
}
