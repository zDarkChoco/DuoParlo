package com.duoparlo.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ModelReadinessState
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ui.theme.DuoParloColors

@Composable
fun SpeakerPane(
    side: SpeakerSide,
    uiState: TranslatorUiState,
    onPushToSpeakPressed: (SpeakerSide) -> Unit,
    onPushToSpeakReleased: (SpeakerSide) -> Unit,
    onSwapLanguages: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val spec = uiState.paneLayoutSpec()
    val language = uiState.languageFor(side)

    val isActivePane = when (side) {
        SpeakerSide.USER -> spec.userShowsTextArea
        SpeakerSide.LOCAL -> spec.localShowsTextArea
    }
    val showsLanguageSelector = when (side) {
        SpeakerSide.USER -> spec.userShowsLanguageSelector
        SpeakerSide.LOCAL -> spec.localShowsLanguageSelector
    }

    val isListeningForThisSide =
        uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == side
    val isTranslatingForThisSide =
        uiState.phase == SessionPhase.TRANSLATING && uiState.activeSpeaker == side

    val canHoldToSpeak =
        uiState.modelState is ModelReadinessState.Ready &&
            uiState.hasMicPermission &&
            (uiState.phase == SessionPhase.IDLE ||
                uiState.phase == SessionPhase.SWITCHED ||
                isListeningForThisSide)

    val canSwapLanguages =
        uiState.phase == SessionPhase.IDLE || uiState.phase == SessionPhase.SWITCHED

    val paneBackground = when (side) {
        SpeakerSide.USER -> paneColors.userPaneBackground
        SpeakerSide.LOCAL -> paneColors.localPaneBackground
    }
    val cardSurface = when (side) {
        SpeakerSide.USER -> paneColors.userCardSurface
        SpeakerSide.LOCAL -> paneColors.localCardSurface
    }
    val accentColor = when (side) {
        SpeakerSide.USER -> paneColors.userAccent
        SpeakerSide.LOCAL -> paneColors.localAccent
    }

    Surface(
        modifier = modifier.clipToBounds(),
        color = paneBackground,
    ) {
        if (!isActivePane) {
            // Inactive 1/4 pane: ONLY the single centered PushToSpeakButton localized to language.
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                PushToSpeakButton(
                    language = language,
                    side = side,
                    enabled = canHoldToSpeak,
                    isListeningForThisSide = isListeningForThisSide,
                    isTranslatingForThisSide = isTranslatingForThisSide,
                    onPressStart = { onPushToSpeakPressed(side) },
                    onPressEnd = { onPushToSpeakReleased(side) },
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (side == SpeakerSide.USER && showsLanguageSelector) {
                    LanguageSelectorBar(
                        userLanguage = uiState.userLanguage,
                        localLanguage = uiState.localLanguage,
                        enabled = canSwapLanguages,
                        onSwapLanguages = onSwapLanguages,
                    )
                }

                ActiveTranscriptCard(
                    language = language,
                    side = side,
                    uiState = uiState,
                    cardSurface = cardSurface,
                    accentColor = accentColor,
                    onDismissError = onDismissError,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )

                PushToSpeakButton(
                    language = language,
                    side = side,
                    enabled = canHoldToSpeak,
                    isListeningForThisSide = isListeningForThisSide,
                    isTranslatingForThisSide = isTranslatingForThisSide,
                    onPressStart = { onPushToSpeakPressed(side) },
                    onPressEnd = { onPushToSpeakReleased(side) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun ActiveTranscriptCard(
    language: Language,
    side: SpeakerSide,
    uiState: TranslatorUiState,
    cardSurface: androidx.compose.ui.graphics.Color,
    accentColor: androidx.compose.ui.graphics.Color,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val scrollState = rememberScrollState()

    LaunchedEffect(uiState.translatedText, uiState.sourceTranscript, uiState.phase) {
        if (uiState.phase != SessionPhase.LISTENING) {
            scrollState.scrollTo(0)
        }
    }

    LaunchedEffect(uiState.partialTranscript) {
        if (uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == side) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, paneColors.cardBorder),
        tonalElevation = 1.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            uiState.errorMessage?.let { error ->
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = error,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss error",
                            )
                        }
                    }
                }
            }

            if (uiState.phase != SessionPhase.LISTENING &&
                uiState.phase != SessionPhase.TRANSLATING &&
                !uiState.statusMessage.isNullOrBlank()
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ) {
                    Text(
                        text = uiState.statusMessage,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            when {
                uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == side -> {
                    Text(
                        text = LocalizedStrings.listening(language),
                        color = paneColors.listeningContainer,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (uiState.partialTranscript.isNotBlank()) {
                        Text(
                            text = uiState.partialTranscript,
                            color = MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.headlineMedium,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                    }
                    Text(
                        text = LocalizedStrings.speakerPrompt(language),
                        color = paneColors.mutedText,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                }

                uiState.phase == SessionPhase.TRANSLATING -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            color = accentColor,
                            strokeWidth = 3.dp,
                        )
                        Text(
                            text = LocalizedStrings.translating(language),
                            color = accentColor,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                    if (uiState.sourceTranscript.isNotBlank()) {
                        Text(
                            text = uiState.sourceTranscript,
                            color = paneColors.mutedText,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }

                uiState.translatedText.isNotBlank() -> {
                    Text(
                        text = uiState.translatedText,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.headlineMedium,
                    )
                    if (uiState.sourceTranscript.isNotBlank()) {
                        HorizontalDivider(
                            color = paneColors.cardBorder.copy(alpha = 0.7f),
                        )
                        Text(
                            text = "${LocalizedStrings.youSaidLabel(language)}: ${uiState.sourceTranscript}",
                            color = paneColors.mutedText,
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }

                else -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = LocalizedStrings.nativeLanguageLabel(language),
                            color = accentColor,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = LocalizedStrings.idleHint(language),
                            color = paneColors.mutedText,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
            }
        }
    }
}
