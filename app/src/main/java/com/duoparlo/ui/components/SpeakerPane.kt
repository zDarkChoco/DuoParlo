package com.duoparlo.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.duoparlo.domain.ConversationTurn
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ui.theme.DuoParloColors

@Composable
fun SpeakerPane(
    side: SpeakerSide,
    uiState: TranslatorUiState,
    onSwapLanguages: () -> Unit,
    onOpenLanguageManager: () -> Unit,
    onClearHistory: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val spec = uiState.paneLayoutSpec()
    val language = uiState.languageFor(side)
    val isExpanded = when (side) {
        SpeakerSide.USER -> spec.userExpanded
        SpeakerSide.LOCAL -> spec.localExpanded
    }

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

    val canModifyControls =
        uiState.phase == SessionPhase.IDLE || uiState.phase == SessionPhase.SWITCHED

    Surface(
        modifier = modifier.clipToBounds(),
        color = paneBackground,
    ) {
        when (side) {
            SpeakerSide.USER -> {
                if (!isExpanded) {
                    // Collapsed 1/4 User display pane above the permanent bottom dock:
                    // shows compact live preview or latest turn while Local pane is expanded 3/4.
                    CompactPanePreview(
                        viewerSide = SpeakerSide.USER,
                        language = language,
                        uiState = uiState,
                        cardSurface = cardSurface,
                        accentColor = accentColor,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
                    )
                } else {
                    // Expanded 3/4 User pane: language bar + scrollable history & realtime translation
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (spec.userShowsLanguageBar) {
                            LanguageSelectorBar(
                                userLanguage = uiState.userLanguage,
                                localLanguage = uiState.localLanguage,
                                enabled = canModifyControls,
                                isPairReady = uiState.isActivePairReady(),
                                hasHistory = uiState.history.isNotEmpty(),
                                onSwapLanguages = onSwapLanguages,
                                onOpenLanguageManager = onOpenLanguageManager,
                                onClearHistory = onClearHistory,
                            )
                        }

                        ConversationFeedCard(
                            side = SpeakerSide.USER,
                            language = language,
                            uiState = uiState,
                            cardSurface = cardSurface,
                            accentColor = accentColor,
                            onOpenLanguageManager = onOpenLanguageManager,
                            onDismissError = onDismissError,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        )
                    }
                }
            }

            SpeakerSide.LOCAL -> {
                // Local pane (rotated 180°): NEVER shows language selector or buttons.
                if (!isExpanded) {
                    CompactPanePreview(
                        viewerSide = SpeakerSide.LOCAL,
                        language = language,
                        uiState = uiState,
                        cardSurface = cardSurface,
                        accentColor = accentColor,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                } else {
                    ConversationFeedCard(
                        side = SpeakerSide.LOCAL,
                        language = language,
                        uiState = uiState,
                        cardSurface = cardSurface,
                        accentColor = accentColor,
                        onOpenLanguageManager = onOpenLanguageManager,
                        onDismissError = onDismissError,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactPanePreview(
    viewerSide: SpeakerSide,
    language: Language,
    uiState: TranslatorUiState,
    cardSurface: Color,
    accentColor: Color,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val latestTurn = uiState.history.lastOrNull()
    val otherSideSpeaking =
        uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == viewerSide.opposite()
    val liveTranslationForViewer = if (otherSideSpeaking) uiState.liveTranslatedText else ""

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(16.dp),
        color = cardSurface,
        border = BorderStroke(1.dp, paneColors.cardBorder),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.Start,
        ) {
            when {
                liveTranslationForViewer.isNotBlank() -> {
                    Text(
                        text = LocalizedStrings.liveTranslationLabel(language),
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = liveTranslationForViewer,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                otherSideSpeaking -> {
                    val speakingLang = uiState.languageFor(viewerSide.opposite())
                    Text(
                        text = LocalizedStrings.listening(speakingLang),
                        style = MaterialTheme.typography.labelMedium,
                        color = paneColors.listeningContainer,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = uiState.partialTranscript.ifBlank {
                            LocalizedStrings.localWaitingHint(language)
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = paneColors.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                uiState.phase == SessionPhase.TRANSLATING -> {
                    Text(
                        text = LocalizedStrings.translating(language),
                        style = MaterialTheme.typography.titleMedium,
                        color = accentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                latestTurn != null -> {
                    val textForViewer = if (latestTurn.speakerSide != viewerSide) {
                        latestTurn.translatedText
                    } else {
                        latestTurn.sourceText
                    }
                    Text(
                        text = LocalizedStrings.nativeLanguageLabel(language),
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = textForViewer,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                else -> {
                    Text(
                        text = LocalizedStrings.nativeLanguageLabel(language),
                        style = MaterialTheme.typography.labelMedium,
                        color = accentColor,
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = LocalizedStrings.localWaitingHint(language),
                        style = MaterialTheme.typography.titleMedium,
                        color = paneColors.mutedText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun ConversationFeedCard(
    side: SpeakerSide,
    language: Language,
    uiState: TranslatorUiState,
    cardSurface: Color,
    accentColor: Color,
    onOpenLanguageManager: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val listState = rememberLazyListState()

    val showLiveListeningCard =
        uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == side
    val showTranslatingCard = uiState.phase == SessionPhase.TRANSLATING

    val totalItems = uiState.history.size +
        (if (showLiveListeningCard) 1 else 0) +
        (if (showTranslatingCard) 1 else 0)

    LaunchedEffect(
        totalItems,
        uiState.partialTranscript,
        uiState.liveTranslatedText,
        uiState.phase,
    ) {
        if (totalItems > 0) {
            listState.animateScrollToItem(totalItems - 1)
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
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Error banner (User pane only)
            if (side == SpeakerSide.USER && uiState.errorMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = uiState.errorMessage,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        IconButton(onClick = onDismissError, modifier = Modifier.size(32.dp)) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Dismiss error",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            // Missing model prompt on User pane
            val missingMessage = uiState.missingRequirementMessage()
            if (side == SpeakerSide.USER && missingMessage != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = missingMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Button(onClick = onOpenLanguageManager) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                            Text("Download Offline Models")
                        }
                    }
                }
            }

            // Status hint pill (e.g., "No speech detected")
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
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            if (totalItems == 0) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = LocalizedStrings.nativeLanguageLabel(language),
                            color = accentColor,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            text = if (side == SpeakerSide.USER) {
                                LocalizedStrings.idleHint(language)
                            } else {
                                LocalizedStrings.localWaitingHint(language)
                            },
                            color = paneColors.mutedText,
                            style = MaterialTheme.typography.titleLarge,
                        )
                    }
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentPadding = PaddingValues(vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    itemsIndexed(
                        items = uiState.history,
                        key = { _, turn -> turn.id },
                    ) { index, turn ->
                        val isLatest = index == uiState.history.lastIndex &&
                            !showLiveListeningCard &&
                            !showTranslatingCard
                        ConversationTurnCard(
                            viewerSide = side,
                            viewerLanguage = language,
                            turn = turn,
                            isLatest = isLatest,
                        )
                    }

                    if (showLiveListeningCard) {
                        item(key = "live-listening") {
                            LiveListeningCard(
                                side = side,
                                speakingLanguage = language,
                                targetLanguage = uiState.languageFor(side.opposite()),
                                partialTranscript = uiState.partialTranscript,
                                liveTranslatedText = uiState.liveTranslatedText,
                                isLiveTranslating = uiState.isLiveTranslating,
                                isHandsFreeLocked = uiState.isHandsFreeLocked,
                                audioLevel = uiState.audioLevel,
                            )
                        }
                    }

                    if (showTranslatingCard) {
                        item(key = "translating-now") {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(20.dp),
                                            color = accentColor,
                                            strokeWidth = 2.5.dp,
                                        )
                                        Text(
                                            text = LocalizedStrings.translating(language),
                                            color = accentColor,
                                            style = MaterialTheme.typography.titleMedium,
                                        )
                                    }
                                    if (uiState.partialTranscript.isNotBlank()) {
                                        Text(
                                            text = uiState.partialTranscript,
                                            color = paneColors.mutedText,
                                            style = MaterialTheme.typography.bodyLarge,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConversationTurnCard(
    viewerSide: SpeakerSide,
    viewerLanguage: Language,
    turn: ConversationTurn,
    isLatest: Boolean,
) {
    val paneColors = DuoParloColors.pane
    val isAddressedToViewer = turn.speakerSide != viewerSide

    // Primary text is always in the viewer's language if available (for incoming turns,
    // that's the translation; for outgoing turns on User screen, highlight the translation
    // alongside what the speaker said so both previous and new translations are clear!).
    val primaryText = if (isAddressedToViewer) turn.translatedText else turn.translatedText
    val secondaryText = turn.sourceText

    val containerColor = when {
        isLatest && isAddressedToViewer -> when (viewerSide) {
            SpeakerSide.USER -> paneColors.userAccentContainer.copy(alpha = 0.55f)
            SpeakerSide.LOCAL -> paneColors.localAccentContainer.copy(alpha = 0.65f)
        }
        isLatest -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f)
        else -> MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
    }

    val badgeColor = when (turn.speakerSide) {
        SpeakerSide.USER -> paneColors.userAccent
        SpeakerSide.LOCAL -> paneColors.localAccent
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        border = if (isLatest) BorderStroke(1.dp, badgeColor.copy(alpha = 0.35f)) else null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${turn.sourceLanguage.nativeName} → ${turn.targetLanguage.nativeName}",
                style = MaterialTheme.typography.labelMedium,
                color = badgeColor,
                fontWeight = FontWeight.SemiBold,
            )

            Text(
                text = primaryText,
                color = MaterialTheme.colorScheme.onSurface,
                style = if (isLatest) {
                    MaterialTheme.typography.headlineMedium
                } else {
                    MaterialTheme.typography.titleLarge
                },
            )

            HorizontalDivider(color = paneColors.cardBorder.copy(alpha = 0.5f))

            Text(
                text = "${LocalizedStrings.youSaidLabel(viewerLanguage)}: $secondaryText",
                color = paneColors.mutedText,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun LiveListeningCard(
    side: SpeakerSide,
    speakingLanguage: Language,
    targetLanguage: Language,
    partialTranscript: String,
    liveTranslatedText: String,
    isLiveTranslating: Boolean,
    isHandsFreeLocked: Boolean,
    audioLevel: Float,
) {
    val paneColors = DuoParloColors.pane
    val animatedLevel by animateFloatAsState(
        targetValue = audioLevel.coerceIn(0.06f, 1f),
        animationSpec = tween(durationMillis = 80),
        label = "liveAudioMeter",
    )

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = paneColors.listeningContainer.copy(alpha = 0.09f),
        border = BorderStroke(1.5.dp, paneColors.listeningContainer.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = paneColors.listeningContainer,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = LocalizedStrings.listening(speakingLanguage),
                        color = paneColors.listeningContainer,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                if (side == SpeakerSide.USER) {
                    Text(
                        text = if (isHandsFreeLocked) {
                            LocalizedStrings.tapToStop(speakingLanguage)
                        } else {
                            LocalizedStrings.releaseToFinish(speakingLanguage)
                        },
                        color = paneColors.mutedText,
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }

            // Live audio energy meter
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(paneColors.listeningContainer.copy(alpha = 0.18f)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedLevel)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(paneColors.listeningContainer),
                )
            }

            // Real-time recognized speech
            if (partialTranscript.isNotBlank()) {
                Text(
                    text = partialTranscript,
                    color = MaterialTheme.colorScheme.onSurface,
                    style = if (side == SpeakerSide.LOCAL) {
                        MaterialTheme.typography.headlineMedium
                    } else {
                        MaterialTheme.typography.titleLarge
                    },
                )
            } else {
                Text(
                    text = LocalizedStrings.speakerPrompt(speakingLanguage),
                    color = paneColors.mutedText,
                    style = MaterialTheme.typography.bodyLarge,
                )
            }

            // Real-time live translation (prominently shown on User screen while speaking,
            // and subtly shown on Local screen too)
            if (liveTranslatedText.isNotBlank() || isLiveTranslating) {
                HorizontalDivider(color = paneColors.cardBorder.copy(alpha = 0.6f))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${LocalizedStrings.liveTranslationLabel(speakingLanguage)} (${targetLanguage.nativeName})",
                        color = paneColors.userAccent,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    if (isLiveTranslating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(12.dp),
                            strokeWidth = 1.8.dp,
                            color = paneColors.userAccent,
                        )
                    }
                }
                if (liveTranslatedText.isNotBlank()) {
                    Text(
                        text = liveTranslatedText,
                        color = MaterialTheme.colorScheme.onSurface,
                        style = if (side == SpeakerSide.USER) {
                            MaterialTheme.typography.headlineMedium
                        } else {
                            MaterialTheme.typography.bodyLarge
                        },
                    )
                }
            }
        }
    }
}
