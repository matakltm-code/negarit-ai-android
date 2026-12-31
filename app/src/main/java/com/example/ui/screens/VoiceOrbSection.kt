package com.example.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import com.example.engine.SttSource
import com.example.model.FeatureGateState
import com.example.model.VoicePipelineState
import com.example.ui.VoiceHubUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText

@Composable
fun VoiceOrbSection(
    uiState: VoiceHubUiState,
    featureGates: FeatureGateState,
    isVoiceServiceRunning: Boolean,
    audioDb: Float = -60f,
    isVadOpen: Boolean = false,
    vadThresholdDb: Int = -32,
    onMicOrbClick: () -> Unit,
    onKillPipeline: () -> Unit,
    onGrantMicPermission: () -> Unit,
    onNavigateToModels: () -> Unit,
    modifier: Modifier = Modifier
) {
    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        cornerRadius = 24.dp,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Pipeline state + Live/Simulated badge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val stateColor = when (uiState.pipelineState) {
                    is VoicePipelineState.Error -> MaterialTheme.colorScheme.error
                    is VoicePipelineState.Done -> MaterialTheme.colorScheme.primary
                    VoicePipelineState.AwaitingConfirm -> MaterialTheme.colorScheme.secondary
                    VoicePipelineState.Idle -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.primary
                }
                val stateContainer = when (uiState.pipelineState) {
                    is VoicePipelineState.Error -> MaterialTheme.colorScheme.errorContainer
                    is VoicePipelineState.Done -> MaterialTheme.colorScheme.primaryContainer
                    VoicePipelineState.AwaitingConfirm -> MaterialTheme.colorScheme.secondaryContainer
                    VoicePipelineState.Idle -> MaterialTheme.colorScheme.surfaceContainerHigh
                    else -> MaterialTheme.colorScheme.primaryContainer
                }
                StatusPill(
                    text = uiState.pipelineState.label,
                    containerColor = stateContainer,
                    contentColor = stateColor,
                    borderColor = stateColor.copy(alpha = 0.45f)
                )
                val displayedSource = if (uiState.isListening) {
                    uiState.sttSource
                } else {
                    featureGates.activeSttSource
                }
                val sourceContainer = when (displayedSource) {
                    SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.primaryContainer
                    SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.tertiaryContainer
                    SttSource.SIMULATED -> MaterialTheme.colorScheme.surfaceContainerHigh
                }
                val sourceContent = when (displayedSource) {
                    SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.onPrimaryContainer
                    SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.onTertiaryContainer
                    SttSource.SIMULATED -> MaterialTheme.colorScheme.secondary
                }
                val sourceBorder = when (displayedSource) {
                    SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.5f)
                    SttSource.SIMULATED -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                }
                StatusPill(
                    text = displayedSource.badgeLabel,
                    containerColor = sourceContainer,
                    contentColor = sourceContent,
                    borderColor = sourceBorder
                )
            }

            featureGates.micGateReason?.let { reason ->
                VoiceGateBanner(
                    reason = reason,
                    featureGates = featureGates,
                    onGrantMicPermission = onGrantMicPermission,
                    onNavigateToModels = onNavigateToModels
                )
            }

            PulsingVoiceOrb(
                isListening = uiState.isListening,
                enabled = featureGates.isMicEnabled,
                audioDb = audioDb,
                isVadOpen = isVadOpen,
                vadThresholdDb = vadThresholdDb,
                onClick = onMicOrbClick
            )

            if (uiState.isListening && featureGates.isMicEnabled) {
                val dbText = "${audioDb.roundToInt()} dB"
                val vadText = if (isVadOpen) "VAD Open" else "Gate ≥ ${vadThresholdDb} dB"
                Text(
                    text = "$dbText • $vadText",
                    style = MonoSmallStyle,
                    color = if (isVadOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("label_live_audio_db")
                )
            }

            Text(
                text = when {
                    !featureGates.isMicEnabled -> "ድምፅ ተቆልፏል / Voice Gated"
                    uiState.isListening -> "እያዳመጠ ነው... / Listening..."
                    else -> "ለመናገር ይጫኑ / Tap to Speak"
                },
                style = MaterialTheme.typography.headlineSmall.forBilingualText("ለመናገር"),
                color = if (featureGates.isMicEnabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Center
            )

            if (uiState.pipelineState.isActive || isVoiceServiceRunning) {
                Button(
                    onClick = onKillPipeline,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("btn_kill_pipeline")
                ) {
                    Icon(
                        imageVector = Icons.Filled.StopCircle,
                        contentDescription = "Stop voice pipeline",
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "አቁም / Stop Pipeline",
                        style = MaterialTheme.typography.labelLarge.forBilingualText("አቁም")
                    )
                }
            }

            // Live Local Transcript Box
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                cornerRadius = 12.dp,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Live Local Transcript",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = uiState.tierLatencyTag,
                            style = MonoSmallStyle,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    Text(
                        text = uiState.transcriptText,
                        style = MaterialTheme.typography.bodyLarge.forBilingualText(uiState.transcriptText),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        thickness = 1.dp
                    )
                    Text(
                        text = uiState.extractedIntentText,
                        style = MaterialTheme.typography.labelLarge.forBilingualText(
                            uiState.extractedIntentText
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

@Composable
fun PulsingVoiceOrb(
    isListening: Boolean,
    enabled: Boolean = true,
    audioDb: Float = -60f,
    isVadOpen: Boolean = false,
    vadThresholdDb: Int = -32,
    onClick: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "orbPulse")
    val ringScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringScale"
    )
    val ringAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringAlpha"
    )
    // Normalized live energy boost (0f at -60 dB .. 1f at 0 dB)
    val normalizedDb = ((audioDb + 60f) / 60f).coerceIn(0f, 1f)
    val dynamicRingScale = if (audioDb > -59f) {
        1.05f + (normalizedDb * 0.45f)
    } else {
        ringScale
    }
    val dynamicRingAlpha = when {
        audioDb > -59f && isVadOpen -> (0.35f + normalizedDb * 0.45f).coerceIn(0.25f, 0.75f)
        audioDb > -59f -> 0.18f
        else -> ringAlpha
    }

    Box(
        modifier = Modifier
            .size(136.dp)
            .alpha(if (enabled) 1f else 0.45f),
        contentAlignment = Alignment.Center
    ) {
        if (isListening && enabled) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .scale(dynamicRingScale)
                    .alpha(dynamicRingAlpha)
                    .clip(CircleShape)
                    .background(
                        if (isVadOpen || audioDb >= vadThresholdDb) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        }
                    )
            )
        }
        Surface(
            shape = CircleShape,
            color = if (enabled) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHighest
            },
            border = BorderStroke(
                2.dp,
                when {
                    !enabled -> MaterialTheme.colorScheme.outlineVariant
                    isListening -> MaterialTheme.colorScheme.secondary
                    else -> MaterialTheme.colorScheme.primary
                }
            ),
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .clickable(enabled = enabled) { onClick() }
                .testTag("btn_voice_orb")
        ) {
            Box(contentAlignment = Alignment.Center) {
                when {
                    !enabled -> Icon(
                        imageVector = Icons.Filled.MicOff,
                        contentDescription = "Microphone gated",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(38.dp)
                    )
                    isListening -> AnimatedWaveformBars()
                    else -> Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Tap to Speak",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimatedWaveformBars() {
    val infinite = rememberInfiniteTransition(label = "wave")
    val barHeights = listOf(0, 100, 220, 140, 280).mapIndexed { index, delayMs ->
        infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, delayMillis = delayMs, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar$index"
        )
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(34.dp)
    ) {
        barHeights.forEachIndexed { i, anim ->
            val color = if (i % 2 == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height((28f * anim.value).dp.coerceAtLeast(6.dp))
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}
