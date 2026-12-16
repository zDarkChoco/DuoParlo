package com.duoparlo.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.duoparlo.domain.Language
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.SpeechEngineType
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ui.components.LanguageManagerSheet
import com.duoparlo.ui.components.MicPermissionCard
import com.duoparlo.ui.components.SpeakerPane

@Composable
fun DuoParloScreen(
    uiState: TranslatorUiState,
    onStartListening: (SpeakerSide) -> Unit,
    onLockHandsFree: (SpeakerSide) -> Unit,
    onStopListening: (SpeakerSide) -> Unit,
    onSwapLanguages: () -> Unit,
    onSelectLanguagePair: (Language) -> Unit,
    onSelectSpeechEngine: (SpeechEngineType) -> Unit,
    onClearHistory: () -> Unit,
    onOpenLanguageManager: () -> Unit,
    onDismissLanguageManager: () -> Unit,
    onDownloadSpeechEngine: (SpeechEngineType) -> Unit,
    onCancelSpeechDownload: (SpeechEngineType) -> Unit,
    onDeleteSpeechEngine: (SpeechEngineType) -> Unit,
    onDownloadLanguagePack: (Language) -> Unit,
    onCancelLanguageDownload: (Language) -> Unit,
    onDeleteLanguagePack: (Language) -> Unit,
    onRequestMicPermission: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val spec = uiState.paneLayoutSpec()
    val animatedUserWeight by animateFloatAsState(
        targetValue = spec.userWeight,
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "paneSplit",
    )
    val safeUserWeight = animatedUserWeight.coerceIn(0.01f, 0.99f)
    val animatedLocalWeight = (1f - safeUserWeight).coerceIn(0.01f, 0.99f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
        ) {
            // Top: Local pane rotated 180 degrees for face-to-face reading
            SpeakerPane(
                side = SpeakerSide.LOCAL,
                uiState = uiState,
                onStartListening = onStartListening,
                onLockHandsFree = onLockHandsFree,
                onStopListening = onStopListening,
                onSwapLanguages = onSwapLanguages,
                onOpenLanguageManager = onOpenLanguageManager,
                onClearHistory = onClearHistory,
                onDismissError = onDismissError,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(animatedLocalWeight)
                    .graphicsLayer { rotationZ = 180f },
            )

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant,
            )

            // Bottom: User pane upright (contains both User & Local speaker buttons)
            SpeakerPane(
                side = SpeakerSide.USER,
                uiState = uiState,
                onStartListening = onStartListening,
                onLockHandsFree = onLockHandsFree,
                onStopListening = onStopListening,
                onSwapLanguages = onSwapLanguages,
                onOpenLanguageManager = onOpenLanguageManager,
                onClearHistory = onClearHistory,
                onDismissError = onDismissError,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(safeUserWeight),
            )
        }

        if (!uiState.hasMicPermission && !uiState.showLanguageManager) {
            MicPermissionCard(
                permissionPermanentlyDenied = uiState.permissionPermanentlyDenied,
                onRequestMicPermission = onRequestMicPermission,
                onOpenAppSettings = onOpenAppSettings,
                modifier = Modifier
                    .align(Alignment.Center)
                    .safeDrawingPadding()
                    .padding(horizontal = 20.dp),
            )
        }

        if (uiState.showLanguageManager) {
            LanguageManagerSheet(
                uiState = uiState,
                onSelectSpeechEngine = onSelectSpeechEngine,
                onDownloadSpeechEngine = onDownloadSpeechEngine,
                onCancelSpeechDownload = onCancelSpeechDownload,
                onDeleteSpeechEngine = onDeleteSpeechEngine,
                onSelectLanguagePair = onSelectLanguagePair,
                onDownloadLanguagePack = onDownloadLanguagePack,
                onCancelLanguageDownload = onCancelLanguageDownload,
                onDeleteLanguagePack = onDeleteLanguagePack,
                onDismiss = onDismissLanguageManager,
            )
        }
    }
}
