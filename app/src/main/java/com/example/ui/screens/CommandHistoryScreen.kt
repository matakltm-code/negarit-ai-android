package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.example.model.CommandStatus
import com.example.model.OfflineNoteRecord
import com.example.model.VoiceCommandRecord
import com.example.ui.theme.NotoSansEthiopicFamily

private enum class HistoryTab(val label: String) {
    COMMANDS("Commands"),
    NOTES("Notes")
}

@Composable
fun CommandHistoryScreen(
    records: List<VoiceCommandRecord>,
    notes: List<OfflineNoteRecord>,
    onEditAndRerun: (VoiceCommandRecord, String) -> Unit,
    onRetryCommand: (VoiceCommandRecord) -> Unit,
    onAddNote: (String) -> Unit,
    onUpdateNote: (Long, String) -> Unit,
    onDeleteNote: (Long) -> Unit,
    onShareNote: (String) -> Unit,
    onCopiedNote: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf(HistoryTab.COMMANDS) }
    var searchQuery by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(HistoryFilter.ALL) }
    var editingRecord by remember { mutableStateOf<VoiceCommandRecord?>(null) }
    var editDraft by remember { mutableStateOf("") }

    var showNoteComposer by remember { mutableStateOf(false) }
    var editingNote by remember { mutableStateOf<OfflineNoteRecord?>(null) }
    var noteDraft by remember { mutableStateOf("") }

    val clipboardManager = LocalClipboardManager.current

    val filteredRecords by remember(records, searchQuery, activeFilter) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            records.filter { rec ->
                val matchesStatus = when (activeFilter) {
                    HistoryFilter.ALL -> true
                    HistoryFilter.EXECUTED -> rec.status == CommandStatus.EXECUTED
                    HistoryFilter.PENDING -> rec.status == CommandStatus.PENDING
                    HistoryFilter.ABORTED -> rec.status == CommandStatus.ABORTED
                    HistoryFilter.BLOCKED -> rec.status == CommandStatus.BLOCKED
                }
                val matchesQuery = q.isEmpty() ||
                    rec.transcriptAmharic.lowercase().contains(q) ||
                    rec.englishSummary.lowercase().contains(q) ||
                    rec.targetLabel.lowercase().contains(q) ||
                    rec.auditSource.lowercase().contains(q)
                matchesStatus && matchesQuery
            }
        }
    }

    val filteredNotes by remember(notes, searchQuery) {
        derivedStateOf {
            val q = searchQuery.trim().lowercase()
            if (q.isEmpty()) notes else notes.filter { it.content.lowercase().contains(q) }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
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
                    HistoryTab.entries.forEach { tab ->
                        val selected = activeTab == tab
                        val count = if (tab == HistoryTab.COMMANDS) records.size else notes.size
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
                                )
                                .clickable { activeTab = tab }
                                .testTag("tab_${tab.name.lowercase()}"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${tab.label} ($count)",
                                style = MaterialTheme.typography.labelLarge,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            item {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = {
                        Text(
                            text = if (activeTab == HistoryTab.COMMANDS) {
                                "ፈልግ / Search commands or audit source..."
                            } else {
                                "ፈልግ / Search offline notes..."
                            },
                            style = MaterialTheme.typography.bodyMedium.copy(fontFamily = NotoSansEthiopicFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Filled.Search,
                            contentDescription = "Search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    singleLine = true,
                    shape = CircleShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
                        focusedBorderColor = MaterialTheme.colorScheme.primary,
                        unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("history_search_input")
                )
            }

            if (activeTab == HistoryTab.COMMANDS) {
                commandHistoryItems(
                    filteredRecords = filteredRecords,
                    activeFilter = activeFilter,
                    onSelectFilter = { activeFilter = it },
                    editingRecord = editingRecord,
                    editDraft = editDraft,
                    onEditDraftChange = { editDraft = it },
                    onStartEdit = { rec ->
                        editingRecord = rec
                        editDraft = rec.transcriptAmharic
                    },
                    onCancelEdit = { editingRecord = null },
                    onSaveEdit = { rec, draft ->
                        onEditAndRerun(rec, draft)
                        editingRecord = null
                    },
                    onRetryCommand = onRetryCommand
                )
            } else {
                offlineNotesItems(
                    filteredNotes = filteredNotes,
                    showNoteComposer = showNoteComposer,
                    editingNote = editingNote,
                    noteDraft = noteDraft,
                    onNoteDraftChange = { noteDraft = it },
                    onStartNewNote = {
                        editingNote = null
                        noteDraft = ""
                        showNoteComposer = true
                    },
                    onCancelNote = {
                        showNoteComposer = false
                        editingNote = null
                        noteDraft = ""
                    },
                    onSaveNote = {
                        val current = editingNote
                        if (current != null) {
                            onUpdateNote(current.id, noteDraft)
                        } else {
                            onAddNote(noteDraft)
                        }
                        showNoteComposer = false
                        editingNote = null
                        noteDraft = ""
                    },
                    onCopyNote = { content ->
                        clipboardManager.setText(AnnotatedString(content))
                        onCopiedNote()
                    },
                    onShareNote = onShareNote,
                    onEditNote = { note ->
                        showNoteComposer = false
                        editingNote = note
                        noteDraft = note.content
                    },
                    onDeleteNote = onDeleteNote
                )
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}
