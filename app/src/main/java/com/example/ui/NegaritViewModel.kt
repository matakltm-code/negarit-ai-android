package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.engine.DeterministicPlanner
import com.example.engine.NegaritModelCatalog
import com.example.model.AccessibilityMode
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.CommandStatus
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import com.example.model.VoiceCommandRecord
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingConfirmationState(
    val plan: ActionPlan,
    val remainingSeconds: Float = 5.0f,
    val totalSeconds: Float = 5.0f,
    val isHardBlockedByPolicy: Boolean = false
)

data class VoiceHubUiState(
    val isListening: Boolean = false,
    val transcriptText: String = "\"ለአበበ ደውል...\" — Ready for voice command",
    val extractedIntentText: String = "ድምፅ ትዕዛዝ: ስልክ መደወል | Intent: Call Abebe",
    val tierLatencyTag: String = "Tier 1 • 12ms",
    val confirmation: PendingConfirmationState? = null,
    val executionBanner: String? = null,
    val executionBannerIsWarning: Boolean = false,
    val showFloatingOverlayPreview: Boolean = false,
    val activeSampleIndex: Int = 0
)

data class ModelManagerUiState(
    val catalog: List<ModelCatalogEntry> = NegaritModelCatalog.entries,
    val states: Map<String, DownloadState> = mapOf(
        "amharic_tiny_asr_int4" to DownloadState.Ready(
            localPath = "models/amharic_tiny_asr_int4.bin",
            sha256Verified = true,
            latencyMs = 42
        ),
        "gemma_3_270m_compact" to DownloadState.Paused(
            downloadedBytes = (240L * 1024L * 1024L * 62L) / 100L,
            totalBytes = 240L * 1024L * 1024L
        )
    ),
    val asrTestStatus: String = "Latency: ~42ms • NDK 16KB OK",
    val isTestingAsr: Boolean = false,
    val playgroundInput: String = "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
    val playgroundOutputJson: String = """{ "intent": "SEND_SMS", "contact": "Elsa", "body": "ሰላም ነው", "tier": 1 }"""
) {
    val totalFootprintMb: Int
        get() {
            val tiny = 35
            val gemma = when (val s = states["gemma_3_270m_compact"]) {
                is DownloadState.Ready -> 240
                else -> 0
            }
            return tiny + gemma
        }
}

