package com.example.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.engine.SttSource
import com.example.model.ActionPlan
import com.example.model.FeatureGateState
import com.example.model.MicGateAction
import com.example.model.UserPreferences
import com.example.model.VoicePipelineState
import com.example.ui.PendingConfirmationState
import com.example.ui.VoiceHubUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText
import kotlin.math.ceil
import kotlin.math.roundToInt

@Composable
fun VoiceHubScreen(
    uiState: VoiceHubUiState,
    preferences: UserPreferences,
    featureGates: FeatureGateState,
    isVoiceServiceRunning: Boolean,
    onMicOrbClick: () -> Unit,
    onKillPipeline: () -> Unit,
    onQuickIntent: (String) -> Unit,
    onConfirmAction: () -> Unit,
    onManualLaunchAction: () -> Unit,
    onCancelAction: () -> Unit,
    onDismissBanner: () -> Unit,
    onToggleOverlayPreview: () -> Unit,
    onHideOverlayPreview: () -> Unit,
    onNavigateToModels: () -> Unit,
    onPermissionsChanged: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) {
        onPermissionsChanged()
    }
    val openOverlaySettings: () -> Unit = {
        runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }
    val extraScrollBottomPadding = when {
        uiState.confirmation != null -> 240.dp
        uiState.executionBanner != null && uiState.showFloatingOverlayPreview -> 168.dp
        uiState.executionBanner != null -> 96.dp
        uiState.showFloatingOverlayPreview -> 96.dp
        else -> 24.dp
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }
        val dockedReservePx = with(density) {
            when {
                uiState.confirmation != null -> 198.dp.toPx()
                uiState.executionBanner != null -> 88.dp.toPx()
                else -> 16.dp.toPx()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Language & Model Status Strip
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                cornerRadius = 12.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = "Active language",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = preferences.selectedLanguage.statusLabel,
                            style = MaterialTheme.typography.labelLarge.forBilingualText(
                                preferences.selectedLanguage.statusLabel
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    val stripStatusText = when {
                        featureGates.languageWarning != null && !featureGates.isMicEnabled -> "Model Required"
                        featureGates.activeSttSource == SttSource.NATIVE_TINY_ASR -> "TinyASR • Ready"
                        featureGates.activeSttSource == SttSource.SYSTEM_STT -> "System STT • Live"
                        else -> "Simulated • Demo"
                    }
                    val stripStatusColor = when {
                        !featureGates.isMicEnabled -> MaterialTheme.colorScheme.error
                        featureGates.activeSttSource == SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.primary
                        featureGates.activeSttSource == SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Text(
                        text = stripStatusText,
                        style = MonoSmallStyle,
                        color = stripStatusColor
                    )
                }
            }

            // Floating Overlay Preview Banner (Gated by SYSTEM_ALERT_WINDOW)
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (featureGates.canStartOverlay) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        }
                                    )
                                    .border(
                                        BorderStroke(
                                            1.dp,
                                            if (featureGates.canStartOverlay) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = "Floating overlay status",
                                    tint = if (featureGates.canStartOverlay) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Floating Overlay Bubble",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (featureGates.canStartOverlay) {
                                        "Drag to move, snaps to screen edge"
                                    } else {
                                        "Overlay permission required"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (!featureGates.canStartOverlay && !uiState.showFloatingOverlayPreview) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable { openOverlaySettings() }
                                    .testTag("btn_grant_overlay")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = "Grant Overlay",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = if (uiState.showFloatingOverlayPreview) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.showFloatingOverlayPreview) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                                    }
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = featureGates.canStartOverlay || uiState.showFloatingOverlayPreview) {
                                        onToggleOverlayPreview()
                                    }
                                    .testTag("btn_toggle_float")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = if (uiState.showFloatingOverlayPreview) "Hide" else "Preview",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (uiState.showFloatingOverlayPreview) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!featureGates.canStartOverlay && featureGates.overlayGateReason != null) {
                        Text(
                            text = featureGates.overlayGateReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Centerpiece: Pulsating Voice Orb + Synchronized Transcript Box
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                cornerRadius = 24.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 22.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    // Pipeline state + Live/Simulated badge + one-tap Kill Switch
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

                    // Inline Mic / Language Gate Banner
                    featureGates.micGateReason?.let { reason ->
                        val isHardLocked = !featureGates.isMicEnabled
                        TonalCard(
                            containerColor = if (isHardLocked) {
                                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                            },
                            borderColor = if (isHardLocked) {
                                MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                            },
                            cornerRadius = 14.dp
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.WarningAmber,
                                    contentDescription = "Voice gate notice",
                                    tint = if (isHardLocked) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = reason,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isHardLocked) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                                when (featureGates.micGateAction) {
                                    MicGateAction.GRANT_MIC_PERMISSION -> {
                                        Button(
                                            onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) },
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("btn_gate_grant_mic")
                                        ) {
                                            Text(
                                                text = "Grant Mic",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    MicGateAction.GO_TO_MODELS -> {
                                        Button(
                                            onClick = onNavigateToModels,
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("btn_gate_go_models")
                                        ) {
                                            Text(
                                                text = "Models",
                                                style = MaterialTheme.typography.labelLarge,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                    MicGateAction.NONE -> Unit
                                }
                            }
                        }
                    }

                    PulsingVoiceOrb(
                        isListening = uiState.isListening,
                        enabled = featureGates.isMicEnabled,
                        onClick = onMicOrbClick
                    )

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
                        cornerRadius = 12.dp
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

            // Quick Deterministic Action Shortcuts (2x3 Grid)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ፈጣን ትዕዛዞች / Quick Intents",
                        style = MaterialTheme.typography.titleMedium.forBilingualText("ፈጣን"),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap to simulate",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val tiles = listOf(
                    QuickIntentSpec(Icons.Filled.Call, MaterialTheme.colorScheme.primary, "ስልክ", "Call Contact", "ለአበበ ደውል", "ለአበበ ደውል", "tile_call"),
                    QuickIntentSpec(Icons.Filled.Sms, MaterialTheme.colorScheme.primary, "መልዕክት", "Send SMS", "ለኤልሳ ላክ", "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው", "tile_sms"),
                    QuickIntentSpec(Icons.Filled.AccountBalanceWallet, MaterialTheme.colorScheme.secondary, "ቴሌብር", "Open Telebirr", "ቴሌብር ክፈት", "ቴሌብር ክፈት", "tile_telebirr"),
                    QuickIntentSpec(Icons.Filled.Alarm, MaterialTheme.colorScheme.primary, "ማንቂያ", "Set Alarm", "12፡30 አድርግ", "ማንቂያ ሰዓት 12፡30 አድርግ", "tile_alarm"),
                    QuickIntentSpec(Icons.Filled.FlashlightOn, MaterialTheme.colorScheme.tertiary, "ፍላሽ", "Flashlight", "ፍላሽ አብራ", "ፍላሽ አብራ", "tile_flash"),
                    QuickIntentSpec(Icons.Filled.EditNote, MaterialTheme.colorScheme.primary, "ማስታወሻ", "Take Note", "ማስታወሻ ያዝ", "ማስታወሻ ያዝ፡ ስብሰባ አለኝ", "tile_note")
                )

                tiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { tile ->
                            QuickIntentTile(
                                spec = tile,
                                onClick = { onQuickIntent(tile.transcript) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            // Dynamic bottom clearance so Quick Intents never hide behind docked overlays
            Spacer(modifier = Modifier.height(extraScrollBottomPadding))
        }

        // Docked Bottom Area: 5s Safety Confirmation Card or Execution Banner (never clips Quick Intents)
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = uiState.confirmation != null,
                enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically { it / 2 }
            ) {
                uiState.confirmation?.let { confirm ->
                    SafetyConfirmationCard(
                        state = confirm,
                        onConfirm = onConfirmAction,
                        onManualLaunch = onManualLaunchAction,
                        onCancel = onCancelAction
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState.confirmation == null && uiState.executionBanner != null,
                enter = fadeIn(tween(160)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(130)) + slideOutVertically { it / 2 }
            ) {
                uiState.executionBanner?.let { bannerText ->
                    val isError = uiState.executionBannerIsError
                    val isWarning = uiState.executionBannerIsWarning
                    val container = when {
                        isError -> MaterialTheme.colorScheme.errorContainer
                        isWarning -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    val content = when {
                        isError -> MaterialTheme.colorScheme.onErrorContainer
                        isWarning -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    val border = when {
                        isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        isWarning -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    }
                    val icon = when {
                        isError -> Icons.Filled.ErrorOutline
                        isWarning -> Icons.Filled.Shield
                        else -> Icons.Filled.CheckCircle
                    }
                    TonalCard(
                        containerColor = container,
                        borderColor = border
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = content,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.labelLarge.forBilingualText(bannerText),
                                    color = content
                                )
                            }
                            IconButton(
                                onClick = onDismissBanner,
                                modifier = Modifier.testTag("btn_dismiss_banner")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss feedback",
                                    tint = content,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Draggable Snap-to-Edge Floating Overlay Preview Bubble with Dismiss X
        AnimatedVisibility(
            visible = uiState.showFloatingOverlayPreview,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            DraggableOverlayBubble(
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                edgeMarginPx = edgeMarginPx,
                bottomReservePx = dockedReservePx,
                isMicEnabled = featureGates.isMicEnabled,
                onTapToSpeak = onMicOrbClick,
                onDismiss = onHideOverlayPreview
            )
        }
    }
}

@Composable
private fun DraggableOverlayBubble(
    containerWidthPx: Float,
    containerHeightPx: Float,
    edgeMarginPx: Float,
    bottomReservePx: Float,
    isMicEnabled: Boolean,
    onTapToSpeak: () -> Unit,
    onDismiss: () -> Unit
) {
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    var isDragging by remember { mutableStateOf(false) }
    var snappedRight by remember { mutableStateOf(true) }
    var rawX by remember { mutableFloatStateOf(-1f) }
    var rawY by remember { mutableFloatStateOf(-1f) }

    val minX = edgeMarginPx
    val maxX = (containerWidthPx - bubbleSize.width - edgeMarginPx).coerceAtLeast(minX)
    val minY = edgeMarginPx
    val maxY = (containerHeightPx - bubbleSize.height - bottomReservePx).coerceAtLeast(minY)

    val restX = if (snappedRight) maxX else minX
    val restY = if (rawY < 0f) maxY else rawY.coerceIn(minY, maxY)

    val targetOffset = if (isDragging && rawX >= 0f && rawY >= 0f) {
        IntOffset(rawX.coerceIn(minX, maxX).roundToInt(), rawY.coerceIn(minY, maxY).roundToInt())
    } else {
        IntOffset(restX.roundToInt(), restY.roundToInt())
    }

    val animatedOffset by animateIntOffsetAsState(
        targetValue = targetOffset,
        animationSpec = if (isDragging) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
        },
        label = "overlaySnap"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
            modifier = Modifier
                .offset { animatedOffset }
                .onSizeChanged { bubbleSize = it }
                .pointerInput(containerWidthPx, containerHeightPx, bottomReservePx, bubbleSize) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            rawX = if (rawX < 0f) restX else rawX.coerceIn(minX, maxX)
                            rawY = if (rawY < 0f) restY else rawY.coerceIn(minY, maxY)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            rawX = (rawX + dragAmount.x).coerceIn(minX, maxX)
                            rawY = (rawY + dragAmount.y).coerceIn(minY, maxY)
                        },
                        onDragEnd = {
                            isDragging = false
                            val centerX = rawX + bubbleSize.width / 2f
                            snappedRight = centerX >= containerWidthPx / 2f
                            rawX = if (snappedRight) maxX else minX
                            rawY = rawY.coerceIn(minY, maxY)
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                }
                .testTag("floating_overlay_bubble")
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .alpha(if (isMicEnabled) 1f else 0.55f)
                        .clickable(enabled = isMicEnabled) { onTapToSpeak() }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = "Overlay voice trigger",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Negarit Overlay",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Tap • Drag to snap",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("btn_close_overlay_bubble")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Hide floating overlay preview",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PulsingVoiceOrb(
    isListening: Boolean,
    enabled: Boolean = true,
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
                    .scale(ringScale)
                    .alpha(ringAlpha)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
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

@Composable
private fun SafetyConfirmationCard(
    state: PendingConfirmationState,
    onConfirm: () -> Unit,
    onManualLaunch: () -> Unit,
    onCancel: () -> Unit
) {
    val fraction = (state.remainingSeconds / state.totalSeconds).coerceIn(0f, 1f)
    val secsLeft = ceil(state.remainingSeconds).toInt().coerceAtLeast(1)
    val allowManualAppLaunch = state.isHardBlockedByPolicy && state.plan is ActionPlan.LaunchAppIntent

    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        borderColor = if (state.isHardBlockedByPolicy) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.secondary
        },
        borderWidth = 2.dp,
        cornerRadius = 20.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Safety confirmation",
                        tint = if (state.isHardBlockedByPolicy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (state.isHardBlockedByPolicy) {
                                "የባንክ/ደህንነት ገደብ / Safety Gate"
                            } else {
                                "እርምጃውን ያረጋግጡ / Confirm Action"
                            },
                            style = MaterialTheme.typography.titleMedium.forBilingualText("እርምጃውን"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = state.plan.englishSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.isHardBlockedByPolicy) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                        if (state.isHardBlockedByPolicy) {
                            Text(
                                text = if (allowManualAppLaunch) {
                                    "Automated voice control is blocked. You can cancel or explicitly open this app manually."
                                } else {
                                    "Automated execution is hard-blocked for USSD, password, PIN, or banking protection."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${secsLeft}s",
                    style = MonoSmallStyle,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            // Countdown Progress Track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.isHardBlockedByPolicy) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCancel,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_cancel")
                ) {
                    Text(
                        text = "ሰርዝ / CANCEL",
                        style = MaterialTheme.typography.labelLarge.forBilingualText("ሰርዝ"),
                        maxLines = 1
                    )
                }
                if (allowManualAppLaunch) {
                    Button(
                        onClick = onManualLaunch,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_manual_launch")
                    ) {
                        Text(
                            text = "Open Manually",
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                } else {
                    Button(
                        onClick = onConfirm,
                        enabled = !state.isHardBlockedByPolicy,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                            disabledContentColor = MaterialTheme.colorScheme.error
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("btn_confirm_ok")
                    ) {
                        Text(
                            text = if (state.isHardBlockedByPolicy) "BLOCKED" else "አረጋግጥ / CONFIRM",
                            style = MaterialTheme.typography.labelLarge.forBilingualText("አረጋግጥ"),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

private data class QuickIntentSpec(
    val icon: ImageVector,
    val iconTint: Color,
    val badgeAm: String,
    val titleEn: String,
    val subtitleAm: String,
    val transcript: String,
    val testTag: String
)

@Composable
private fun QuickIntentTile(
    spec: QuickIntentSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 98.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .testTag(spec.testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = spec.titleEn,
                    tint = spec.iconTint,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = spec.badgeAm,
                    style = MaterialTheme.typography.labelSmall.forBilingualText(spec.badgeAm),
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = spec.titleEn,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = spec.subtitleAm,
                    style = MaterialTheme.typography.bodySmall.forBilingualText(spec.subtitleAm),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
