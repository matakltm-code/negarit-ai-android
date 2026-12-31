package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.AccessibilityMode
import com.example.ui.components.TonalCard
import com.example.ui.theme.NotoSansEthiopicFamily

@Composable
fun AccessibilityModeSelector(
    accessibilityMode: AccessibilityMode,
    onSelectAccessibilityMode: (AccessibilityMode) -> Unit,
    modifier: Modifier = Modifier
) {
    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Top
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.tertiaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.AccessibilityNew,
                        contentDescription = "Accessibility Guidance",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Accessibility Guidance (አጋዥ አገልግሎት)",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = NotoSansEthiopicFamily),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Choose Standard Intents (Calls, SMS, Alarms) or Advanced Screen Control (manual restricted setting).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Segmented Mode Selector
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    .border(
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        RoundedCornerShape(12.dp)
                    )
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                val isStandard = accessibilityMode == AccessibilityMode.STANDARD_INTENTS
                ModeToggleButton(
                    text = "Standard Intents (Safe)",
                    selected = isStandard,
                    selectedBg = MaterialTheme.colorScheme.primaryContainer,
                    selectedFg = MaterialTheme.colorScheme.onPrimaryContainer,
                    testTag = "mode_standard_btn",
                    onClick = { onSelectAccessibilityMode(AccessibilityMode.STANDARD_INTENTS) },
                    modifier = Modifier.weight(1f)
                )
                ModeToggleButton(
                    text = "Advanced Screen Control",
                    selected = !isStandard,
                    selectedBg = MaterialTheme.colorScheme.tertiaryContainer,
                    selectedFg = MaterialTheme.colorScheme.onTertiaryContainer,
                    testTag = "mode_advanced_btn",
                    onClick = { onSelectAccessibilityMode(AccessibilityMode.ADVANCED_SCREEN_CONTROL) },
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = if (accessibilityMode == AccessibilityMode.STANDARD_INTENTS) {
                    "Recommended default: uses standard Android intents for Dialer, SMS, Alarms & Torch without Accessibility privileges."
                } else {
                    "Optional sideload mode: requires manual \"Allow restricted settings\" in Android App Info for cross-app tap automation."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ModeToggleButton(
    text: String,
    selected: Boolean,
    selectedBg: Color,
    selectedFg: Color,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) selectedBg else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) selectedFg else MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}
