package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.PersistedModelRecord
import com.example.engine.DeterministicPlanner
import com.example.engine.ManifestValidationResult
import com.example.engine.ModelManifestValidator
import com.example.engine.NegaritModelCatalog
import com.example.model.AccessibilityMode
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.AudioCaptureMode
import com.example.model.CommandStatus
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.model.OfflineNoteRecord
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import com.example.model.VoiceCommandRecord
import com.example.model.VoicePipelineState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class PendingConfirmationState(
    val plan: ActionPlan,
    val remainingSeconds: Float = 5.0f,
    val totalSeconds: Float = 5.0f,
    val isHardBlockedByPolicy: Boolean = false,
    val auditSource: String = "VOICE_HUB"
)

data class VoiceHubUiState(
    val isListening: Boolean = false,
    val pipelineState: VoicePipelineState = VoicePipelineState.Idle,
    val captureMode: AudioCaptureMode = AudioCaptureMode.SIMULATED,
    val transcriptText: String = "ለመናገር ይጫኑ — Tap the mic or pick a Quick Intent",
    val extractedIntentText: String = "ዝግጁ | Ready for offline voice command",
    val tierLatencyTag: String = "Tier 1 • Ready",
    val confirmation: PendingConfirmationState? = null,
    val executionBanner: String? = null,
    val executionBannerIsWarning: Boolean = false,
    val executionBannerIsError: Boolean = false,
    val showFloatingOverlayPreview: Boolean = false,
    val activeSampleIndex: Int = 0
)

data class ModelManagerUiState(
    val catalog: List<ModelCatalogEntry> = NegaritModelCatalog.entries,
    val states: Map<String, DownloadState> = emptyMap(),
    val customUrls: Map<String, String> = emptyMap(),
    val simulatedDemoMode: Boolean = true,
    val asrTestStatus: String = "Simulated • ~38ms latency estimate",
    val isTestingAsr: Boolean = false,
    val modelFeedback: String? = null,
    val freeStorageLabel: String = "Checking...",
    val playgroundInput: String = "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
    val playgroundOutputJson: String = """{ "intent": "SEND_SMS", "contact": "Elsa", "body": "ሰላም ነው", "tier": 1 }"""
) {
    val totalFootprintMb: Int
        get() = catalog
            .filter { it.isAvailable && states[it.id] is DownloadState.Ready }
            .sumOf { (it.sizeBytes / (1024L * 1024L)).toInt() }

    val totalAvailableCatalogMb: Int
        get() = catalog
            .filter { it.isAvailable }
            .sumOf { (it.sizeBytes / (1024L * 1024L)).toInt() }
}

