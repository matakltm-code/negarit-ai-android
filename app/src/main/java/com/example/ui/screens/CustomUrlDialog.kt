package com.example.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.engine.NegaritModelCatalog
import com.example.model.ModelCatalogEntry
import com.example.ui.theme.forBilingualText

@Composable
fun CustomUrlDialog(
    entry: ModelCatalogEntry,
    initialUrl: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
    autoDownloadOnSave: Boolean = false,
    onUseDemoMode: (() -> Unit)? = null
) {
    var urlDraft by remember(entry.id) { mutableStateOf(initialUrl) }
    val validationError = remember(urlDraft) { NegaritModelCatalog.validateCustomHttpsUrl(urlDraft) }
    val fileExt = entry.formatTag.trimStart('.').lowercase().ifBlank { "bin" }
    val canAutoDownload = autoDownloadOnSave && urlDraft.isNotBlank() && validationError == null

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = if (autoDownloadOnSave) {
                    "Download • ${entry.displayName}"
                } else {
                    "HTTPS Endpoint • ${entry.displayName}"
                },
                style = MaterialTheme.typography.titleMedium.forBilingualText(entry.displayName),
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Enter a direct HTTPS link (.bin / .tflite / .task) from your host, GitHub Release, or authorized Hugging Face mirror supporting HTTP Range resume.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = urlDraft,
                    onValueChange = { urlDraft = it },
                    placeholder = { Text("https://your-host.org/models/${entry.id}.$fileExt") },
                    singleLine = true,
                    isError = validationError != null,
                    supportingText = {
                        Text(
                            text = validationError ?: "Leave empty to clear custom URL.",
                            style = MaterialTheme.typography.bodySmall,
                            color = if (validationError != null) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("input_custom_model_url")
                )
                if (onUseDemoMode != null) {
                    Text(
                        text = "No download link handy? Switch to offline Demo Mode to preview this pack immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(urlDraft.trim()) },
                enabled = validationError == null,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("btn_save_custom_url")
            ) {
                Text(if (canAutoDownload) "Save & Download" else "Save URL")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                if (onUseDemoMode != null) {
                    TextButton(
                        onClick = onUseDemoMode,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("btn_dialog_use_demo")
                    ) {
                        Text("Use Demo")
                    }
                }
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        }
    )
}
