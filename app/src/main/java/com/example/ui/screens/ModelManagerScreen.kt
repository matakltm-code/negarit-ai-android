package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.NegaritModelCatalog
import com.example.model.DownloadState
import com.example.model.FeatureGateState
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind
import com.example.ui.ModelManagerUiState
import com.example.ui.components.StatusPill
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun ModelManagerScreen(
    uiState: ModelManagerUiState,
    featureGates: FeatureGateState,
    wifiOnly: Boolean,
    onToggleWifiOnly: (Boolean) -> Unit,
    onToggleSimulatedDemo: (Boolean) -> Unit,
    onRunAsrTest: () -> Unit,
    onTestSlm: (String) -> Unit,
    onToggleModelDownload: (String) -> Unit,
    onCancelModelDownload: (String) -> Unit,
    onKeepExistingModel: (String) -> Unit,
    onUpdateModelToLatest: (String) -> Unit,
    onDeleteModel: (String) -> Unit,
    onReverifyModel: (String) -> Unit,
    onSaveCustomUrl: (String, String) -> Unit,
    onDismissFeedback: () -> Unit,
    onPlaygroundInputChange: (String) -> Unit,
    onApplyPlaygroundSample: (String) -> Unit,
    onRunPlayground: () -> Unit,
    modifier: Modifier = Modifier,
    onSaveCustomUrlAndDownload: (String, String) -> Unit = { id, url -> onSaveCustomUrl(id, url) }
) {
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()
    var gemmaSectionOffsetPx by remember { mutableIntStateOf(0) }
    var editingUrlEntry by remember { mutableStateOf<ModelCatalogEntry?>(null) }
    var autoDownloadAfterUrlSave by remember { mutableStateOf(false) }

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
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StorageOverviewCard(
                freeStorageLabel = uiState.freeStorageLabel,
                totalFootprintMb = uiState.totalFootprintMb,
                totalAvailableCatalogMb = uiState.totalAvailableCatalogMb
            )

            val hasAnyConfiguredUrl = NegaritModelCatalog.hasConfiguredLiveBaseUrl() || uiState.customUrls.isNotEmpty()
            // Explicit Download Mode & Wi-Fi Policy Card
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                borderColor = when {
                    uiState.simulatedDemoMode -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                    hasAnyConfiguredUrl -> MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant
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
                                text = when {
                                    uiState.simulatedDemoMode ->
                                        "Offline preview enabled. Turn off for live HTTPS downloads (requires a valid model URL)."
                                    hasAnyConfiguredUrl ->
                                        "Live HTTPS mode active (OkHttp Range + SHA-256 verification)."
                                    else ->
                                        "Live HTTPS mode active — add a direct HTTPS URL on any model card below."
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
                                uncheckedThumbColor = MaterialTheme.colorScheme.outline,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                uncheckedBorderColor = MaterialTheme.colorScheme.outline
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
                        simulatedDemoMode = uiState.simulatedDemoMode,
                        hasLiveUrl = NegaritModelCatalog.hasUsableDownloadUrl(asrEntry, uiState.customUrls[asrEntry.id]),
                        testButtonLabel = if (uiState.isTestingAsr) "Testing..." else "Test",
                        testButtonEnabled = !uiState.isTestingAsr,
                        testButtonTestTag = "btn_test_asr",
                        onTestClick = onRunAsrTest,
                        onDownloadOrPause = { onToggleModelDownload(asrEntry.id) },
                        onCancel = { onCancelModelDownload(asrEntry.id) },
                        onKeepExisting = { onKeepExistingModel(asrEntry.id) },
                        onUpdateModel = { onUpdateModelToLatest(asrEntry.id) },
                        onDelete = { onDeleteModel(asrEntry.id) },
                        onReverify = { onReverifyModel(asrEntry.id) },
                        onEditUrl = {
                            autoDownloadAfterUrlSave = false
                            editingUrlEntry = asrEntry
                        },
                        onDownloadWithUrlPrompt = {
                            autoDownloadAfterUrlSave = true
                            editingUrlEntry = asrEntry
                        }
                    )
                }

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
            Column(
                modifier = Modifier.onGloballyPositioned { coords ->
                    gemmaSectionOffsetPx = coords.positionInParent().y.roundToInt()
                },
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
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
                        simulatedDemoMode = uiState.simulatedDemoMode,
                        hasLiveUrl = NegaritModelCatalog.hasUsableDownloadUrl(entry, uiState.customUrls[entry.id]),
                        testButtonLabel = "Test",
                        testButtonEnabled = true,
                        testButtonTestTag = "btn_test_${entry.id}",
                        onTestClick = { onTestSlm(entry.id) },
                        onDownloadOrPause = { onToggleModelDownload(entry.id) },
                        onCancel = { onCancelModelDownload(entry.id) },
                        onKeepExisting = { onKeepExistingModel(entry.id) },
                        onUpdateModel = { onUpdateModelToLatest(entry.id) },
                        onDelete = { onDeleteModel(entry.id) },
                        onReverify = { onReverifyModel(entry.id) },
                        onEditUrl = {
                            autoDownloadAfterUrlSave = false
                            editingUrlEntry = entry
                        },
                        onDownloadWithUrlPrompt = {
                            autoDownloadAfterUrlSave = true
                            editingUrlEntry = entry
                        }
                    )
                }

                IntentPlaygroundCard(
                    playgroundInput = uiState.playgroundInput,
                    playgroundOutputJson = uiState.playgroundOutputJson,
                    featureGates = featureGates,
                    onBadgeClickWhenLocked = {
                        scope.launch { scrollState.animateScrollTo(gemmaSectionOffsetPx) }
                    },
                    onPlaygroundInputChange = onPlaygroundInputChange,
                    onApplyPlaygroundSample = onApplyPlaygroundSample,
                    onRunPlayground = onRunPlayground
                )
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    editingUrlEntry?.let { entry ->
        CustomUrlDialog(
            entry = entry,
            initialUrl = uiState.customUrls[entry.id].orEmpty(),
            autoDownloadOnSave = autoDownloadAfterUrlSave,
            onDismiss = {
                editingUrlEntry = null
                autoDownloadAfterUrlSave = false
            },
            onSave = { url ->
                val shouldDownload = autoDownloadAfterUrlSave && url.isNotBlank()
                editingUrlEntry = null
                autoDownloadAfterUrlSave = false
                if (shouldDownload) {
                    onSaveCustomUrlAndDownload(entry.id, url)
                } else {
                    onSaveCustomUrl(entry.id, url)
                }
            },
            onUseDemoMode = if (!uiState.simulatedDemoMode) {
                {
                    editingUrlEntry = null
                    autoDownloadAfterUrlSave = false
                    onToggleSimulatedDemo(true)
                }
            } else {
                null
            }
        )
    }
}
