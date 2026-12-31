package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.engine.DeterministicPlanner
import com.example.model.ActionPlan
import com.example.model.CommandStatus
import com.example.model.OfflineNoteRecord
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import com.example.model.VoiceCommandRecord
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Focused ViewModel for local command history, audit logs, and offline note CRUD.
 */
class HistoryViewModel(
    private val container: AppContainer,
    private val preferencesProvider: () -> UserPreferences = { UserPreferences() },
    private val onEmitSnackbar: (String) -> Unit = {},
    externalScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    val commandHistory: StateFlow<List<VoiceCommandRecord>> = container.historyRepository.commands
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val offlineNotes: StateFlow<List<OfflineNoteRecord>> = container.historyRepository.notes
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), emptyList())

    suspend fun logCommand(
        plan: ActionPlan,
        status: CommandStatus,
        auditSource: String = "VOICE_HUB",
        summaryOverride: String? = null
    ) {
        container.historyRepository.logCommand(
            VoiceCommandRecord(
                transcriptAmharic = plan.transcript,
                englishSummary = summaryOverride ?: when {
                    status == CommandStatus.BLOCKED -> "${plan.englishSummary} • Blocked by Safety Gate"
                    status == CommandStatus.ABORTED && plan.safetyGateTriggered -> "${plan.englishSummary} • Blocked by Safety Gate"
                    else -> plan.englishSummary
                },
                intentType = plan.intentType,
                targetLabel = plan.targetPackage ?: plan.englishSummary,
                status = status,
                tierUsed = plan.tier,
                latencyMs = plan.latencyMs,
                safetyGateTriggered = plan.safetyGateTriggered || status == CommandStatus.BLOCKED,
                auditSource = auditSource,
                timestampMillis = System.currentTimeMillis()
            )
        )
    }

    suspend fun saveOfflineNoteNow(noteText: String) {
        container.historyRepository.saveOfflineNote(noteText)
    }

    fun editAndRerunCommand(record: VoiceCommandRecord, newTranscript: String) {
        scope.launch {
            val prefs = preferencesProvider()
            val cleaned = newTranscript.trim().ifBlank { record.transcriptAmharic }
            val plan = DeterministicPlanner.parseOrNull(cleaned)
                ?: container.slmPlanner.plan(cleaned)
            val blocked = SafetyPolicy.isHardBlocked(plan, prefs)
            if (blocked) {
                container.historyRepository.updateAndRerun(
                    id = record.id,
                    newTranscript = cleaned,
                    newSummary = "${plan.englishSummary} • Blocked by Safety Gate",
                    newStatus = CommandStatus.BLOCKED,
                    auditSource = "SAFETY_GATE"
                )
                onEmitSnackbar("በደህንነት ተከልክሏል / Blocked by Safety Gate")
                return@launch
            }
            if (plan is ActionPlan.SaveNote) {
                container.historyRepository.saveOfflineNote(plan.noteText)
            }
            val outcome = container.actionExecutor.execute(plan, prefs)
            container.historyRepository.updateAndRerun(
                id = record.id,
                newTranscript = cleaned,
                newSummary = if (outcome.success) plan.englishSummary else outcome.message,
                newStatus = if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
                auditSource = "HISTORY_EDIT"
            )
            onEmitSnackbar(outcome.message)
        }
    }

    fun retryHistoryCommand(record: VoiceCommandRecord) {
        scope.launch {
            val prefs = preferencesProvider()
            val plan = DeterministicPlanner.parseOrNull(record.transcriptAmharic)
                ?: container.slmPlanner.plan(record.transcriptAmharic)
            val blocked = SafetyPolicy.isHardBlocked(plan, prefs)
            if (blocked) {
                container.historyRepository.updateStatus(record.id, CommandStatus.BLOCKED, auditSource = "SAFETY_GATE")
                onEmitSnackbar("በደህንነት ተከልክሏል / Blocked by Safety Gate")
                return@launch
            }
            val outcome = container.actionExecutor.execute(plan, prefs)
            container.historyRepository.updateStatus(
                id = record.id,
                status = if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
                auditSource = "HISTORY_RETRY"
            )
            onEmitSnackbar(outcome.message)
        }
    }

    fun addOfflineNote(content: String) {
        val cleaned = content.trim()
        if (cleaned.isEmpty()) return
        scope.launch {
            container.historyRepository.saveOfflineNote(cleaned)
            onEmitSnackbar("ማስታወሻ ተቀምጧል / Saved offline note")
        }
    }

    fun updateOfflineNote(id: Long, newContent: String) {
        val cleaned = newContent.trim()
        if (cleaned.isEmpty()) return
        scope.launch {
            container.historyRepository.updateOfflineNote(id, cleaned)
            onEmitSnackbar("ማስታወሻ ተዘምኗል / Note updated")
        }
    }

    fun deleteOfflineNote(id: Long) {
        scope.launch {
            container.historyRepository.deleteOfflineNote(id)
            onEmitSnackbar("ማስታወሻ ተሰርዟል / Note deleted")
        }
    }

    fun shareOfflineNote(content: String) {
        val outcome = container.shareNote(content)
        if (outcome.isError) {
            onEmitSnackbar(outcome.message)
        }
    }

    fun clearLocalHistory() {
        scope.launch {
            container.historyRepository.clearAll()
            onEmitSnackbar("ታሪክ እና ማስታወሻዎች ተሰርዘዋል / Local history cleared")
        }
    }
}
