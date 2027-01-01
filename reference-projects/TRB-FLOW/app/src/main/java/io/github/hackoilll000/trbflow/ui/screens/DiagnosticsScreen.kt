package io.github.hackoilll000.trbflow.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hackoilll000.trbflow.BuildConfig
import io.github.hackoilll000.trbflow.ui.FreefallViewModel
import io.github.hackoilll000.trbflow.ui.components.TrbSectionCard

@Composable
fun DiagnosticsScreen(viewModel: FreefallViewModel) {
    val hw by viewModel.hardwareSnapshot.collectAsStateWithLifecycle()
    val perms by viewModel.permissionSnapshot.collectAsStateWithLifecycle()
    val runtime by viewModel.localRuntimeState.collectAsStateWithLifecycle()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val isTabletWide = maxWidth >= 700.dp

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (isTabletWide) {
                item {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            HardwareProfileCard(hw = hw, onRefresh = viewModel::refreshDiagnostics)
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            BuildAndPermissionsCard(hw = hw, perms = perms, runtimeStatus = runtime.statusMessage, fallback = runtime.nativeFallbackActive)
                        }
                    }
                }
            } else {
                item {
                    HardwareProfileCard(hw = hw, onRefresh = viewModel::refreshDiagnostics)
                }
                item {
                    BuildAndPermissionsCard(hw = hw, perms = perms, runtimeStatus = runtime.statusMessage, fallback = runtime.nativeFallbackActive)
                }
            }
        }
    }
}

@Composable
private fun HardwareProfileCard(
    hw: io.github.hackoilll000.trbflow.core.diagnostics.DeviceHardwareSnapshot,
    onRefresh: () -> Unit,
) {
    TrbSectionCard(
        title = "Device Hardware & ABI Safety Profile",
        subtitle = "${hw.manufacturer} ${hw.model} • Android ${hw.androidVersion}",
        icon = Icons.Filled.Build,
    ) {
        val profile = hw.performanceProfile
        Text("Tier: ${profile.tier.displayName}", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(6.dp))
        Text("Primary ABI: ${hw.abi} • Supported: ${hw.supportedAbis.joinToString(", ").ifBlank { hw.abi }}", style = MaterialTheme.typography.bodyMedium)
        Text("SoC / Chipset: ${hw.socLabel.ifBlank { "Standard ARM" }} • MediaTek Safe Mode: ${hw.isMediaTek}", style = MaterialTheme.typography.bodyMedium)
        Text("32-bit Legacy Cap: ${hw.is32BitOnly} • GPU Layers: ${profile.recommendedGpuLayers} (CPU-safe)", style = MaterialTheme.typography.bodyMedium)
        Text("RAM: ${hw.totalRamMb} MB (Free: ${hw.availableRamMb} MB)", style = MaterialTheme.typography.bodyMedium)
        Text("CPU Cores: ${hw.cpuCores} • Safe Threads: ${profile.recommendedThreads} • Batch: ${profile.recommendedBatchSize}", style = MaterialTheme.typography.bodyMedium)
        Text("Max Context: ${profile.recommendedContextLength} tokens • Max Model: ${profile.recommendedMaxModelMb} MB", style = MaterialTheme.typography.bodyMedium)
        Text("Storage Free: ${hw.freeStorageMb} MB • Download Streams: ${profile.downloadStreams}x", style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.height(10.dp))
        Button(onClick = onRefresh) { Text("Refresh Telemetry") }
    }
}

@Composable
private fun BuildAndPermissionsCard(
    hw: io.github.hackoilll000.trbflow.core.diagnostics.DeviceHardwareSnapshot,
    perms: io.github.hackoilll000.trbflow.core.permissions.PermissionSnapshot,
    runtimeStatus: String,
    fallback: Boolean,
) {
    TrbSectionCard(title = "Build, Runtime & Permission Snapshot") {
        Text("App ID: ${BuildConfig.APPLICATION_ID} v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})", style = MaterialTheme.typography.labelMedium)
        Spacer(modifier = Modifier.height(6.dp))
        Text("Local GGUF Runtime: $runtimeStatus", style = MaterialTheme.typography.bodyMedium)
        Text("Native Fallback Active: $fallback • Tablet Layout: ${hw.performanceProfile.isTabletLayout}", style = MaterialTheme.typography.bodyMedium)
        Spacer(modifier = Modifier.height(4.dp))
        Text("Mic: ${perms.microphoneGranted} • Accessibility: ${perms.accessibilityEnabled} (Live=${perms.accessibilityConnected})", style = MaterialTheme.typography.bodyMedium)
        Text("Overlay: ${perms.overlayGranted} • Screen Capture: ${perms.screenCaptureActive} • Online: ${perms.networkConnected}", style = MaterialTheme.typography.bodyMedium)
    }
}
