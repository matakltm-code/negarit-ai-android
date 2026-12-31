package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.TtsAvailabilityStatus
import com.example.engine.TtsFeedbackManager
import com.example.ui.components.StatusPill

@Composable
fun TtsStatusCard(
    ttsStatus: TtsAvailabilityStatus,
    ttsStatusDetail: String,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val ttsContainer = when (ttsStatus) {
        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.primaryContainer
        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.secondaryContainer
        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.errorContainer
        TtsAvailabilityStatus.DISABLED,
        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val ttsContent = when (ttsStatus) {
        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.onSecondaryContainer
        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.onErrorContainer
        TtsAvailabilityStatus.DISABLED,
        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val ttsBorder = when (ttsStatus) {
        TtsAvailabilityStatus.READY -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        TtsAvailabilityStatus.MISSING_VOICE_PACK -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
        TtsAvailabilityStatus.UNAVAILABLE -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        TtsAvailabilityStatus.DISABLED,
        TtsAvailabilityStatus.INITIALIZING -> MaterialTheme.colorScheme.outlineVariant
    }

    Column(
        modifier = modifier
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
                text = ttsStatus.badgeLabel,
                containerColor = ttsContainer,
                contentColor = ttsContent,
                borderColor = ttsBorder
            )
        }
        Text(
            text = ttsStatusDetail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (ttsStatus == TtsAvailabilityStatus.MISSING_VOICE_PACK) {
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
