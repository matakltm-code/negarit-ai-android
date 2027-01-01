package io.github.hackoilll000.trbflow.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hackoilll000.trbflow.core.safety.SensitivePackageGuard
import io.github.hackoilll000.trbflow.ui.FreefallViewModel
import io.github.hackoilll000.trbflow.ui.components.TrbSectionCard
import io.github.hackoilll000.trbflow.ui.theme.TrbIcons

@Composable
fun SettingsScreen(viewModel: FreefallViewModel) {
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val a2a by viewModel.a2aServerState.collectAsStateWithLifecycle()

    var wakeWordsDraft by remember(settings.customWakeWordsCsv) { mutableStateOf(settings.customWakeWordsCsv) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Local A2A Protocol Server (127.0.0.1:8765)
        item {
            TrbSectionCard(
                title = "Local A2A Protocol Server",
                subtitle = if (a2a.isRunning) {
                    "Listening at ${a2a.baseUrl} • ${a2a.lastRequestSummary}"
                } else {
                    "Expose JARVIS Phone OS over JSON-RPC 2.0 to Termux/LAN agents (127.0.0.1:8765)"
                },
                icon = TrbIcons.Code,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Enable Local A2A HTTP Server", style = MaterialTheme.typography.titleMedium)
                        Text("GET /.well-known/agent.json & POST /a2a", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.a2aServerEnabled,
                        onCheckedChange = { enabled -> viewModel.toggleA2aServer(enabled, settings.a2aRequireToken) },
                        modifier = Modifier.testTag("a2a_server_toggle"),
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Require Bearer 'local-token'", style = MaterialTheme.typography.titleMedium)
                        Text("Protects POST /a2a against unauthorized local callers", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.a2aRequireToken,
                        onCheckedChange = { req -> viewModel.toggleA2aServer(settings.a2aServerEnabled, req) },
                    )
                }
                if (!a2a.errorText.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(a2a.errorText!!, color = MaterialTheme.colorScheme.error)
                }
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "curl http://127.0.0.1:8765/.well-known/agent.json\n\n" +
                            "curl -X POST http://127.0.0.1:8765/a2a \\\n" +
                            "  -H 'Content-Type: application/json' \\\n" +
                            "  -H 'Authorization: Bearer local-token' \\\n" +
                            "  -d '{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tasks/send\",\"params\":{\"goal\":\"Open Settings\"}}'",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }

        // Offline Voice & Wake-Word Config
        item {
            TrbSectionCard(
                title = "Offline Voice & Wake-Word Engine",
                subtitle = "Instant voice commands or require wake words (jarvis / fire / ops / trb).",
                icon = TrbIcons.RecordVoiceOver,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Require Wake Word", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = settings.wakeWordEnabled,
                        onCheckedChange = { viewModel.setWakeWordConfig(it, wakeWordsDraft) },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = wakeWordsDraft,
                    onValueChange = { wakeWordsDraft = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Wake words (comma separated)") },
                )
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Spoken TTS Feedback", style = MaterialTheme.typography.titleMedium)
                    Switch(
                        checked = settings.spokenFeedbackEnabled,
                        onCheckedChange = { viewModel.setVoiceSettings(settings.voiceLanguageTag, it) },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Button(onClick = { viewModel.setWakeWordConfig(settings.wakeWordEnabled, wakeWordsDraft) }) {
                    Text("Save Voice Config")
                }
            }
        }

        // Safety & Privacy Guardrails
        item {
            TrbSectionCard(
                title = "Safety Guardrails & Hard-Blocked Apps",
                subtitle = "${SensitivePackageGuard.allHardBlockedPackages().size}+ banking, UPI, password manager & lock-screen packages hard-blocked.",
                icon = TrbIcons.Shield,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Human-in-the-Loop Confirmation", style = MaterialTheme.typography.titleMedium)
                        Text("Pauses before send, delete, purchase, or external publish actions", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(
                        checked = settings.actionConfirmBeforeSensitives,
                        onCheckedChange = {
                            viewModel.setSafetyPreferences(settings.localContextLength, settings.maxStepsPerTask, it)
                        },
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Emergency Kill Switch: Physical Volume Down key + floating red STOP button abort execution in <50ms.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.tertiary,
                )
            }
        }
    }
}
