package com.duoparlo.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.duoparlo.domain.Language
import com.duoparlo.domain.LocalizedStrings
import com.duoparlo.domain.SpeakerSide
import com.duoparlo.ui.theme.DuoParloColors

@Composable
fun PushToSpeakButton(
    language: Language,
    side: SpeakerSide,
    enabled: Boolean,
    isListeningForThisSide: Boolean,
    isTranslatingForThisSide: Boolean,
    onPressStart: () -> Unit,
    onPressEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val paneColors = DuoParloColors.pane
    val currentOnPressStart by rememberUpdatedState(onPressStart)
    val currentOnPressEnd by rememberUpdatedState(onPressEnd)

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
        label = "pushToSpeakContainer",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 180),
        label = "pushToSpeakContent",
    )

    val label = when {
        isListeningForThisSide -> LocalizedStrings.listening(language)
        isTranslatingForThisSide -> LocalizedStrings.translating(language)
        else -> LocalizedStrings.pushToSpeak(language)
    }

    val pulseScale: Float
    val pulseAlpha: Float
    if (isListeningForThisSide) {
        val infiniteTransition = rememberInfiniteTransition(label = "micPulse")
        val animatedScale by infiniteTransition.animateFloat(
            initialValue = 1.0f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "micPulseScale",
        )
        val animatedAlpha by infiniteTransition.animateFloat(
            initialValue = 0.45f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 650, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "micPulseAlpha",
        )
        pulseScale = animatedScale
        pulseAlpha = animatedAlpha
    } else {
        pulseScale = 1f
        pulseAlpha = 0f
    }

    Box(
        modifier = modifier,
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier
                .widthIn(min = 216.dp, max = 360.dp)
                .heightIn(min = 56.dp)
                .graphicsLayer {
                    scaleX = pulseScale
                    scaleY = pulseScale
                }
                .semantics {
                    contentDescription = label
                }
                .pointerInput(enabled, side) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        currentOnPressStart()
                        try {
                            waitForUpOrCancellation()
                        } finally {
                            currentOnPressEnd()
                        }
                    }
                },
            shape = CircleShape,
            color = containerColor,
            contentColor = contentColor,
            border = if (isListeningForThisSide) {
                BorderStroke(3.dp, paneColors.listeningHalo.copy(alpha = pulseAlpha))
            } else {
                null
            },
            shadowElevation = if (enabled || isListeningForThisSide) 4.dp else 0.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    isListeningForThisSide -> {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    isTranslatingForThisSide -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            color = contentColor,
                            strokeWidth = 2.5.dp,
                        )
                    }
                    else -> {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
