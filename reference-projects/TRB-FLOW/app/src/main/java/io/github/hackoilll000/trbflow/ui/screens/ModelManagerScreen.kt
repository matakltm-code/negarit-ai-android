package io.github.hackoilll000.trbflow.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hackoilll000.trbflow.R
import io.github.hackoilll000.trbflow.core.llm.LocalLlmBackend
import io.github.hackoilll000.trbflow.ui.FreefallViewModel
import io.github.hackoilll000.trbflow.ui.components.OfflineVoicePackCard
import io.github.hackoilll000.trbflow.ui.components.TrbSectionCard
import io.github.hackoilll000.trbflow.ui.theme.TrbIcons
import java.util.Locale

@Composable
fun ModelManagerScreen(viewModel: FreefallViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val runtime by viewModel.localRuntimeState.collectAsStateWithLifecycle()
    val download by viewModel.downloadState.collectAsStateWithLifecycle()
    val downloaded by viewModel.downloadedModels.collectAsStateWithLifecycle()
    val hfRepos by viewModel.hfSearchResults.collectAsStateWithLifecycle()
    val hfFiles by viewModel.hfSelectedRepoFiles.collectAsStateWithLifecycle()
    val hfBusy by viewModel.hfBusyMessage.collectAsStateWithLifecycle()
    val voicePackState by viewModel.voicePackState.collectAsStateWithLifecycle()
    val embeddedMetrics by viewModel.embeddedMetrics.collectAsStateWithLifecycle()
    val bridgeMetrics by viewModel.bridgeMetrics.collectAsStateWithLifecycle()
    val ggufImportStatus by viewModel.ggufImportStatus.collectAsStateWithLifecycle()
    val bridgeProbeStatus by viewModel.bridgeProbeStatus.collectAsStateWithLifecycle()

    val activeMetrics = if (settings.localBackend == LocalLlmBackend.EMBEDDED_LLAMA_CPP) {
        embeddedMetrics
    } else {
        bridgeMetrics
    }

    var searchQuery by rememberSaveable { mutableStateOf("Qwen2.5 3B GGUF") }
    var bridgeUrlDraft by remember(settings.localBridgeUrl) { mutableStateOf(settings.localBridgeUrl) }
    var bridgeModelDraft by remember(settings.localBridgeModel) { mutableStateOf(settings.localBridgeModel) }

    val ggufPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            viewModel.importGgufFromUri(uri)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
                    .clip(MaterialTheme.shapes.large),
            ) {
                Image(
                    painter = painterResource(R.drawable.img_hf_models_banner),
                    contentDescription = "Zero-Cost Local AI Hub",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background.copy(alpha = 0.64f),
                ) {}
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(14.dp),
                ) {
                    Text("Local AI Model Manager", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text("100% Free • Zero API Keys • Embedded llama.cpp & Local Bridge", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }

        // Backend A vs Backend B Selector + Live RAM / TPS Meter
        item {
            TrbSectionCard(
                title = "Zero-Cost Local AI Brain",
                subtitle = "Active: ${activeMetrics.activeModelName}",
                icon = TrbIcons.Memory,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LocalLlmBackend.entries.forEach { backend ->
                        FilterChip(
                            selected = settings.localBackend == backend,
                            onClick = { viewModel.setLocalBackend(backend) },
                            label = { Text(backend.displayName) },
                            modifier = Modifier.testTag("backend_chip_${backend.wireName}"),
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = String.format(
                                Locale.US,
                                "RAM Used: %d / %d MB • Speed: %.2f tok/s",
                                activeMetrics.ramUsedMb,
                                activeMetrics.ramTotalMb,
                                activeMetrics.tokensPerSec,
                            ),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Low-RAM mmap: ${if (activeMetrics.lowRamMmapActive) "Enabled" else "Off"} • KV-Cache Prefix Reuse: ${if (activeMetrics.kvCacheReused) "HIT" else "Ready"} • Grammar: GBNF JSON",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { ggufPickerLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier.testTag("import_gguf_button"),
                    ) {
                        Text("Import .gguf")
                    }
                    if (runtime.loadedModelId != null) {
                        OutlinedButton(onClick = viewModel::unloadLocalModel) {
                            Text("Unload")
                        }
                    }
                }
                if (ggufImportStatus.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(ggufImportStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }

                if (download.isDownloading) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text("${download.activeFileName}: ${download.statusText}", style = MaterialTheme.typography.bodyMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    LinearProgressIndicator(progress = { download.progress }, modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        String.format(Locale.US, "%.1f / %.1f MB • %.2f MB/s", download.downloadedMb, download.totalMb, download.speedMbps),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
                if (!download.errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(download.errorText!!, color = MaterialTheme.colorScheme.error)
                }
            }
        }

        // Backend B: Termux llama-server / Ollama / Local PC Bridge
        item {
            TrbSectionCard(
                title = "Backend B • Local OpenAI-Compatible Bridge",
                subtitle = "Connect Termux llama-server, Ollama, or local LAN PC (api_key = \"local-free\").",
                icon = TrbIcons.Code,
            ) {
                OutlinedTextField(
                    value = bridgeUrlDraft,
                    onValueChange = { bridgeUrlDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Bridge Base URL") },
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = bridgeModelDraft,
                    onValueChange = { bridgeModelDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Model ID (e.g. qwen2.5:3b or gemma3:4b)") },
                    singleLine = true,
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.saveLocalBridgeConfig(bridgeUrlDraft, bridgeModelDraft) },
                        modifier = Modifier.testTag("save_bridge_button"),
                    ) {
                        Text("Save Bridge")
                    }
                    OutlinedButton(
                        onClick = viewModel::probeLocalBridge,
                        modifier = Modifier.testTag("probe_bridge_button"),
                    ) {
                        Text("Test Bridge")
                    }
                }
                if (bridgeProbeStatus.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(bridgeProbeStatus, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        }

        item {
            OfflineVoicePackCard(
                packs = viewModel.availableVoicePacks,
                state = voicePackState,
                onDownload = viewModel::downloadVoicePack,
                onSelect = viewModel::selectVoicePack,
                onDelete = viewModel::deleteVoicePack,
            )
        }

        item {
            TrbSectionCard(
                title = "Recommended Offline GGUF Models",
                subtitle = "Zero-cost quantized models tuned for mobile RAM.",
                icon = TrbIcons.CloudDownload,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    viewModel.recommendedModels.forEach { spec ->
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(spec.title, style = MaterialTheme.typography.titleMedium)
                                    Text("${spec.sizeMb} MB • ${spec.minTierNote} • ${spec.quantization}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    Text(spec.description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Button(
                                    onClick = { viewModel.downloadRecommendedModel(spec) },
                                    enabled = !download.isDownloading,
                                ) { Text("Install") }
                            }
                        }
                    }
                }
            }
        }

        if (downloaded.isNotEmpty()) {
            item {
                Text("Installed GGUF Models", style = MaterialTheme.typography.titleLarge)
            }
            items(downloaded, key = { it.id }) { m ->
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(m.fileName, style = MaterialTheme.typography.titleMedium)
                            Text("${m.sizeBytes / (1024 * 1024)} MB • ${m.quantization}", style = MaterialTheme.typography.labelMedium)
                        }
                        Row {
                            if (m.isLoaded) {
                                OutlinedButton(onClick = viewModel::unloadLocalModel) { Text("Loaded") }
                            } else {
                                Button(onClick = { viewModel.loadDownloadedModel(m) }) { Text("Load") }
                            }
                            IconButton(onClick = { viewModel.deleteDownloadedModel(m) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete model")
                            }
                        }
                    }
                }
            }
        }

        item {
            TrbSectionCard(title = "Hugging Face GGUF Browser", subtitle = hfBusy.ifBlank { "Search community GGUF models directly" }, icon = Icons.Filled.Search) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        label = { Text("Search Hub") },
                    )
                    Button(onClick = { viewModel.searchHuggingFace(searchQuery) }) { Text("Search") }
                }
                if (hfRepos.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    hfRepos.take(6).forEach { repo ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(repo.repoId, style = MaterialTheme.typography.titleMedium)
                                Text("Downloads: ${repo.downloads}", style = MaterialTheme.typography.labelMedium)
                            }
                            OutlinedButton(onClick = { viewModel.inspectHfRepo(repo.repoId) }) { Text("Files") }
                        }
                    }
                }
                if (hfFiles.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    hfFiles.take(8).forEach { f ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(f.fileName, style = MaterialTheme.typography.bodyMedium)
                                Text("${f.sizeBytes / (1024 * 1024)} MB • ${f.quantization}", style = MaterialTheme.typography.labelSmall)
                            }
                            Button(onClick = { viewModel.downloadHfFile(f) }, enabled = !download.isDownloading) {
                                Text("Download")
                            }
                        }
                    }
                }
            }
        }
    }
}
