package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind
import com.example.ui.ModelManagerUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale

private val PLAYGROUND_SAMPLES = listOf(
    "Call" to "ለአበበ ደውል",
    "SMS" to "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
    "Telebirr" to "ቴሌብር ክፈት",
    "Alarm" to "ማንቂያ ሰዓት 12፡30 አድርግ",
    "Flash" to "ፍላሽ አብራ",
    "Note" to "ማስታወሻ ያዝ፡ ስብሰባ አለኝ"
)

@Composable
fun ModelManagerScreen(
    uiState: ModelManagerUiState,
    wifiOnly: Boolean,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleSimulatedDemo: (Boolean) -> Unit,
    onRunAsrTest: () -> Unit,
    onToggleModelDownload: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onReverifyModel: (String) -> Unit,
    onSaveCustomUrl: (String, String) -> Unit,
    onDismissFeedback: () -> Unit,
    onPlaygroundInputChange: (String) -> Unit,
    onApplyPlaygroundSample: (String) -> Unit,
    onRunPlayground: () -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var copiedJson by remember { mutableStateOf(false) }
    var editingUrlEntry by remember { mutableStateOf<ModelCatalogEntry?>(null) }

    val availableSlmEntries = uiState.catalog.filter { it.kind == ModelKind.SLM && it.isAvailable }
    val asrEntry = uiState.catalog.firstOrNull { it.id == "amharic_tiny_asr_int4" }
    val asrState = asrEntry?.let { uiState.states[it.id] } ?: DownloadState.Idle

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Device Storage Card (Real StatFs)
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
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
                            text = "የመሳሪያ ማከማቻ / Device Storage",
                            style = MaterialTheme.typography.titleMedium.forBilingualText("የመሳሪያ"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = uiState.freeStorageLabel,
                            style = MonoSmallStyle,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    val fillFraction = if (uiState.totalAvailableCatalogMb > 0) {
                        (uiState.totalFootprintMb.toFloat() / uiState.totalAvailableCatalogMb).coerceIn(0f, 1f)
                    } else 0f
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(10.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fillFraction.coerceAtLeast(if (uiState.totalFootprintMb > 0) 0.06f else 0f))
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Active Model Footprint",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${uiState.totalFootprintMb} MB / ${uiState.totalAvailableCatalogMb} MB",
                            style = MonoSmallStyle,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Explicit Download Mode & Wi-Fi Policy Card
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                borderColor = if (uiState.simulatedDemoMode) {
                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                } else {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                }
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onToggleSimulatedDemo(!uiState.simulatedDemoMode) },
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
                                text = "Simulated Demo Mode",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = if (uiState.simulatedDemoMode) {
                                    "Offline preview enabled. Turn off to hit real OkHttp HTTP Range (206/200) downloads."
                                } else {
                                    "Live OkHttp downloader active with real SHA-256 verification before atomic rename."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = uiState.simulatedDemoMode,
                            onCheckedChange = onToggleSimulatedDemo,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onSecondary,
                                checkedTrackColor = MaterialTheme.colorScheme.secondary,
                                uncheckedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                uncheckedTrackColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier.testTag("switch_simulated_demo")
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, thickness = 1.dp)

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onToggleWifiOnly(!wifiOnly) }
                    ) {
                        Checkbox(
                            checked = wifiOnly,
                            onCheckedChange = onToggleWifiOnly,
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary,
                                checkmarkColor = MaterialTheme.colorScheme.onPrimary,
                                uncheckedColor = MaterialTheme.colorScheme.outline
                            ),
                            modifier = Modifier.testTag("chk_wifi_only")
                        )
                        Text(
                            text = "Download via Wi-Fi only",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }

            // Action Feedback Banner
            AnimatedVisibility(visible = uiState.modelFeedback != null) {
                uiState.modelFeedback?.let { feedback ->
                    TonalCard(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                        borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = feedback,
                                style = MaterialTheme.typography.bodySmall.forBilingualText(feedback),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = onDismissFeedback,
                                modifier = Modifier.testTag("btn_dismiss_model_feedback")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss message",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Speech Recognition Models Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "የድምፅ ሞዴሎች / Speech Recognition Models",
                    style = MaterialTheme.typography.titleMedium.forBilingualText("የድምፅ"),
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (asrEntry != null) {
                    ModelPackCard(
                        entry = asrEntry,
                        state = asrState,
                        customUrl = uiState.customUrls[asrEntry.id],
                        extraStatusText = uiState.asrTestStatus,
                        primaryTestTag = "btn_asr_download",
                        secondaryButtonLabel = if (uiState.isTestingAsr) "Testing..." else "Test Model",
                        secondaryButtonEnabled = !uiState.isTestingAsr,
                        secondaryButtonTestTag = "btn_test_asr",
                        onSecondaryClick = onRunAsrTest,
                        onDownloadOrPause = { onToggleModelDownload(asrEntry.id) },
                        onDelete = { onDeleteModel(asrEntry.id) },
                        onReverify = { onReverifyModel(asrEntry.id) },
                        onEditUrl = { editingUrlEntry = asrEntry }
                    )
                }

                // Coming soon ASR entries
                uiState.catalog
                    .filter { it.kind == ModelKind.ASR && it.isComingSoon }
                    .forEach { entry ->
                        TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                                StatusPill(
                                    text = "በቅርቡ / Coming Soon",
                                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                    borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                                )
                            }
                        }
                    }
            }

            // Offline Intent SLM Section
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "አስተዋይ ረዳት ሞዴል / Optional LiteRT-LM Packs",
                    style = MaterialTheme.typography.titleMedium.forBilingualText("አስተዋይ"),
                    color = MaterialTheme.colorScheme.onSurface
                )

                availableSlmEntries.forEach { entry ->
                    val state = uiState.states[entry.id] ?: DownloadState.Idle
                    val tag = if (entry.id == "gemma_3_270m_compact") "btn_slm_download" else "btn_download_${entry.id}"
                    ModelPackCard(
                        entry = entry,
                        state = state,
                        customUrl = uiState.customUrls[entry.id],
                        extraStatusText = entry.licenseNote,
                        primaryTestTag = tag,
                        onDownloadOrPause = { onToggleModelDownload(entry.id) },
                        onDelete = { onDeleteModel(entry.id) },
                        onReverify = { onReverifyModel(entry.id) },
                        onEditUrl = { editingUrlEntry = entry }
                    )
                }

                // Local Intent Extraction Playground
                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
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
                                text = "Local Intent Playground",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (copiedJson) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(
                                    1.dp,
                                    if (copiedJson) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        clipboard.setText(AnnotatedString(uiState.playgroundOutputJson))
                                        copiedJson = true
                                        scope.launch {
                                            delay(1_800)
                                            copiedJson = false
                                        }
                                    }
                                    .testTag("btn_copy_json")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (copiedJson) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
                                        contentDescription = "Copy JSON output",
                                        tint = if (copiedJson) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = if (copiedJson) "Copied ✓" else "Copy JSON",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (copiedJson) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }

                        // Sample Prompt Chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PLAYGROUND_SAMPLES.forEach { (label, prompt) ->
                                Surface(
                                    shape = CircleShape,
                                    color = if (uiState.playgroundInput == prompt) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surfaceContainerHigh
                                    },
                                    border = BorderStroke(
                                        1.dp,
                                        if (uiState.playgroundInput == prompt) {
                                            MaterialTheme.colorScheme.primary
                                        } else {
                                            MaterialTheme.colorScheme.outlineVariant
                                        }
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(CircleShape)
                                        .clickable { onApplyPlaygroundSample(prompt) }
                                        .testTag("chip_sample_${label.lowercase()}")
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier.padding(horizontal = 14.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            style = MaterialTheme.typography.labelLarge,
                                            color = if (uiState.playgroundInput == prompt) {
                                                MaterialTheme.colorScheme.onPrimaryContainer
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            }
                                        )
                                    }
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            OutlinedTextField(
                                value = uiState.playgroundInput,
                                onValueChange = onPlaygroundInputChange,
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                textStyle = MaterialTheme.typography.bodyMedium.forBilingualText(
                                    uiState.playgroundInput
                                ),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                    focusedTextColor = MaterialTheme.colorScheme.onSurface,
                                    unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("playground_input")
                            )
                            Button(
                                onClick = onRunPlayground,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                ),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_playground_parse")
                            ) {
                                Text(
                                    text = "Parse",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp)
                        ) {
                            Text(
                                text = uiState.playgroundOutputJson,
                                style = MonoSmallStyle.forBilingualText(
                                    uiState.playgroundOutputJson,
                                    MonoSmallStyle.fontFamily!!
                                ),
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    editingUrlEntry?.let { entry ->
        var urlDraft by remember(entry.id) { mutableStateOf(uiState.customUrls[entry.id].orEmpty()) }
        AlertDialog(
            onDismissRequest = { editingUrlEntry = null },
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = "HTTPS Endpoint • ${entry.displayName}",
                    style = MaterialTheme.typography.titleMedium.forBilingualText(entry.displayName),
                    color = MaterialTheme.colorScheme.onSurface
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Provide a direct HTTPS model URL (.bin / .tflite / .task) supporting HTTP Range requests. Leave empty to restore the default catalog URL.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = urlDraft,
                        onValueChange = { urlDraft = it },
                        placeholder = { Text("https://example.com/model.task") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("input_custom_model_url")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveCustomUrl(entry.id, urlDraft)
                        editingUrlEntry = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Save URL")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { editingUrlEntry = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun ModelPackCard(
    entry: ModelCatalogEntry,
    state: DownloadState,
    customUrl: String?,
    extraStatusText: String,
    primaryTestTag: String,
    onDownloadOrPause: () -> Unit,
    onDelete: () -> Unit,
    onReverify: () -> Unit,
    onEditUrl: () -> Unit,
    secondaryButtonLabel: String? = null,
    secondaryButtonEnabled: Boolean = true,
    secondaryButtonTestTag: String? = null,
    onSecondaryClick: (() -> Unit)? = null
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
                StatusPill(
                    text = when (state) {
                        is DownloadState.Ready -> when {
                            state.isSimulated -> "Ready (Demo)"
                            state.sha256Verified -> "SHA-256 Verified"
                            else -> "Ready • Hash Saved"
                        }
                        is DownloadState.Verifying -> "Verifying..."
                        is DownloadState.Downloading -> if (state.isSimulated) "Simulating" else "HTTP ${state.httpStatus}"
                        is DownloadState.Paused -> "Paused"
                        is DownloadState.Failed -> "Failed"
                        DownloadState.Idle -> "Not Downloaded"
                    },
                    containerColor = when (state) {
                        is DownloadState.Ready -> MaterialTheme.colorScheme.primaryContainer
                        is DownloadState.Failed -> MaterialTheme.colorScheme.errorContainer
                        is DownloadState.Downloading -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = when (state) {
                        is DownloadState.Ready -> MaterialTheme.colorScheme.onPrimaryContainer
                        is DownloadState.Failed -> MaterialTheme.colorScheme.onErrorContainer
                        is DownloadState.Downloading -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    borderColor = when (state) {
                        is DownloadState.Ready -> MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                        is DownloadState.Failed -> MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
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
                        text = when (state) {
                            is DownloadState.Downloading -> {
                                val speed = String.format(Locale.US, "%.1f", state.speedMbps)
                                val tag = if (state.isSimulated) "Demo" else if (state.rangeSupported) "HTTP 206" else "HTTP 200"
                                "$speed MB/s • $tag"
                            }
                            is DownloadState.Paused -> if (state.isSimulated) "Paused (Demo)" else "Paused • .part saved"
                            is DownloadState.Verifying -> "Checking SHA-256"
                            is DownloadState.Ready -> if (isSimulatedReady) "Demo Pack" else "SHA: ${state.sha256Short}"
                            is DownloadState.Failed -> state.message
                            DownloadState.Idle -> "Idle"
                        },
                        style = MonoSmallStyle,
                        color = if (state is DownloadState.Failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp)
                    )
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

            // Action Row: Download/Pause/Ready + Secondary (Test or Re-verify) + URL + Delete
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val buttonLabel = when (state) {
                    is DownloadState.Downloading -> "Pause"
                    is DownloadState.Ready -> "Ready ✓"
                    is DownloadState.Verifying -> "Checking"
                    is DownloadState.Paused -> "Resume"
                    is DownloadState.Failed -> "Retry"
                    DownloadState.Idle -> "Download"
                }

                if (isReady) {
                    // High-contrast Ready ✓ pill button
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
                            modifier = Modifier.padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = buttonLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                } else {
                    Button(
                        onClick = onDownloadOrPause,
                        enabled = state !is DownloadState.Verifying,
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
                        Text(text = buttonLabel, style = MaterialTheme.typography.labelLarge)
                    }
                }

                if (secondaryButtonLabel != null && onSecondaryClick != null) {
                    OutlinedButton(
                        onClick = onSecondaryClick,
                        enabled = secondaryButtonEnabled,
                        shape = CircleShape,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .let { if (secondaryButtonTestTag != null) it.testTag(secondaryButtonTestTag) else it }
                    ) {
                        Text(
                            text = secondaryButtonLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                } else if (isReady) {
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

                Spacer(modifier = Modifier.weight(1f))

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