class NegaritViewModel(
    private val container: AppContainer
) : ViewModel() {

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val commandHistory: StateFlow<List<VoiceCommandRecord>> = container.historyRepository.commands
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val audioDb: StateFlow<Float> = container.audioCaptureManager.currentDb

    private val _voiceState = MutableStateFlow(VoiceHubUiState())
    val voiceState: StateFlow<VoiceHubUiState> = _voiceState.asStateFlow()

    private val _modelState = MutableStateFlow(ModelManagerUiState())
    val modelState: StateFlow<ModelManagerUiState> = _modelState.asStateFlow()

    private var countdownJob: Job? = null
    private var listenJob: Job? = null
    private var downloadJob: Job? = null

    init {
        // Ensure a .part marker file exists in filesDir/models/ for Gemma 3 270M resumable demo
        container.downloader.touchDemoPartFile("gemma_3_270m_compact")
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

    fun setWifiOnlyDownload(wifiOnly: Boolean) {
        viewModelScope.launch {
            container.preferencesRepository.setWifiOnlyDownload(wifiOnly)
        }
    }

    fun clearLocalHistory() {
        viewModelScope.launch {
            container.historyRepository.clearAll()
        }
    }

    // ---- Voice Hub ----

    fun toggleFloatingOverlayPreview() {
        _voiceState.update { it.copy(showFloatingOverlayPreview = !it.showFloatingOverlayPreview) }
    }

    fun dismissExecutionBanner() {
        _voiceState.update { it.copy(executionBanner = null) }
    }

    fun startVoiceCapture() {
        if (_voiceState.value.isListening) {
            stopVoiceCapture()
            return
        }
        val currentIdx = _voiceState.value.activeSampleIndex
        _voiceState.update {
            it.copy(
                isListening = true,
                transcriptText = "...",
                executionBanner = null,
                activeSampleIndex = currentIdx + 1
            )
        }

        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            // Kick off brief real AudioRecord capture in background when mic permission is granted
            val pcmJob = launch {
                container.audioCaptureManager.capturePcmBurst(durationMs = 1_300L)
            }

            container.asrEngine.transcribeStream(pcmFlow = null, sampleIndex = currentIdx)
                .collect { partial ->
                    _voiceState.update {
                        it.copy(
                            transcriptText = "\"${partial.text}\"",
                            tierLatencyTag = "TinyASR • ${partial.latencyMs}ms"
                        )
                    }
                    if (partial.isFinal) {
                        pcmJob.cancel()
                        container.audioCaptureManager.stop()
                        _voiceState.update { it.copy(isListening = false) }
                        handleTranscript(partial.text)
                    }
                }
        }
    }

    fun stopVoiceCapture() {
        listenJob?.cancel()
        container.audioCaptureManager.stop()
        _voiceState.update { it.copy(isListening = false) }
    }

    fun triggerQuickIntent(transcript: String) {
        stopVoiceCapture()
        handleTranscript(transcript)
    }

    private fun handleTranscript(transcript: String) {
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
                    executionBanner = null
                )
            }

            if (needsConfirm) {
                container.actionExecutor.speakConfirmation(
                    text = plan.amharicSummary,
                    enabled = prefs.voiceConfirmationEnabled
                )
                startConfirmationCountdown(plan, hardBlocked)
            } else {
                countdownJob?.cancel()
                _voiceState.update { it.copy(confirmation = null) }
                executeAndLog(plan)
            }
        }
    }

    private fun startConfirmationCountdown(plan: ActionPlan, isHardBlocked: Boolean) {
        countdownJob?.cancel()
        _voiceState.update {
            it.copy(
                confirmation = PendingConfirmationState(
                    plan = plan,
                    remainingSeconds = 5.0f,
                    totalSeconds = 5.0f,
                    isHardBlockedByPolicy = isHardBlocked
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
            // Timed out safely -> Abort & log
            val timedOutPlan = _voiceState.value.confirmation?.plan ?: return@launch
            _voiceState.update {
                it.copy(
                    confirmation = null,
                    executionBanner = "Timed out safely — Action cancelled",
                    executionBannerIsWarning = true
                )
            }
            logCommand(timedOutPlan, CommandStatus.ABORTED)
        }
    }

    fun confirmPendingAction() {
        countdownJob?.cancel()
        val pending = _voiceState.value.confirmation ?: return
        _voiceState.update { it.copy(confirmation = null) }

        if (pending.isHardBlockedByPolicy && preferences.value.blockBankingAppsEnabled) {
            _voiceState.update {
                it.copy(
                    executionBanner = "Blocked by Safety Gate — ${pending.plan.englishSummary}. Disable in Settings to allow manual launch.",
                    executionBannerIsWarning = true
                )
            }
            viewModelScope.launch { logCommand(pending.plan, CommandStatus.ABORTED) }
            return
        }

        viewModelScope.launch {
            executeAndLog(pending.plan)
        }
    }

    fun cancelPendingAction() {
        countdownJob?.cancel()
        val pending = _voiceState.value.confirmation
        _voiceState.update {
            it.copy(
                confirmation = null,
                executionBanner = "ተሰርዟል / Action Cancelled",
                executionBannerIsWarning = true
            )
        }
        if (pending != null) {
            viewModelScope.launch { logCommand(pending.plan, CommandStatus.ABORTED) }
        }
    }

    private suspend fun executeAndLog(plan: ActionPlan) {
        if (plan is ActionPlan.SaveNote) {
            container.historyRepository.saveOfflineNote(plan.noteText)
        }
        val outcome = container.actionExecutor.execute(plan)
        _voiceState.update {
            it.copy(
                executionBanner = outcome.message,
                executionBannerIsWarning = false
            )
        }
        logCommand(plan, CommandStatus.EXECUTED)
    }

    private suspend fun logCommand(plan: ActionPlan, status: CommandStatus) {
        container.historyRepository.logCommand(
            VoiceCommandRecord(
                transcriptAmharic = plan.transcript,
                englishSummary = if (status == CommandStatus.ABORTED && plan.safetyGateTriggered) {
                    "${plan.englishSummary} • Blocked by Safety Gate"
                } else {
                    plan.englishSummary
                },
                intentType = plan.intentType,
                targetLabel = plan.targetPackage ?: plan.englishSummary,
                status = status,
                tierUsed = plan.tier,
                latencyMs = plan.latencyMs,
                safetyGateTriggered = plan.safetyGateTriggered,
                timestampMillis = System.currentTimeMillis()
            )
        )
    }

    // ---- Command History ----

    fun editAndRerunCommand(record: VoiceCommandRecord, newTranscript: String) {
        viewModelScope.launch {
            val cleaned = newTranscript.trim().ifBlank { record.transcriptAmharic }
            val plan = DeterministicPlanner.parseOrNull(cleaned)
                ?: container.slmPlanner.plan(cleaned)
            val blocked = SafetyPolicy.isHardBlocked(plan, preferences.value)
            val newStatus = if (blocked) CommandStatus.ABORTED else CommandStatus.EXECUTED
            val newSummary = if (blocked) {
                "${plan.englishSummary} • Blocked by Safety Gate"
            } else {
                plan.englishSummary
            }
            if (!blocked) {
                container.actionExecutor.execute(plan)
            }
            container.historyRepository.updateAndRerun(
                id = record.id,
                newTranscript = cleaned,
                newSummary = newSummary,
                newStatus = newStatus
            )
        }
    }

    fun retryHistoryCommand(record: VoiceCommandRecord) {
        viewModelScope.launch {
            val plan = DeterministicPlanner.parseOrNull(record.transcriptAmharic)
                ?: container.slmPlanner.plan(record.transcriptAmharic)
            val blocked = SafetyPolicy.isHardBlocked(plan, preferences.value)
            if (!blocked) {
                container.actionExecutor.execute(plan)
                container.historyRepository.updateStatus(record.id, CommandStatus.EXECUTED)
            } else {
                container.historyRepository.updateStatus(record.id, CommandStatus.ABORTED)
            }
        }
    }

    // ---- Model Manager ----

    fun runAsrSelfTest() {
        if (_modelState.value.isTestingAsr) return
        _modelState.update { it.copy(isTestingAsr = true, asrTestStatus = "Testing TinyASR INT4...") }
        viewModelScope.launch {
            val result = container.asrEngine.runSelfTest()
            val pct = "%.1f".format(result.confidence * 100f)
            _modelState.update {
                it.copy(
                    isTestingAsr = false,
                    asrTestStatus = "Verified: ${result.latencyMs}ms inference • \"${result.text}\" ($pct% conf)"
                )
            }
        }
    }

    fun toggleSlmDownload() {
        val modelId = "gemma_3_270m_compact"
        val current = _modelState.value.states[modelId]
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return

        if (current is DownloadState.Ready) return

        if (current is DownloadState.Downloading) {
            // Pause and keep partial byte offset
            downloadJob?.cancel()
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to DownloadState.Paused(current.downloadedBytes, current.totalBytes))
                )
            }
            return
        }

        val wifiOnly = preferences.value.wifiOnlyDownload
        if (wifiOnly && !container.downloader.isOnWifi()) {
            val existing = (current as? DownloadState.Paused)?.downloadedBytes ?: 0L
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to DownloadState.Failed(
                        message = "Connect to Wi-Fi or disable Wi-Fi only",
                        downloadedBytes = existing
                    ))
                )
            }
            return
        }

        val total = entry.sizeBytes
        var downloaded = when (current) {
            is DownloadState.Paused -> current.downloadedBytes
            is DownloadState.Failed -> current.downloadedBytes
            else -> 0L
        }

        downloadJob?.cancel()
        downloadJob = viewModelScope.launch {
            val stepBytes = (total * 4L) / 100L
            while (downloaded < total) {
                downloaded = (downloaded + stepBytes).coerceAtMost(total)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (
                            modelId to DownloadState.Downloading(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedMbps = 3.2,
                                rangeSupported = true
                            )
                        )
                    )
                }
                delay(220)
            }
            _modelState.update { state ->
                state.copy(states = state.states + (modelId to DownloadState.Verifying(total)))
            }
            delay(450)
            val ready = DownloadState.Ready(
                localPath = container.downloader.finalFile(modelId).absolutePath,
                sha256Verified = true,
                latencyMs = 115
            )
            _modelState.update { state ->
                state.copy(states = state.states + (modelId to ready))
            }
        }
    }

    fun updatePlaygroundInput(value: String) {
        _modelState.update { it.copy(playgroundInput = value) }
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
        downloadJob?.cancel()
        container.audioCaptureManager.stop()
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
