package com.duoparlo.ui

import com.duoparlo.domain.DownloadState
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ReleaseGestureAction
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakButtonGesturePolicy
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.TranslationPair
import com.duoparlo.domain.TranslatorUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalizedStringsAndLayoutTest {

    @Test
    fun pushToSpeakAndTapHoldLabelsAreLocalizedAcrossLanguages() {
        assertEquals("Push to speak", LocalizedStrings.pushToSpeak(Language.ENGLISH))
        assertEquals("按住说话", LocalizedStrings.pushToSpeak(Language.CHINESE))
        assertEquals("Tap to stop", LocalizedStrings.tapToStop(Language.ENGLISH))
        assertEquals("点击停止", LocalizedStrings.tapToStop(Language.CHINESE))

        for (lang in Language.entries) {
            assertTrue(LocalizedStrings.pushToSpeak(lang).isNotBlank())
            assertTrue(LocalizedStrings.holdOrTapToSpeak(lang).isNotBlank())
            assertTrue(LocalizedStrings.tapToStop(lang).isNotBlank())
            assertTrue(LocalizedStrings.releaseToFinish(lang).isNotBlank())
            assertTrue(LocalizedStrings.listening(lang).isNotBlank())
            assertTrue(LocalizedStrings.translating(lang).isNotBlank())
            assertTrue(LocalizedStrings.liveTranslationLabel(lang).isNotBlank())
            assertTrue(LocalizedStrings.idleHint(lang).isNotBlank())
            assertTrue(LocalizedStrings.noSpeechHint(lang).isNotBlank())
        }
    }

    @Test
    fun speakButtonGesturePolicyClassifiesTapVsHoldAccurately() {
        // Quick tap (< 350ms) locks hands-free mode
        assertEquals(
            ReleaseGestureAction.LOCK_HANDS_FREE,
            SpeakButtonGesturePolicy.classifyRelease(
                wasAlreadyListeningOnDown = false,
                heldDurationMs = 120L,
                wasCancelled = false,
            ),
        )

        // Long press (>= 350ms) stops listening on release
        assertEquals(
            ReleaseGestureAction.STOP_LISTENING,
            SpeakButtonGesturePolicy.classifyRelease(
                wasAlreadyListeningOnDown = false,
                heldDurationMs = 350L,
                wasCancelled = false,
            ),
        )
        assertEquals(
            ReleaseGestureAction.STOP_LISTENING,
            SpeakButtonGesturePolicy.classifyRelease(
                wasAlreadyListeningOnDown = false,
                heldDurationMs = 1500L,
                wasCancelled = false,
            ),
        )

        // Second tap while already listening ALWAYS stops even if quick
        assertEquals(
            ReleaseGestureAction.STOP_LISTENING,
            SpeakButtonGesturePolicy.classifyRelease(
                wasAlreadyListeningOnDown = true,
                heldDurationMs = 80L,
                wasCancelled = false,
            ),
        )

        // Cancelled gesture while holding stops cleanly
        assertEquals(
            ReleaseGestureAction.STOP_LISTENING,
            SpeakButtonGesturePolicy.classifyRelease(
                wasAlreadyListeningOnDown = false,
                heldDurationMs = 100L,
                wasCancelled = true,
            ),
        )
    }

    @Test
    fun paneLayoutSpecMatchesThreeQuarterSplitAndNeverShowsLocalLanguageBar() {
        val userActive = TranslatorUiState()
        assertEquals(SessionPhase.IDLE, userActive.phase)
        assertEquals(SpeakerSide.USER, userActive.activePane)

        val userSpec = userActive.paneLayoutSpec()
        assertEquals(0.75f, userSpec.userWeight, 0.0001f)
        assertEquals(0.25f, userSpec.localWeight, 0.0001f)
        assertTrue(userSpec.userExpanded)
        assertFalse(userSpec.localExpanded)
        assertTrue(userSpec.userShowsLanguageBar)
        assertFalse(userSpec.localShowsLanguageBar)

        val localActive = TranslatorUiState(
            phase = SessionPhase.SWITCHED,
            activePane = SpeakerSide.LOCAL,
        )
        val localSpec = localActive.paneLayoutSpec()
        assertEquals(0.25f, localSpec.userWeight, 0.0001f)
        assertEquals(0.75f, localSpec.localWeight, 0.0001f)
        assertFalse(localSpec.userExpanded)
        assertTrue(localSpec.localExpanded)
        assertFalse(localSpec.userShowsLanguageBar)
        assertFalse(localSpec.localShowsLanguageBar)
    }

    @Test
    fun speechEngineResolutionRespectsLanguageSupport() {
        // SenseVoice supports EN, ZH, JA but not Spanish
        val senseVoiceOnly = TranslatorUiState(
            userLanguage = Language.ENGLISH,
            localLanguage = Language.SPANISH,
            selectedSpeechEngine = SpeechEngineType.SENSE_VOICE,
            speechDownloads = mapOf(
                SpeechEngineType.SENSE_VOICE to DownloadState.Downloaded,
                SpeechEngineType.WHISPER_BASE to DownloadState.NotDownloaded,
                SpeechEngineType.WHISPER_TINY to DownloadState.NotDownloaded,
            ),
            languageDownloads = mapOf(
                Language.SPANISH to DownloadState.Downloaded,
            ),
        )
        assertEquals(SpeechEngineType.SENSE_VOICE, senseVoiceOnly.resolvedSpeechEngineFor(Language.ENGLISH))
        assertNull(senseVoiceOnly.resolvedSpeechEngineFor(Language.SPANISH))
        assertFalse(senseVoiceOnly.isActivePairReady())

        // Adding Whisper Base makes Spanish ready via automatic fallback
        val withWhisper = senseVoiceOnly.copy(
            speechDownloads = senseVoiceOnly.speechDownloads +
                (SpeechEngineType.WHISPER_BASE to DownloadState.Downloaded),
        )
        assertEquals(SpeechEngineType.SENSE_VOICE, withWhisper.resolvedSpeechEngineFor(Language.ENGLISH))
        assertEquals(SpeechEngineType.WHISPER_BASE, withWhisper.resolvedSpeechEngineFor(Language.SPANISH))
        assertTrue(withWhisper.isActivePairReady())
    }

    @Test
    fun translationPairHelpersWorkForAllLanguages() {
        val enToJa = TranslationPair(Language.ENGLISH, Language.JAPANESE)
        assertEquals("en-ja", enToJa.dirName)
        assertEquals(Language.JAPANESE, enToJa.nonEnglishLanguage)
        assertEquals(TranslationPair(Language.JAPANESE, Language.ENGLISH), enToJa.reversed())
    }
}
