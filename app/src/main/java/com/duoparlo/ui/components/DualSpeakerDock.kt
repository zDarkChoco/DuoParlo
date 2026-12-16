package com.duoparlo.ui.components

import android.os.SystemClock
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.ReleaseGestureAction
import com.duoparlo.domain.SessionPhase
import com.duoparlo.domain.SpeakButtonGesturePolicy
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.domain.TranslatorUiState
import com.duoparlo.ui.theme.DuoParloColors

/**
 * Dual-speaker control dock placed on the User side so the User can trigger
 * both their own speech and the Local person's speech without requiring the Local
 * person to touch the device.
 *
 * Each button supports BOTH:
 * - Quick tap (< 350 ms): locks microphone hands-free; tap again to stop.
 * - Press & hold (>= 350 ms): listens while held; release to finish.
 */
@Composable
fun DualSpeakerDock(
    uiState: TranslatorUiState,
    onStartListening: (SpeakerSide) -> Unit,
    onLockHandsFree: (SpeakerSide) -> Unit,
    onStopListening: (SpeakerSide) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DualModeSpeakButton(
            side = SpeakerSide.USER,
            roleBadge = "You",
            language = uiState.userLanguage,
            uiState = uiState,
            onStartListening = { onStartListening(SpeakerSide.USER) },
            onLockHandsFree = { onLockHandsFree(SpeakerSide.USER) },
            onStopListening = { onStopListening(SpeakerSide.USER) },
            modifier = Modifier.weight(1f),
        )
        DualModeSpeakButton(
            side = SpeakerSide.LOCAL,
            roleBadge = "Local",
            language = uiState.localLanguage,
            uiState = uiState,
            onStartListening = { onStartListening(SpeakerSide.LOCAL) },
            onLockHandsFree = { onLockHandsFree(SpeakerSide.LOCAL) },
            onStopListening = { onStopListening(SpeakerSide.LOCAL) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DualModeSpeakButton(
    side: SpeakerSide,
    roleBadge: String,
    language: Language,
    uiState: TranslatorUiState,
    onStartListening: () -> Unit,
    onLockHandsFree: () -> Unit,
    onStopListening: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val isListeningForThisSide =
        uiState.phase == SessionPhase.LISTENING && uiState.activeSpeaker == side
    val isTranslatingForThisSide =
        uiState.phase == SessionPhase.TRANSLATING && uiState.activeSpeaker == side
    val isLockedForThisSide = isListeningForThisSide && uiState.isHandsFreeLocked

    val enabled = uiState.hasMicPermission &&
        (uiState.phase == SessionPhase.IDLE ||
            uiState.phase == SessionPhase.SWITCHED ||
            isListeningForThisSide)

    val currentOnStart by rememberUpdatedState(onStartListening)
    val currentOnLock by rememberUpdatedState(onLockHandsFree)
    val currentOnStop by rememberUpdatedState(onStopListening)
    val currentIsLocked by rememberUpdatedState(isLockedForThisSide)

    val idleContainerColor = when (side) {
        SpeakerSide.USER -> paneColors.userAccent
        SpeakerSide.LOCAL -> paneColors.localAccent
    }
    val idleContentColor = when (side) {
        SpeakerSide.USER -> paneColors.onUserAccent
        SpeakerSide.LOCAL -> paneColors.onLocalAccent
    }

    val targetContainerColor = when {
        isListeningForThisSide -> paneColors.listeningContainer
        isTranslatingForThisSide -> paneColors.translatingContainer
        enabled -> idleContainerColor
        else -> paneColors.disabledButtonContainer
    }
    val targetContentColor = when {
        isListeningForThisSide -> paneColors.onListeningContainer
        isTranslatingForThisSide -> paneColors.onTranslatingContainer
        enabled -> idleContentColor
        else -> paneColors.disabledButtonContent
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 180),
        label = "speakBtnContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 180),
        label = "speakBtnContent",
    )

    val primaryLabel = "$roleBadge • ${language.englishName}"
    val secondaryLabel = when {
        isLockedForThisSide -> LocalizedStrings.tapToStop(language)
        isListeningForThisSide -> LocalizedStrings.releaseToFinish(language)
        isTranslatingForThisSide -> LocalizedStrings.translating(language)
        else -> LocalizedStrings.holdOrTapToSpeak(language)
    }

    val pulseScale: Float
    val pulseAlpha: Float
    if (isListeningForThisSide) {
        val infiniteTransition = rememberInfiniteTransition(label = "dockMicPulse")
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.03f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dockMicPulseScale",
        )
        val animatedAlpha by infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "dockMicPulseAlpha",
        )
        pulseScale = animatedScale
        pulseAlpha = animatedAlpha
    } else {
        pulseScale = 1f
        pulseAlpha = 0f
    }

    val animatedAudioLevel by animateFloatAsState(
        targetValue = if (isListeningForThisSide) uiState.audioLevel.coerceIn(0.08f, 1f) else 0f,
        animationSpec = tween(durationMillis = 90),
        label = "btnAudioLevel",
    )

    Surface(
        modifier = modifier
            .heightIn(min = 66.dp)
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
            }
            .semantics {
                contentDescription = "$primaryLabel. $secondaryLabel"
            }
            .pointerInput(enabled, side) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    val lockedOnDown = currentIsLocked
                    val downTimeMs = SystemClock.uptimeMillis()

                    if (!lockedOnDown) {
                        currentOnStart()
                    }

                    val upChange = waitForUpOrCancellation()
                    val heldDurationMs = SystemClock.uptimeMillis() - downTimeMs
                    val action = SpeakButtonGesturePolicy.classifyRelease(
                        wasHandsFreeLockedOnDown = lockedOnDown,
                        heldDurationMs = heldDurationMs,
                        wasCancelled = upChange == null,
                    )
                    when (action) {
                        ReleaseGestureAction.LOCK_HANDS_FREE -> currentOnLock()
                        ReleaseGestureAction.STOP_LISTENING -> currentOnStop()
                    }
                }
            },
        shape = RoundedCornerShape(22.dp),
        color = containerColor,
        contentColor = contentColor,
        border = if (isListeningForThisSide) {
            BorderStroke(2.5.dp, paneColors.listeningHalo.copy(alpha = pulseAlpha))
        } else {
            null
        },
        shadowElevation = if (enabled || isListeningForThisSide) 4.dp else 0.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    isLockedForThisSide -> {
                        Icon(
                            imageVector = Icons.Rounded.Stop,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    isListeningForThisSide -> {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    isTranslatingForThisSide -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            color = contentColor,
                            strokeWidth = 2.dp,
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                Text(
                    text = primaryLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Text(
                text = secondaryLabel,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.88f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )

            if (isListeningForThisSide) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(contentColor.copy(alpha = 0.25f)),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(animatedAudioLevel)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(contentColor),
                    )
                }
            }
        }
    }
}
