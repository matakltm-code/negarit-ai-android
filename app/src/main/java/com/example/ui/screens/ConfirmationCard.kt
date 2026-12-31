package com.example.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.model.ActionPlan
import com.example.ui.PendingConfirmationState
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText
import kotlin.math.ceil

@Composable
fun SafetyConfirmationCard(
    state: PendingConfirmationState,
    onConfirm: () -> Unit,
    onManualLaunch: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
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
        cornerRadius = 20.dp,
        modifier = modifier.semantics { liveRegion = LiveRegionMode.Assertive }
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
                        maxLines = 2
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
                            maxLines = 2
                        )
                    }
                }
            }
        }
    }
}
