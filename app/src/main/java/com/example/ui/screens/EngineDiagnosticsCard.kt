package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.engine.SttSource
import com.example.engine.TtsAvailabilityStatus
import com.example.model.AccessibilityMode
import com.example.model.FeatureGateState
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import java.util.Locale

@Composable
fun EngineDiagnosticsCard(
    featureGates: FeatureGateState,
    accessibilityMode: AccessibilityMode,
    reusedModelBytes: Long,
    lastReconcileSummary: String,
    lastReconcileTrigger: String,
    modifier: Modifier = Modifier
) {
    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier
    ) {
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
                accessibilityMode.title,
                if (accessibilityMode == AccessibilityMode.STANDARD_INTENTS) {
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
}

private fun formatReusedBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB reused", mb)
    } else {
        val kb = bytes / 1024.0
        String.format(Locale.US, "%.0f KB reused", kb)
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: Color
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
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 12.dp)
        )
    }
}
