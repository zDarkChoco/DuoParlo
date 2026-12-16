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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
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
import kotlinx.coroutines.CancellationException

/**
 * Permanent dual-speaker control dock pinned to the bottom of the User side.
 * Because it lives outside the animated 3/4 <-> 1/4 split panes and has a fixed height,
 * the buttons NEVER shift position or dispose mid-gesture when panes switch.
 *
 * Each button supports BOTH:
 * - Quick tap (< 350 ms): locks microphone hands-free; tap once more to stop.
 * - Press & hold (>= 350 ms): listens while held (even if thumb drifts slightly); release to stop.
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

    val currentEnabled by rememberUpdatedState(enabled)
    val currentIsListening by rememberUpdatedState(isListeningForThisSide)
    val currentIsLocked by rememberUpdatedState(isLockedForThisSide)
    val currentOnStart by rememberUpdatedState(onStartListening)
    val currentOnLock by rememberUpdatedState(onLockHandsFree)
    val currentOnStop by rememberUpdatedState(onStopListening)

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
            targetValue = 1.025f,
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
            .height(74.dp)
            .graphicsLayer {
                scaleX = pulseScale
                scaleY = pulseScale
            }
            .semantics {
                contentDescription = "$primaryLabel. $secondaryLabel"
            }
            // Key ONLY on `side` so pointerInput is NEVER restarted mid-gesture!
            .pointerInput(side) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!currentEnabled) return@awaitEachGesture

                    val pointerId = down.id
                    val wasListeningOnDown = currentIsListening
                    val downTimeMs = SystemClock.uptimeMillis()

                    if (!wasListeningOnDown) {
                        currentOnStart()
                    }

                    var wasCancelled = false
                    try {
                        // Track this pointer until the finger physically lifts off the screen,
                        // regardless of minor thumb drift outside the button edges.
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Main)
                            val change = event.changes.firstOrNull { it.id == pointerId }
                            if (change == null) {
                                wasCancelled = true
                                break
                            }
                            if (!change.pressed) {
                                break
                            }
                        }
                    } catch (ce: CancellationException) {
                        if (!wasListeningOnDown && !currentIsLocked) {
                            currentOnStop()
                        }
                        throw ce
                    }

                    val heldDurationMs = SystemClock.uptimeMillis() - downTimeMs
                    val action = SpeakButtonGesturePolicy.classifyRelease(
                        wasAlreadyListeningOnDown = wasListeningOnDown,
                        heldDurationMs = heldDurationMs,
                        wasCancelled = wasCancelled,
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
            verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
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

            // Always reserve the 4dp slot so the button never shifts height when listening starts
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .height(4.dp)
                    .alpha(if (isListeningForThisSide) 1f else 0f)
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
