package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText
import java.util.Locale

private fun formatEta(etaSeconds: Long?): String? {
    if (etaSeconds == null || etaSeconds <= 0L) return null
    val mins = etaSeconds / 60L
    val secs = etaSeconds % 60L
    return when {
        mins >= 60L -> {
            val hrs = mins / 60L
            val remMins = mins % 60L
            "ETA ${hrs}h ${remMins}m"
        }
        mins > 0L -> String.format(Locale.US, "ETA %dm %02ds", mins, secs)
        else -> "ETA ${secs}s"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ModelPackCard(
    entry: ModelCatalogEntry,
    state: DownloadState,
    customUrl: String?,
    extraStatusText: String,
    primaryTestTag: String,
    onDownloadOrPause: () -> Unit,
    onCancel: () -> Unit,
    onKeepExisting: () -> Unit,
    onUpdateModel: () -> Unit,
    onDelete: () -> Unit,
    onReverify: () -> Unit,
    onEditUrl: () -> Unit,
    testButtonLabel: String = "Test",
    testButtonEnabled: Boolean = true,
    testButtonTestTag: String? = null,
    onTestClick: (() -> Unit)? = null,
    simulatedDemoMode: Boolean = true,
    hasLiveUrl: Boolean = true,
    onDownloadWithUrlPrompt: (() -> Unit)? = null
) {
    val totalMb = (entry.sizeBytes / (1024.0 * 1024.0))
    val progressFraction = when (state) {
        is DownloadState.Ready -> 1f
        is DownloadState.Verifying -> 1f
        is DownloadState.Downloading -> if (state.totalBytes > 0) (state.downloadedBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f) else 0f
        is DownloadState.Paused -> if (state.totalBytes > 0) (state.downloadedBytes.toFloat() / state.totalBytes).coerceIn(0f, 1f) else 0f
        is DownloadState.Failed -> if (entry.sizeBytes > 0) (state.downloadedBytes.toFloat() / entry.sizeBytes).coerceIn(0f, 1f) else 0f
        DownloadState.Idle -> 0f
    }
    val percent = (progressFraction * 100f).toInt()
    val currentMb = String.format(Locale.US, "%.1f", progressFraction * totalMb)
    val totalMbText = String.format(Locale.US, "%.0f", totalMb)

    val isReady = state is DownloadState.Ready
    val isSimulatedReady = state is DownloadState.Ready && state.isSimulated
    val needsUrl = !simulatedDemoMode && !hasLiveUrl && (state is DownloadState.Idle || state is DownloadState.Failed)
    val canDelete = state is DownloadState.Ready || state is DownloadState.Paused || state is DownloadState.Failed

    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        borderColor = if (isReady) {
            MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
        } else {
            MaterialTheme.colorScheme.outlineVariant
        }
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
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.displayName,
                        style = MaterialTheme.typography.titleMedium.forBilingualText(entry.displayName),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = entry.subtitle,
                        style = MonoSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                val hasUpdateAvailable = state is DownloadState.Ready && state.updateAvailableForSha256 != null
                StatusPill(
                    text = when {
                        state is DownloadState.Ready -> when {
                            state.isSimulated -> "Ready (Demo)"
                            hasUpdateAvailable -> "Update Available"
                            state.reusedAfterUpdate -> "Reused After Update"
                            state.sha256Verified -> "Verified on Disk"
                            else -> "Ready • Hash Saved"
                        }
                        state is DownloadState.Verifying -> "Verifying..."
                        state is DownloadState.Downloading -> if (state.isSimulated) "Simulating" else "HTTP ${state.httpStatus}"
                        state is DownloadState.Paused -> "Paused"
                        needsUrl -> "URL Required"
                        state is DownloadState.Failed -> "Failed"
                        else -> "Not Downloaded"
                    },
                    containerColor = when {
                        state is DownloadState.Ready -> if (hasUpdateAvailable) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        }
                        needsUrl -> MaterialTheme.colorScheme.secondaryContainer
                        state is DownloadState.Failed -> MaterialTheme.colorScheme.errorContainer
                        state is DownloadState.Downloading -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = when {
                        state is DownloadState.Ready -> if (hasUpdateAvailable) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        }
                        needsUrl -> MaterialTheme.colorScheme.onSecondaryContainer
                        state is DownloadState.Failed -> MaterialTheme.colorScheme.onErrorContainer
                        state is DownloadState.Downloading -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    borderColor = when {
                        state is DownloadState.Ready -> if (hasUpdateAvailable) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        }
                        needsUrl -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                        state is DownloadState.Failed -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                        else -> MaterialTheme.colorScheme.outlineVariant
                    },
                    icon = if (isReady) Icons.Filled.CheckCircle else Icons.Filled.VerifiedUser
                )
            }

            // Progress Track
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(progressFraction)
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    isReady -> MaterialTheme.colorScheme.primary
                                    state is DownloadState.Failed -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.secondary
                                }
                            )
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$currentMb / $totalMbText MB ($percent%)",
                        style = MonoSmallStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = when {
                            state is DownloadState.Downloading -> {
                                val speed = String.format(Locale.US, "%.1f", state.speedMbps)
                                val eta = formatEta(state.etaSeconds)
                                val tag = if (state.isSimulated) "Demo" else if (state.rangeSupported) "HTTP 206" else "HTTP 200"
                                listOfNotNull("$speed MB/s", eta, tag).joinToString(" • ")
                            }
                            state is DownloadState.Paused -> if (state.isSimulated) "Paused (Demo)" else "Paused • .part saved"
                            state is DownloadState.Verifying -> "Checking SHA-256"
                            state is DownloadState.Ready -> if (isSimulatedReady) "Demo Pack" else "SHA: ${state.sha256Short}"
                            needsUrl -> "No host set"
                            state is DownloadState.Failed -> "Error"
                            else -> "Idle"
                        },
                        style = MonoSmallStyle,
                        color = when {
                            needsUrl -> MaterialTheme.colorScheme.onSurfaceVariant
                            state is DownloadState.Failed -> MaterialTheme.colorScheme.error
                            else -> MaterialTheme.colorScheme.secondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
                }
            }

            if (needsUrl) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "No live HTTPS URL set yet. Tap Download to paste a direct .bin/.tflite/.task link, or turn on Simulated Demo above to preview offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            } else if (state is DownloadState.Failed) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                ) {
                    Text(
                        text = state.message,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (state is DownloadState.Ready && state.updateAvailableForSha256 != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "A newer catalog version (${state.updateAvailableForSha256.take(8)}…) is available. Your verified local model stays active until you choose.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = onKeepExisting,
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_keep_${entry.id}")
                            ) {
                                Text("Keep Existing", style = MaterialTheme.typography.labelLarge)
                            }
                            Button(
                                onClick = onUpdateModel,
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_update_${entry.id}")
                            ) {
                                Text("Update", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            if (extraStatusText.isNotBlank() || !customUrl.isNullOrBlank()) {
                Text(
                    text = if (!customUrl.isNullOrBlank()) "Custom URL: $customUrl" else extraStatusText,
                    style = MaterialTheme.typography.bodySmall.forBilingualText(extraStatusText),
                    color = if (!customUrl.isNullOrBlank()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val canCancel = state is DownloadState.Downloading ||
                        state is DownloadState.Paused ||
                        state is DownloadState.Failed

                    when (state) {
                        DownloadState.Idle -> {
                            Button(
                                onClick = {
                                    if (needsUrl) {
                                        (onDownloadWithUrlPrompt ?: onEditUrl).invoke()
                                    } else {
                                        onDownloadOrPause()
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Download",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            if (needsUrl) {
                                OutlinedButton(
                                    onClick = onEditUrl,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_url_${entry.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Link,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Set URL",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }

                        is DownloadState.Downloading -> {
                            Button(
                                onClick = onDownloadOrPause,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Text(text = "Pause", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        is DownloadState.Paused -> {
                            Button(
                                onClick = onDownloadOrPause,
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Text(text = "Resume", style = MaterialTheme.typography.labelLarge)
                            }
                        }

                        is DownloadState.Verifying -> {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = "SHA-256...",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        is DownloadState.Ready -> {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = "Ready ✓",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }

                            if (onTestClick != null) {
                                OutlinedButton(
                                    onClick = onTestClick,
                                    enabled = testButtonEnabled,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .let { if (testButtonTestTag != null) it.testTag(testButtonTestTag) else it }
                                ) {
                                    Text(
                                        text = testButtonLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }

                            OutlinedButton(
                                onClick = onReverify,
                                shape = CircleShape,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_verify_${entry.id}")
                            ) {
                                Text(
                                    text = "Re-verify",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }

                        is DownloadState.Failed -> {
                            Button(
                                onClick = {
                                    if (needsUrl) {
                                        (onDownloadWithUrlPrompt ?: onEditUrl).invoke()
                                    } else {
                                        onDownloadOrPause()
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag(primaryTestTag)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Download,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = if (needsUrl) "Download" else "Retry",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                            if (needsUrl) {
                                OutlinedButton(
                                    onClick = onEditUrl,
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("btn_url_${entry.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Link,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    androidx.compose.foundation.layout.Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Set URL",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                        }
                    }

                    if (canCancel) {
                        OutlinedButton(
                            onClick = onCancel,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("btn_cancel_${entry.id}")
                        ) {
                            Text(
                                text = "Cancel",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!needsUrl) {
                        IconButton(
                            onClick = onEditUrl,
                            modifier = Modifier.testTag("btn_url_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Link,
                                contentDescription = "Configure custom HTTPS URL",
                                tint = if (!customUrl.isNullOrBlank()) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    if (canDelete) {
                        IconButton(
                            onClick = onDelete,
                            modifier = Modifier.testTag("btn_delete_${entry.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.DeleteOutline,
                                contentDescription = "Delete downloaded model",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
