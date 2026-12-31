package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.engine.SttSource
import com.example.engine.TtsAvailabilityStatus
import com.example.engine.TtsFeedbackManager
import com.example.model.AccessibilityMode
import com.example.model.AppLanguage
import com.example.model.FeatureGateState
import com.example.model.UserPreferences
import com.example.ui.components.RestrictedSettingsHelperCard
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.NotoSansEthiopicFamily
import com.example.ui.theme.bilingualFontFamily
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    featureGates: FeatureGateState,
    reusedModelBytes: Long,
    lastReconcileSummary: String,
    lastReconcileTrigger: String,
    onSelectLanguage: (AppLanguage) -> Unit,
    onSelectAccessibilityMode: (AccessibilityMode) -> Unit,
    onVadChanged: (Int) -> Unit,
    onVoiceConfirmChanged: (Boolean) -> Unit,
    onAlwaysAskChanged: (Boolean) -> Unit,
    onBlockBankingChanged: (Boolean) -> Unit,
    onDirectCallChanged: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var historyClearedFeedback by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val callPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            onDirectCallChanged(true)
            onStatusMessage("Direct Call (ACTION_CALL) enabled")
        } else {
            onDirectCallChanged(false)
            onStatusMessage("CALL_PHONE denied — safely using Dialer (ACTION_DIAL)")
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Language Selector (2x2 Grid)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "የድምፅ ቋንቋ / Voice Language",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = NotoSansEthiopicFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )

                AppLanguage.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        pair.forEach { lang ->
                            val selected = preferences.selectedLanguage == lang
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainer
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 56.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSelectLanguage(lang) }
                                    .testTag("lang_btn_${lang.code}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.CenterStart,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)
                                ) {
                                    Text(
                                        text = lang.label,
                                        style = MaterialTheme.typography.labelLarge.copy(
                                            fontFamily = bilingualFontFamily(lang.label)
                                        ),
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                featureGates.languageWarning?.let { warning ->
                    TonalCard(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f),
                        cornerRadius = 12.dp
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
                                contentDescription = "Language model warning",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = warning,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            // Audio & VAD Controls
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "VAD Sensitivity Threshold",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${preferences.vadSensitivityDb} dB",
                            style = MonoSmallStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }

                    Slider(
                        value = preferences.vadSensitivityDb.toFloat(),
                        onValueChange = { onVadChanged(it.roundToInt()) },
                        valueRange = -50f..-10f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("slider_vad_threshold")
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                    SettingsToggleRow(
                        title = "ትዕዛዝ ማረጋገጫ ድምፅ",
                        subtitle = "Voice Confirmation / Offline TTS Feedback",
                        checked = preferences.voiceConfirmationEnabled,
                        testTag = "switch_voice_confirm",
                        onCheckedChange = onVoiceConfirmChanged
                    )

                    val ttsContainer = when (featureGates.ttsStatus) {
                        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.primaryContainer
                        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.secondaryContainer
                        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.errorContainer
                        TtsAvailabilityStatus.DISABLED,
                        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val ttsContent = when (featureGates.ttsStatus) {
                        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
                        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.onSecondaryContainer
                        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.onErrorContainer
                        TtsAvailabilityStatus.DISABLED,
                        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    val ttsBorder = when (featureGates.ttsStatus) {
                        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                        TtsAvailabilityStatus.DISABLED,
                        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.outlineVariant
                    }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "TTS Availability",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            StatusPill(
                                text = featureGates.ttsStatus.badgeLabel,
                                containerColor = ttsContainer,
                                contentColor = ttsContent,
                                borderColor = ttsBorder
                            )
                        }
                        Text(
                            text = featureGates.ttsStatusDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (featureGates.ttsStatus == TtsAvailabilityStatus.MISSING_VOICE_PACK) {
                            OutlinedButton(
                                onClick = {
                                    val opened = TtsFeedbackManager.openTtsSettings(context)
                                    if (!opened) {
                                        onStatusMessage("Could not open device TTS settings")
                                    }
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_open_tts_settings")
                            ) {
                                Text(
                                    text = "Install Voice Pack",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
                }
            }

            // Safety & Privacy
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "ደህንነት እና ግላዊነት / Safety & Privacy",
                    style = MaterialTheme.typography.titleMedium.copy(fontFamily = NotoSansEthiopicFamily),
                    color = MaterialTheme.colorScheme.onSurface
                )

                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingsToggleRow(
                            title = "Always Ask Before Calling/Sending",
                            subtitle = "Show 5s confirmation card on high-impact actions",
                            checked = preferences.alwaysAskEnabled,
                            testTag = "switch_always_ask",
                            onCheckedChange = onAlwaysAskChanged
                        )
                    }
                }

                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingsToggleRow(
                            title = "Direct Call (ACTION_CALL)",
                            subtitle = "Off by default (uses safe ACTION_DIAL). Requires CALL_PHONE permission.",
                            checked = preferences.directCallEnabled,
                            testTag = "switch_direct_call",
                            onCheckedChange = { wantEnable ->
                                if (!wantEnable) {
                                    onDirectCallChanged(false)
                                } else {
                                    val granted = ContextCompat.checkSelfPermission(
                                        context,
                                        Manifest.permission.CALL_PHONE
                                    ) == PackageManager.PERMISSION_GRANTED
                                    if (granted) {
                                        onDirectCallChanged(true)
                                    } else {
                                        callPermissionLauncher.launch(Manifest.permission.CALL_PHONE)
                                    }
                                }
                            }
                        )
                    }
                }

                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        SettingsToggleRow(
                            title = "Block Banking Apps from Voice Control",
                            subtitle = "Telebirr, CBE, USSD & password safety gate",
                            checked = preferences.blockBankingAppsEnabled,
                            testTag = "switch_block_banking",
                            onCheckedChange = onBlockBankingChanged
                        )
                    }
                }

                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Safety Policy Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Synced with Onboarding selection",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            AccessibilityMode.entries.forEach { mode ->
                                val selected = preferences.accessibilityMode == mode
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 52.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onSelectAccessibilityMode(mode) }
                                        .testTag("settings_mode_${mode.name.lowercase()}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                                    ) {
                                        Text(
                                            text = if (mode == AccessibilityMode.STANDARD_INTENTS) {
                                                "Standard Intents\n(Safe)"
                                            } else {
                                                "Advanced Screen\nControl"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            },
                                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                RestrictedSettingsHelperCard(
                    highlighted = preferences.accessibilityMode == AccessibilityMode.ADVANCED_SCREEN_CONTROL,
                    onOpenSettingsError = onStatusMessage
                )

                Button(
                    onClick = {
                        onClearHistory()
                        historyClearedFeedback = true
                        scope.launch {
                            delay(2_000)
                            historyClearedFeedback = false
                        }
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 20.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("btn_clear_history")
                ) {
                    Text(
                        text = if (historyClearedFeedback) "Local History Cleared ✓" else "Clear Local History",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // Engine Diagnostics Card
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Engine Diagnostics",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.secondary
                        )
                        StatusPill(
                            text = if (featureGates.simulatedDemoMode) "Demo Mode" else "Live State",
                            containerColor = if (featureGates.simulatedDemoMode) {
                                MaterialTheme.colorScheme.secondaryContainer
                            } else {
                                MaterialTheme.colorScheme.primaryContainer
                            },
                            contentColor = if (featureGates.simulatedDemoMode) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            },
                            borderColor = if (featureGates.simulatedDemoMode) {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                            } else {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            }
                        )
                    }
                    DiagnosticRow(
                        "Active STT Source",
                        featureGates.activeSttSource.badgeLabel,
                        when (featureGates.activeSttSource) {
                            SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.primary
                            SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.tertiary
                            SttSource.SIMULATED -> MaterialTheme.colorScheme.secondary
                        }
                    )
                    DiagnosticRow(
                        "Tier 2 SLM Status",
                        if (featureGates.isSlmReady) featureGates.activeSlmName ?: "Ready" else "Locked",
                        if (featureGates.isSlmReady) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
                    )
                    DiagnosticRow(
                        "TTS Status",
                        featureGates.ttsStatus.badgeLabel,
                        when (featureGates.ttsStatus) {
                            TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.primary
                            TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.secondary
                            TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                    DiagnosticRow(
                        "Banking Safety Gate",
                        if (featureGates.isBankingSafetyEnabled) "Fail-Closed ON" else "OFF",
                        if (featureGates.isBankingSafetyEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                    Text(
                        text = "Storage & Update Safety",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    DiagnosticRow(
                        "Model Root",
                        "filesDir/negarit_models/",
                        MaterialTheme.colorScheme.primary
                    )
                    DiagnosticRow(
                        "Reused Model Bytes",
                        formatReusedBytes(reusedModelBytes),
                        if (reusedModelBytes > 0L) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    DiagnosticRow(
                        "Last Reconcile ($lastReconcileTrigger)",
                        lastReconcileSummary,
                        MaterialTheme.colorScheme.onSurface
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)
                    DiagnosticRow(
                        "Safety Policy Mode",
                        preferences.accessibilityMode.title,
                        if (preferences.accessibilityMode == AccessibilityMode.STANDARD_INTENTS) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.tertiary
                        }
                    )
                    Text(
                        text = "Live mode automatically switches from Android System STT to TinyASR once native sherpa-onnx libraries and a SHA-256 verified model pack are ready.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    testTag: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontFamily = bilingualFontFamily(title)),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                uncheckedBorderColor = MaterialTheme.colorScheme.outline
            ),
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun formatReusedBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(java.util.Locale.US, "%.1f MB reused", mb)
    } else {
        val kb = bytes / 1024.0
        String.format(java.util.Locale.US, "%.0f KB reused", kb)
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MonoSmallStyle,
            color = valueColor,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