class NegaritViewModel(
    private val container: AppContainer
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val commandHistory: StateFlow<List<VoiceCommandRecord>> = container.historyRepository.commands
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val offlineNotes: StateFlow<List<OfflineNoteRecord>> = container.historyRepository.notes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val audioDb: StateFlow<Float> = container.audioCaptureManager.currentDb
    val isVoiceServiceRunning: StateFlow<Boolean> = container.isVoiceServiceRunning

    private val _voiceState = MutableStateFlow(VoiceHubUiState())
    val voiceState: StateFlow<VoiceHubUiState> = _voiceState.asStateFlow()

    private val _modelState = MutableStateFlow(ModelManagerUiState())
    val modelState: StateFlow<ModelManagerUiState> = _modelState.asStateFlow()

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var countdownJob: Job? = null
    private var listenJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()
    private val cancelFlags = mutableMapOf<String, AtomicBoolean>()

    init {
        viewModelScope.launch {
            hydrateModelState()
        }
        viewModelScope.launch {
            container.audioCaptureManager.isLiveAudio.collect { live ->
                _voiceState.update { state ->
                    if (state.isListening) {
                        state.copy(
                            captureMode = if (live) AudioCaptureMode.LIVE_AUDIO else AudioCaptureMode.SIMULATED
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    private suspend fun hydrateModelState() {
        val simulatedMode = container.preferencesRepository.getSimulatedDemoModels()
        val persisted = container.preferencesRepository.loadModelRecords()
        val customUrls = persisted.mapNotNull { (id, rec) ->
            rec.customUrl.takeIf { it.isNotBlank() }?.let { id to it }
        }.toMap()

        val resolvedStates = mutableMapOf<String, DownloadState>()
        NegaritModelCatalog.entries.filter { it.isAvailable }.forEach { entry ->
            val diskState = container.downloader.inspectLocalState(entry)
            if (diskState != null) {
                resolvedStates[entry.id] = diskState
            } else {
                val rec = persisted[entry.id]
                resolvedStates[entry.id] = when (rec?.status) {
                    "ready" -> {
                        if (rec.isSimulated) {
                            DownloadState.Ready(
                                localPath = rec.localPath.ifBlank { "simulated/${entry.id}.bin" },
                                sha256Verified = false,
                                latencyMs = if (entry.id == "amharic_tiny_asr_int4") 38 else 115,
                                isSimulated = true,
                                sha256Short = rec.sha256Short.ifBlank { "demo-pack" }
                            )
                        } else {
                            // Never mark a non-simulated model Ready if file is missing on disk.
                            DownloadState.Idle
                        }
                    }
                    "paused" -> DownloadState.Paused(
                        downloadedBytes = rec.downloadedBytes.coerceIn(0L, entry.sizeBytes),
                        totalBytes = rec.totalBytes.takeIf { it > 0L } ?: entry.sizeBytes,
                        isSimulated = rec.isSimulated
                    )
                    "failed" -> DownloadState.Failed(
                        message = rec.errorMessage.ifBlank { "Previous download failed" },
                        downloadedBytes = rec.downloadedBytes,
                        isSimulated = rec.isSimulated
                    )
                    else -> {
                        if (entry.id == "amharic_tiny_asr_int4" && simulatedMode && rec == null) {
                            DownloadState.Ready(
                                localPath = "simulated/amharic_tiny_asr_int4.bin",
                                sha256Verified = false,
                                latencyMs = 38,
                                isSimulated = true,
                                sha256Short = "demo-pack"
                            )
                        } else {
                            DownloadState.Idle
                        }
                    }
                }
            }
        }

        _modelState.update {
            it.copy(
                simulatedDemoMode = simulatedMode,
                customUrls = customUrls,
                states = resolvedStates,
                freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes())
            )
        }
    }

    private fun formatFreeStorage(bytes: Long): String {
        if (bytes <= 0L) return "Unknown"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.US, "%.1f GB Free", gb)
        } else {
            val mb = bytes / (1024.0 * 1024.0)
            String.format(Locale.US, "%.0f MB Free", mb)
        }
    }

    fun emitSnackbar(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    // ---- Onboarding & Preferences ----

    fun completeOnboarding() {
        viewModelScope.launch {
            container.preferencesRepository.setOnboardingComplete(true)
        }
    }

    fun setAccessibilityMode(mode: AccessibilityMode) {
        viewModelScope.launch {
            container.preferencesRepository.setAccessibilityMode(mode)
        }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            container.preferencesRepository.setLanguage(language)
        }
    }

    fun setVadSensitivityDb(db: Int) {
        viewModelScope.launch {
            container.preferencesRepository.setVadSensitivityDb(db)
        }
    }

    fun setVoiceConfirmationEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setVoiceConfirmationEnabled(enabled)
        }
    }

    fun setAlwaysAskEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setAlwaysAskEnabled(enabled)
        }
    }

    fun setBlockBankingAppsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setBlockBankingAppsEnabled(enabled)
        }
    }

    fun setDirectCallEnabled(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setDirectCallEnabled(enabled)
        }
    }

    fun setWifiOnlyDownload(wifiOnly: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setWifiOnlyDownload(wifiOnly)
        }
    }

    fun clearLocalHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
            emitSnackbar("ታሪክ እና ማስታወሻዎች ተሰርዘዋል / Local history cleared")
        }
    }

    // ---- Voice Hub ----

    fun toggleFloatingOverlayPreview() {
        _voiceState.update { it.copy(showFloatingOverlayPreview = !it.showFloatingOverlayPreview) }
    }

    fun hideFloatingOverlayPreview() {
        _voiceState.update { it.copy(showFloatingOverlayPreview = false) }
    }

    fun dismissExecutionBanner() {
        _voiceState.update { it.copy(executionBanner = null, executionBannerIsError = false) }
    }

    fun startVoiceCapture() {
        if (_voiceState.value.isListening) {
            stopVoiceCapture()
            return
        }
        countdownJob?.cancel()
        val currentIdx = _voiceState.value.activeSampleIndex
        val hasMic = container.audioCaptureManager.hasMicPermission()
        if (hasMic) {
            container.startVoiceService()
        }

        _voiceState.update {
            it.copy(
                isListening = true,
                pipelineState = VoicePipelineState.Recording,
                captureMode = if (hasMic && container.audioCaptureManager.isLiveAudio.value) {
                    AudioCaptureMode.LIVE_AUDIO
                } else {
                    AudioCaptureMode.SIMULATED
                },
                transcriptText = "እያዳመጠ ነው... / Listening...",
                extractedIntentText = "እየተነተነ ነው... | Analyzing speech...",
                tierLatencyTag = if (container.asrEngine.isNativeLoaded) "TinyASR • Live" else "TinyASR • Sim",
                confirmation = null,
                executionBanner = null,
                executionBannerIsWarning = false,
                executionBannerIsError = false,
                activeSampleIndex = currentIdx + 1
            )
        }

        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            val pcmJob = launch {
                container.audioCaptureManager.capturePcmBurst(durationMs = 1_300L)
            }

            container.asrEngine.transcribeStream(pcmFlow = null, sampleIndex = currentIdx)
                .collect { partial ->
                    val partialPlan = DeterministicPlanner.parseOrNull(partial.text)
                    _voiceState.update {
                        it.copy(
                            pipelineState = if (partial.isFinal) {
                                VoicePipelineState.Planning
                            } else {
                                VoicePipelineState.Transcribing
                            },
                            captureMode = if (!partial.isSimulated || container.audioCaptureManager.isLiveAudio.value) {
                                AudioCaptureMode.LIVE_AUDIO
                            } else {
                                AudioCaptureMode.SIMULATED
                            },
                            transcriptText = "\"${partial.text}\"",
                            extractedIntentText = if (partialPlan != null) {
                                "${partialPlan.amharicSummary} | ${partialPlan.englishSummary}"
                            } else {
                                "እየተነተነ ነው... | Matching offline intent..."
                            },
                            tierLatencyTag = if (partialPlan != null) {
                                "Tier ${partialPlan.tier} • ${partial.latencyMs}ms"
                            } else {
                                "TinyASR • ${partial.latencyMs}ms"
                            }
                        )
                    }
                    if (partial.isFinal) {
                        pcmJob.cancel()
                        container.audioCaptureManager.stop()
                        container.stopVoiceService()
                        _voiceState.update { it.copy(isListening = false) }
                        handleTranscript(partial.text, auditSource = "VOICE_HUB")
                    }
                }
        }
    }

    fun stopVoiceCapture() {
        val wasListening = _voiceState.value.isListening
        listenJob?.cancel()
        container.audioCaptureManager.stop()
        container.stopVoiceService()
        _voiceState.update { state ->
            if (wasListening && state.extractedIntentText.startsWith("እየተነተነ")) {
                state.copy(
                    isListening = false,
                    pipelineState = VoicePipelineState.Idle,
                    captureMode = AudioCaptureMode.SIMULATED,
                    extractedIntentText = "ቆሟል | Capture paused — tap mic to retry",
                    tierLatencyTag = "Tier 1 • Idle"
                )
            } else {
                state.copy(
                    isListening = false,
                    pipelineState = if (state.confirmation != null) {
                        VoicePipelineState.AwaitingConfirm
                    } else {
                        VoicePipelineState.Idle
                    },
                    captureMode = AudioCaptureMode.SIMULATED
                )
            }
        }
    }

    /** Global one-tap kill-switch: immediately aborts mic capture, foreground service, and pending confirmation. */
    fun killVoicePipeline() {
        val hadPending = _voiceState.value.confirmation
        listenJob?.cancel()
        countdownJob?.cancel()
        container.audioCaptureManager.stop()
        container.stopVoiceService()
        _voiceState.update {
            it.copy(
                isListening = false,
                pipelineState = VoicePipelineState.Idle,
                captureMode = AudioCaptureMode.SIMULATED,
                confirmation = null,
                executionBanner = "ቆሟል / Voice pipeline stopped",
                executionBannerIsWarning = true,
                executionBannerIsError = false,
                tierLatencyTag = "Tier 1 • Idle"
            )
        }
        if (hadPending != null) {
            viewModelScope.launch {
                logCommand(hadPending.plan, CommandStatus.ABORTED, auditSource = "KILL_SWITCH")
            }
        }
        emitSnackbar("ቆሟል / Voice pipeline stopped")
    }

    fun triggerQuickIntent(transcript: String) {
        listenJob?.cancel()
        container.audioCaptureManager.stop()
        container.stopVoiceService()
        _voiceState.update {
            it.copy(
                isListening = false,
                pipelineState = VoicePipelineState.Planning,
                captureMode = AudioCaptureMode.SIMULATED,
                executionBanner = null,
                executionBannerIsWarning = false,
                executionBannerIsError = false
            )
        }
        handleTranscript(transcript, auditSource = "QUICK_INTENT")
    }

    private fun handleTranscript(transcript: String, auditSource: String) {
        viewModelScope.launch {
            val plan = DeterministicPlanner.parseOrNull(transcript)
                ?: container.slmPlanner.plan(transcript)
            val prefs = preferences.value
            val needsConfirm = SafetyPolicy.requiresPhysicalConfirmation(plan, prefs)
            val hardBlocked = SafetyPolicy.isHardBlocked(plan, prefs)

            _voiceState.update {
                it.copy(
                    transcriptText = "\"$transcript\"",
                    extractedIntentText = "${plan.amharicSummary} | ${plan.englishSummary}",
                    tierLatencyTag = "Tier ${plan.tier} • ${plan.latencyMs}ms",
                    executionBanner = null,
                    executionBannerIsWarning = false,
                    executionBannerIsError = false
                )
            }

            if (needsConfirm) {
                container.actionExecutor.speakConfirmation(
                    text = plan.amharicSummary,
                    enabled = prefs.voiceConfirmationEnabled
                )
                startConfirmationCountdown(plan, hardBlocked, auditSource)
            } else {
                countdownJob?.cancel()
                _voiceState.update { it.copy(confirmation = null) }
                executeAndLog(plan, auditSource)
            }
        }
    }

    private fun startConfirmationCountdown(
        plan: ActionPlan,
        isHardBlocked: Boolean,
        auditSource: String
    ) {
        countdownJob?.cancel()
        _voiceState.update {
            it.copy(
                pipelineState = VoicePipelineState.AwaitingConfirm,
                confirmation = PendingConfirmationState(
                    plan = plan,
                    remainingSeconds = 5.0f,
                    totalSeconds = 5.0f,
                    isHardBlockedByPolicy = isHardBlocked,
                    auditSource = auditSource
                )
            )
        }
        countdownJob = viewModelScope.launch {
            var remaining = 5.0f
            while (remaining > 0f) {
                delay(100)
                remaining = (remaining - 0.1f).coerceAtLeast(0f)
                _voiceState.update { state ->
                    state.copy(
                        confirmation = state.confirmation?.copy(remainingSeconds = remaining)
                    )
                }
            }
            val timedOut = _voiceState.value.confirmation ?: return@launch
            val status = if (timedOut.isHardBlockedByPolicy) CommandStatus.BLOCKED else CommandStatus.ABORTED
            _voiceState.update {
                it.copy(
                    pipelineState = VoicePipelineState.Idle,
                    confirmation = null,
                    executionBanner = if (timedOut.isHardBlockedByPolicy) {
                        "በደህንነት ፖሊሲ ተከልክሏል / Timed out — Blocked by Safety Gate"
                    } else {
                        "Timed out safely — Action cancelled"
                    },
                    executionBannerIsWarning = true,
                    executionBannerIsError = false
                )
            }
            logCommand(
                plan = timedOut.plan,
                status = status,
                auditSource = if (timedOut.isHardBlockedByPolicy) "SAFETY_GATE" else timedOut.auditSource
            )
        }
    }

    fun confirmPendingAction(allowManualLaunch: Boolean = false) {
        countdownJob?.cancel()
        val pending = _voiceState.value.confirmation ?: return
        _voiceState.update { it.copy(confirmation = null) }

        val allowed = SafetyPolicy.canProceedWithManualLaunch(
            plan = pending.plan,
            preferences = preferences.value,
            userApprovedManualLaunch = allowManualLaunch
        )
        if (!allowed) {
            val msg = "በደህንነት ተከልክሏል / Blocked by Safety Gate — ${pending.plan.englishSummary}"
            _voiceState.update {
                it.copy(
                    pipelineState = VoicePipelineState.Error("Blocked by Safety Gate"),
                    executionBanner = msg,
                    executionBannerIsWarning = true,
                    executionBannerIsError = true
                )
            }
            emitSnackbar(msg)
            viewModelScope.launch {
                logCommand(pending.plan, CommandStatus.BLOCKED, auditSource = "SAFETY_GATE")
            }
            return
        }

        val auditSource = if (pending.isHardBlockedByPolicy && allowManualLaunch) {
            "MANUAL_OVERRIDE"
        } else {
            pending.auditSource
        }
        viewModelScope.launch {
            executeAndLog(pending.plan, auditSource = auditSource)
        }
    }

    fun cancelPendingAction() {
        countdownJob?.cancel()
        val pending = _voiceState.value.confirmation
        val status = if (pending?.isHardBlockedByPolicy == true) CommandStatus.BLOCKED else CommandStatus.ABORTED
        _voiceState.update {
            it.copy(
                pipelineState = VoicePipelineState.Idle,
                confirmation = null,
                executionBanner = "ተሰርዟል / Action Cancelled",
                executionBannerIsWarning = true,
                executionBannerIsError = false
            )
        }
        if (pending != null) {
            viewModelScope.launch {
                logCommand(
                    plan = pending.plan,
                    status = status,
                    auditSource = if (pending.isHardBlockedByPolicy) "SAFETY_GATE" else pending.auditSource
                )
            }
        }
    }

    private suspend fun executeAndLog(plan: ActionPlan, auditSource: String) {
        _voiceState.update { it.copy(pipelineState = VoicePipelineState.Executing) }
        if (plan is ActionPlan.SaveNote) {
            container.historyRepository.saveOfflineNote(plan.noteText)
        }
        val outcome = container.actionExecutor.execute(plan, preferences.value)
        _voiceState.update {
            it.copy(
                pipelineState = if (outcome.isError) {
                    VoicePipelineState.Error(outcome.message)
                } else {
                    VoicePipelineState.Done(outcome.message)
                },
                executionBanner = outcome.message,
                executionBannerIsWarning = outcome.usedFallbackBanner && !outcome.isError,
                executionBannerIsError = outcome.isError
            )
        }
        if (outcome.isError || outcome.usedFallbackBanner) {
            emitSnackbar(outcome.message)
        }
        logCommand(
            plan = plan,
            status = if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
            auditSource = auditSource,
            summaryOverride = if (outcome.success) null else outcome.message
        )
    }

    private suspend fun logCommand(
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

    // ---- Command History & Offline Notes ----

    fun editAndRerunCommand(record: VoiceCommandRecord, newTranscript: String) {
        viewModelScope.launch {
            val cleaned = newTranscript.trim().ifBlank { record.transcriptAmharic }
            val plan = DeterministicPlanner.parseOrNull(cleaned)
                ?: container.slmPlanner.plan(cleaned)
            val blocked = SafetyPolicy.isHardBlocked(plan, preferences.value)
            if (blocked) {
                container.historyRepository.updateAndRerun(
                    id = record.id,
                    newTranscript = cleaned,
                    newSummary = "${plan.englishSummary} • Blocked by Safety Gate",
                    newStatus = CommandStatus.BLOCKED,
                    auditSource = "SAFETY_GATE"
                )
                emitSnackbar("በደህንነት ተከልክሏል / Blocked by Safety Gate")
                return@launch
            }
            if (plan is ActionPlan.SaveNote) {
                container.historyRepository.saveOfflineNote(plan.noteText)
            }
            val outcome = container.actionExecutor.execute(plan, preferences.value)
            container.historyRepository.updateAndRerun(
                id = record.id,
                newTranscript = cleaned,
                newSummary = if (outcome.success) plan.englishSummary else outcome.message,
                newStatus = if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
                auditSource = "HISTORY_EDIT"
            )
            emitSnackbar(outcome.message)
        }
    }

    fun retryHistoryCommand(record: VoiceCommandRecord) {
        viewModelScope.launch {
            val plan = DeterministicPlanner.parseOrNull(record.transcriptAmharic)
                ?: container.slmPlanner.plan(record.transcriptAmharic)
            val blocked = SafetyPolicy.isHardBlocked(plan, preferences.value)
            if (blocked) {
                container.historyRepository.updateStatus(record.id, CommandStatus.BLOCKED, auditSource = "SAFETY_GATE")
                emitSnackbar("በደህንነት ተከልክሏል / Blocked by Safety Gate")
                return@launch
            }
            val outcome = container.actionExecutor.execute(plan, preferences.value)
            container.historyRepository.updateStatus(
                id = record.id,
                status = if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
                auditSource = "HISTORY_RETRY"
            )
            emitSnackbar(outcome.message)
        }
    }

    fun addOfflineNote(content: String) {
        val cleaned = content.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            container.historyRepository.saveOfflineNote(cleaned)
            emitSnackbar("ማስታወሻ ተቀምጧል / Saved offline note")
        }
    }

    fun updateOfflineNote(id: Long, newContent: String) {
        val cleaned = newContent.trim()
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            container.historyRepository.updateOfflineNote(id, cleaned)
            emitSnackbar("ማስታወሻ ተዘምኗል / Note updated")
        }
    }

    fun deleteOfflineNote(id: Long) {
        viewModelScope.launch {
            container.historyRepository.deleteOfflineNote(id)
            emitSnackbar("ማስታወሻ ተሰርዟል / Note deleted")
        }
    }

    fun shareOfflineNote(content: String) {
        val outcome = container.shareNote(content)
        if (outcome.isError) {
            emitSnackbar(outcome.message)
        }
    }

    // ---- Model Manager ----

    fun setSimulatedDemoMode(enabled: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setSimulatedDemoModels(enabled)
            _modelState.update {
                it.copy(
                    simulatedDemoMode = enabled,
                    modelFeedback = if (enabled) {
                        "Simulated Demo enabled — downloads run offline without hitting remote URLs."
                    } else {
                        "Live OkHttp mode enabled — uses HTTP Range (206/200), Retry-After, storage guards & SHA-256."
                    }
                )
            }
        }
    }

    fun dismissModelFeedback() {
        _modelState.update { it.copy(modelFeedback = null) }
    }

    fun updateCustomModelUrl(modelId: String, url: String) {
        val cleaned = url.trim()
        viewModelScope.launch {
            val existing = container.preferencesRepository.loadModelRecords()[modelId]
            container.preferencesRepository.saveModelRecord(
                modelId,
                (existing ?: PersistedModelRecord(status = "idle")).copy(customUrl = cleaned)
            )
            _modelState.update { state ->
                val updatedUrls = if (cleaned.isEmpty()) {
                    state.customUrls - modelId
                } else {
                    state.customUrls + (modelId to cleaned)
                }
                state.copy(
                    customUrls = updatedUrls,
                    modelFeedback = if (cleaned.isEmpty()) {
                        "Reset endpoint URL to catalog default."
                    } else {
                        "Saved HTTPS endpoint for $modelId."
                    }
                )
            }
        }
    }

    fun runAsrSelfTest() {
        if (_modelState.value.isTestingAsr) return
        _modelState.update { it.copy(isTestingAsr = true, asrTestStatus = "Running simulated TinyASR test...") }
        viewModelScope.launch {
            val result = container.asrEngine.runSelfTest()
            val pct = String.format(Locale.US, "%.1f", result.confidence * 100f)
            _modelState.update {
                it.copy(
                    isTestingAsr = false,
                    asrTestStatus = if (result.isSimulated) {
                        "Simulated: ${result.latencyMs}ms • \"${result.text}\" ($pct%)"
                    } else {
                        "Live ASR: ${result.latencyMs}ms • \"${result.text}\" ($pct%)"
                    }
                )
            }
        }
    }

    fun toggleModelDownload(modelId: String) {
        val current = _modelState.value.states[modelId] ?: DownloadState.Idle
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        if (!entry.isAvailable || current is DownloadState.Ready || current is DownloadState.Verifying) return

        if (current is DownloadState.Downloading) {
            pauseModelDownload(modelId, current)
            return
        }

        val wifiOnly = preferences.value.wifiOnlyDownload
        val isSimulated = _modelState.value.simulatedDemoMode
        val customUrl = _modelState.value.customUrls[modelId]

        if (!isSimulated) {
            startRealDownload(entry, customUrl, wifiOnly)
        } else {
            startSimulatedDownload(entry, current, wifiOnly)
        }
    }

    private fun pauseModelDownload(modelId: String, current: DownloadState.Downloading) {
        cancelFlags[modelId]?.set(true)
        downloadJobs[modelId]?.cancel()
        val paused = DownloadState.Paused(
            downloadedBytes = current.downloadedBytes,
            totalBytes = current.totalBytes,
            isSimulated = current.isSimulated
        )
        _modelState.update { state ->
            state.copy(states = state.states + (modelId to paused))
        }
        viewModelScope.launch {
            persistModelState(modelId, paused)
        }
    }

    private fun startRealDownload(entry: ModelCatalogEntry, customUrl: String?, wifiOnly: Boolean) {
        val cancelFlag = AtomicBoolean(false)
        cancelFlags[entry.id] = cancelFlag
        downloadJobs[entry.id]?.cancel()
        _modelState.update { it.copy(modelFeedback = null) }

        downloadJobs[entry.id] = viewModelScope.launch {
            val result = container.downloader.download(
                entry = entry,
                overrideUrl = customUrl,
                wifiOnly = wifiOnly,
                isCancelled = { cancelFlag.get() },
                onState = { newState ->
                    _modelState.update { state ->
                        state.copy(states = state.states + (entry.id to newState))
                    }
                }
            )
            persistModelState(entry.id, result)
            _modelState.update { state ->
                state.copy(
                    freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                    modelFeedback = when (result) {
                        is DownloadState.Failed -> "${result.message}. Turn on Simulated Demo or set a live HTTPS URL."
                        is DownloadState.Ready -> "Validated & moved atomically (SHA-256: ${result.sha256Short})."
                        else -> state.modelFeedback
                    }
                )
            }
        }
    }

    private fun startSimulatedDownload(
        entry: ModelCatalogEntry,
        current: DownloadState,
        wifiOnly: Boolean
    ) {
        if (wifiOnly && !container.downloader.isOnWifi()) {
            val existing = (current as? DownloadState.Paused)?.downloadedBytes ?: 0L
            val failed = DownloadState.Failed(
                message = "Connect to Wi-Fi or disable Wi-Fi only",
                downloadedBytes = existing,
                isSimulated = true
            )
            _modelState.update { state ->
                state.copy(states = state.states + (entry.id to failed))
            }
            viewModelScope.launch { persistModelState(entry.id, failed) }
            return
        }

        val total = entry.sizeBytes
        var downloaded = when (current) {
            is DownloadState.Paused -> current.downloadedBytes
            is DownloadState.Failed -> current.downloadedBytes
            else -> 0L
        }
        container.downloader.touchDemoPartFile(entry.id)

        downloadJobs[entry.id]?.cancel()
        downloadJobs[entry.id] = viewModelScope.launch {
            val stepBytes = (total * 8L) / 100L
            while (downloaded < total) {
                downloaded = (downloaded + stepBytes).coerceAtMost(total)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (
                            entry.id to DownloadState.Downloading(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedMbps = 4.6,
                                rangeSupported = true,
                                httpStatus = 206,
                                isSimulated = true
                            )
                        )
                    )
                }
                delay(180)
            }
            _modelState.update { state ->
                state.copy(states = state.states + (entry.id to DownloadState.Verifying(total, isSimulated = true)))
            }
            delay(350)
            val ready = DownloadState.Ready(
                localPath = "simulated/${entry.id}.bin",
                sha256Verified = false,
                latencyMs = if (entry.id == "gemma_3_1b_it_litert") 260 else 115,
                isSimulated = true,
                sha256Short = "simulated"
            )
            _modelState.update { state ->
                state.copy(
                    states = state.states + (entry.id to ready),
                    modelFeedback = "${entry.displayName} simulated ready. Switch off Simulated Demo to run real OkHttp download."
                )
            }
            persistModelState(entry.id, ready)
        }
    }

    fun deleteModel(modelId: String) {
        cancelFlags[modelId]?.set(true)
        downloadJobs[modelId]?.cancel()
        viewModelScope.launch {
            container.downloader.deleteModel(modelId)
            val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
            container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to DownloadState.Idle),
                    freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                    modelFeedback = "Deleted local files for $modelId."
                )
            }
        }
    }

    fun reverifyModel(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        val current = _modelState.value.states[modelId]
        viewModelScope.launch {
            val file = container.downloader.finalFile(modelId)
            if (current is DownloadState.Ready && current.isSimulated && !file.exists()) {
                _modelState.update {
                    it.copy(modelFeedback = "${entry.displayName} is a Simulated Demo pack — no .bin file on disk to hash.")
                }
                return@launch
            }

            _modelState.update { state ->
                state.copy(states = state.states + (modelId to DownloadState.Verifying(file.length(), isSimulated = false)))
            }

            val hasPinned = entry.sha256Hex.length == 64 && _modelState.value.customUrls[modelId].isNullOrBlank()
            val validation = ModelManifestValidator.validate(
                file = file,
                expectedSizeBytes = 0L,
                expectedSha256Hex = if (hasPinned) entry.sha256Hex else "",
                requirePinnedHash = false
            )

            when (validation) {
                is ManifestValidationResult.Valid -> {
                    val ready = DownloadState.Ready(
                        localPath = file.absolutePath,
                        sha256Verified = true,
                        isSimulated = false,
                        sha256Short = validation.sha256Hex.take(12)
                    )
                    _modelState.update { state ->
                        state.copy(
                            states = state.states + (modelId to ready),
                            modelFeedback = "SHA-256 verified ✓ (${validation.sha256Hex.take(12)}...)"
                        )
                    }
                    persistModelState(modelId, ready)
                }
                is ManifestValidationResult.UnpinnedValid -> {
                    val ready = DownloadState.Ready(
                        localPath = file.absolutePath,
                        sha256Verified = false,
                        isSimulated = false,
                        sha256Short = validation.sha256Hex.take(12)
                    )
                    _modelState.update { state ->
                        state.copy(
                            states = state.states + (modelId to ready),
                            modelFeedback = "Computed SHA-256: ${validation.sha256Hex.take(12)}... (no pinned hash for custom URL)"
                        )
                    }
                    persistModelState(modelId, ready)
                }
                is ManifestValidationResult.HashMismatch -> {
                    val failed = DownloadState.Failed(
                        "SHA-256 mismatch (${validation.actualHex.take(8)})",
                        file.length()
                    )
                    _modelState.update { state ->
                        state.copy(
                            states = state.states + (modelId to failed),
                            modelFeedback = "SHA-256 mismatch detected! Delete and re-download ${entry.displayName}."
                        )
                    }
                    persistModelState(modelId, failed)
                }
                is ManifestValidationResult.SizeMismatch -> {
                    val failed = DownloadState.Failed("Empty or corrupted file", file.length())
                    _modelState.update { state ->
                        state.copy(
                            states = state.states + (modelId to failed),
                            modelFeedback = "Model file appears corrupted or empty. Delete and retry."
                        )
                    }
                    persistModelState(modelId, failed)
                }
                is ManifestValidationResult.Missing -> {
                    _modelState.update {
                        it.copy(
                            states = it.states + (modelId to DownloadState.Idle),
                            modelFeedback = "Weight file not found on disk. Resetting state to Idle."
                        )
                    }
                    container.preferencesRepository.removeModelRecord(
                        modelId,
                        preserveCustomUrl = _modelState.value.customUrls[modelId].orEmpty()
                    )
                }
            }
        }
    }

    private suspend fun persistModelState(modelId: String, state: DownloadState) {
        val customUrl = _modelState.value.customUrls[modelId].orEmpty()
        val record = when (state) {
            is DownloadState.Ready -> PersistedModelRecord(
                status = "ready",
                localPath = state.localPath,
                sha256Verified = state.sha256Verified,
                sha256Short = state.sha256Short,
                isSimulated = state.isSimulated,
                customUrl = customUrl
            )
            is DownloadState.Paused -> PersistedModelRecord(
                status = "paused",
                downloadedBytes = state.downloadedBytes,
                totalBytes = state.totalBytes,
                isSimulated = state.isSimulated,
                customUrl = customUrl
            )
            is DownloadState.Failed -> PersistedModelRecord(
                status = "failed",
                downloadedBytes = state.downloadedBytes,
                isSimulated = state.isSimulated,
                errorMessage = state.message,
                customUrl = customUrl
            )
            else -> PersistedModelRecord(status = "idle", customUrl = customUrl)
        }
        container.preferencesRepository.saveModelRecord(modelId, record)
    }

    fun updatePlaygroundInput(value: String) {
        _modelState.update { it.copy(playgroundInput = value) }
    }

    fun applyPlaygroundSample(prompt: String) {
        _modelState.update { it.copy(playgroundInput = prompt) }
        runIntentPlayground()
    }

    fun runIntentPlayground() {
        viewModelScope.launch {
            val text = _modelState.value.playgroundInput
            val plan = DeterministicPlanner.parseOrNull(text)
                ?: container.slmPlanner.plan(text)
            _modelState.update { it.copy(playgroundOutputJson = plan.toJsonString()) }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        listenJob?.cancel()
        cancelFlags.values.forEach { it.set(true) }
        downloadJobs.values.forEach { it.cancel() }
        container.audioCaptureManager.stop()
        container.stopVoiceService()
        super.onCleared()
    }

    companion object {
        fun factory(container: AppContainer): ViewModelProvider.Factory {
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T {
                    return NegaritViewModel(container) as T
                }
            }
        }
    }
}

