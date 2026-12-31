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
import com.example.engine.SttSource
import com.example.model.AccessibilityMode
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.AudioCaptureMode
import com.example.model.CommandStatus
import com.example.model.DownloadState
import com.example.model.FeatureGateCalculator
import com.example.model.FeatureGateState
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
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
    val sttSource: SttSource = SttSource.SIMULATED,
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
    val reusedModelBytes: Long = 0L,
    val lastReconcileSummary: String = "Reconciling...",
    val lastReconcileTrigger: String = "APP_STARTUP",
    val storageRootLabel: String = "filesDir/negarit_models/",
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

    private val _hasMicPermission = MutableStateFlow(container.audioCaptureManager.hasMicPermission())
    private val _hasOverlayPermission = MutableStateFlow(container.canDrawOverlays())

    private val _voiceState = MutableStateFlow(VoiceHubUiState())
    val voiceState: StateFlow<VoiceHubUiState> = _voiceState.asStateFlow()

    private val _modelState = MutableStateFlow(ModelManagerUiState())
    val modelState: StateFlow<ModelManagerUiState> = _modelState.asStateFlow()

    val featureGates: StateFlow<FeatureGateState> = combine(
        preferences,
        _modelState,
        _hasMicPermission,
        _hasOverlayPermission,
        container.ttsManager.status,
        container.ttsManager.statusDetail
    ) { values ->
        val prefs = values[0] as UserPreferences
        val mState = values[1] as ModelManagerUiState
        val hasMic = values[2] as Boolean
        val hasOverlay = values[3] as Boolean
        val ttsStatus = values[4] as com.example.engine.TtsAvailabilityStatus
        val ttsDetail = values[5] as String
        FeatureGateCalculator.compute(
            preferences = prefs,
            modelStates = mState.states,
            hasMicPermission = hasMic,
            hasOverlayPermission = hasOverlay,
            simulatedDemoMode = mState.simulatedDemoMode,
            isNativeAsrLoaded = container.asrEngine.isNativeLoaded,
            isSystemSttAvailable = container.asrController.isSystemSttAvailable(),
            ttsStatus = ttsStatus,
            ttsStatusDetail = ttsDetail
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FeatureGateState())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    private var countdownJob: Job? = null
    private var listenJob: Job? = null
    private val downloadJobs = mutableMapOf<String, Job>()
    private val activeCalls = mutableMapOf<String, Call>()
    private val pauseFlags = mutableMapOf<String, AtomicBoolean>()
    private val cancelFlags = mutableMapOf<String, AtomicBoolean>()

    init {
        refreshRuntimePermissions()
        viewModelScope.launch {
            hydrateModelState()
        }
        viewModelScope.launch {
            container.reconciliationReport.collect { report ->
                if (report != null) {
                    applyReconciliationReport(report)
                }
            }
        }
        viewModelScope.launch {
            preferences.collect { prefs ->
                container.ttsManager.refreshState(prefs.selectedLanguage, prefs.voiceConfirmationEnabled)
            }
        }
        viewModelScope.launch {
            container.audioCaptureManager.isLiveAudio.collect { live ->
                _voiceState.update { state ->
                    if (state.isListening && state.sttSource != SttSource.SIMULATED) {
                        state.copy(
                            captureMode = if (live) AudioCaptureMode.LIVE_AUDIO else state.captureMode
                        )
                    } else {
                        state
                    }
                }
            }
        }
    }

    fun refreshRuntimePermissions() {
        val mic = container.audioCaptureManager.hasMicPermission()
        val overlay = container.canDrawOverlays()
        _hasMicPermission.value = mic
        _hasOverlayPermission.value = overlay
        if (!overlay && _voiceState.value.showFloatingOverlayPreview) {
            _voiceState.update { it.copy(showFloatingOverlayPreview = false) }
        }
        val prefs = preferences.value
        container.ttsManager.refreshState(prefs.selectedLanguage, prefs.voiceConfirmationEnabled)
    }

    private suspend fun hydrateModelState() {
        val simulatedMode = container.preferencesRepository.getSimulatedDemoModels()
        val existingReport = container.reconciliationReport.value
        val report = existingReport ?: container.reconcileModelRegistry(
            com.example.engine.ModelRegistryMigrator.TRIGGER_STARTUP
        )
        _modelState.update { it.copy(simulatedDemoMode = simulatedMode) }
        applyReconciliationReport(report, simulatedModeOverride = simulatedMode)
    }

    private fun applyReconciliationReport(
        report: com.example.engine.ModelReconciliationReport,
        simulatedModeOverride: Boolean? = null
    ) {
        _modelState.update { current ->
            val mergedStates = current.states.toMutableMap()
            report.statesByModelId.forEach { (id, state) ->
                val existing = mergedStates[id]
                // Never clobber an active in-progress download or verification spinner.
                if (existing !is DownloadState.Downloading && existing !is DownloadState.Verifying) {
                    mergedStates[id] = state
                }
            }
            current.copy(
                simulatedDemoMode = simulatedModeOverride ?: current.simulatedDemoMode,
                customUrls = current.customUrls + report.customUrls,
                states = mergedStates,
                reusedModelBytes = report.totalReusedBytes,
                lastReconcileSummary = report.summaryMessage,
                lastReconcileTrigger = report.trigger,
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
            container.ttsManager.refreshState(language, preferences.value.voiceConfirmationEnabled)
            if (language == AppLanguage.AFAAN_OROMO || language == AppLanguage.TIGRIGNA) {
                val modelId = if (language == AppLanguage.AFAAN_OROMO) "oromo_zipformer" else "tigrigna_zipformer"
                val ready = _modelState.value.states[modelId] is DownloadState.Ready
                if (!ready) {
                    val name = if (language == AppLanguage.AFAAN_OROMO) "Afaan Oromo" else "Tigrigna"
                    emitSnackbar("$name speech model not downloaded yet (Coming Soon) — live STT gated.")
                }
            }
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
            container.ttsManager.refreshState(preferences.value.selectedLanguage, enabled)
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
        refreshRuntimePermissions()
        val gates = featureGates.value
        if (!gates.canStartOverlay && !_voiceState.value.showFloatingOverlayPreview) {
            emitSnackbar(gates.overlayGateReason ?: "Grant Draw Over Other Apps permission first.")
            return
        }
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
        refreshRuntimePermissions()
        val gates = featureGates.value
        if (!gates.isMicEnabled) {
            val reason = gates.micGateReason ?: "Voice recognition is currently unavailable."
            _voiceState.update {
                it.copy(
                    pipelineState = VoicePipelineState.Error(reason),
                    executionBanner = reason,
                    executionBannerIsWarning = true,
                    executionBannerIsError = false
                )
            }
            emitSnackbar(reason)
            return
        }

        countdownJob?.cancel()
        container.ttsManager.stop()

        val currentIdx = _voiceState.value.activeSampleIndex
        val activeSource = gates.activeSttSource
        val prefs = preferences.value
        val useLiveMode = activeSource != SttSource.SIMULATED

        if (activeSource == SttSource.NATIVE_TINY_ASR && container.audioCaptureManager.hasMicPermission()) {
            container.startVoiceService()
        }

        _voiceState.update {
            it.copy(
                isListening = true,
                pipelineState = VoicePipelineState.Recording,
                captureMode = if (useLiveMode) AudioCaptureMode.LIVE_AUDIO else AudioCaptureMode.SIMULATED,
                sttSource = activeSource,
                transcriptText = "እያዳመጠ ነው... / Listening (${activeSource.badgeLabel})...",
                extractedIntentText = "እየተነተነ ነው... | Analyzing speech...",
                tierLatencyTag = activeSource.badgeLabel,
                confirmation = null,
                executionBanner = null,
                executionBannerIsWarning = false,
                executionBannerIsError = false,
                activeSampleIndex = currentIdx + 1
            )
        }

        listenJob?.cancel()
        listenJob = viewModelScope.launch {
            // Only capture raw PCM directly for native TinyASR; Android SpeechRecognizer owns the mic in SYSTEM_STT mode.
            val pcmJob = if (activeSource == SttSource.NATIVE_TINY_ASR) {
                launch { container.audioCaptureManager.capturePcmBurst(durationMs = 4_000L) }
            } else {
                null
            }

            container.asrController.transcribe(
                source = activeSource,
                language = prefs.selectedLanguage,
                sampleIndex = currentIdx
            ).collect { partial ->
                if (!partial.errorMessage.isNullOrBlank()) {
                    pcmJob?.cancel()
                    container.audioCaptureManager.stop()
                    container.stopVoiceService()
                    _voiceState.update {
                        it.copy(
                            isListening = false,
                            pipelineState = VoicePipelineState.Error(partial.errorMessage),
                            sttSource = partial.source,
                            executionBanner = partial.errorMessage,
                            executionBannerIsWarning = true,
                            executionBannerIsError = true,
                            tierLatencyTag = partial.source.badgeLabel
                        )
                    }
                    container.actionExecutor.speakConfirmation(
                        text = partial.errorMessage,
                        enabled = prefs.voiceConfirmationEnabled,
                        language = AppLanguage.ENGLISH,
                        englishFallback = partial.errorMessage
                    )
                    return@collect
                }

                val partialPlan = DeterministicPlanner.parseOrNull(partial.text)
                _voiceState.update {
                    it.copy(
                        pipelineState = if (partial.isFinal) {
                            VoicePipelineState.Planning
                        } else {
                            VoicePipelineState.Transcribing
                        },
                        captureMode = if (!partial.isSimulated) AudioCaptureMode.LIVE_AUDIO else AudioCaptureMode.SIMULATED,
                        sttSource = partial.source,
                        transcriptText = if (partial.text.isNotBlank()) "\"${partial.text}\"" else it.transcriptText,
                        extractedIntentText = if (partialPlan != null) {
                            "${partialPlan.amharicSummary} | ${partialPlan.englishSummary}"
                        } else {
                            "እየተነተነ ነው... | Matching offline intent..."
                        },
                        tierLatencyTag = if (partialPlan != null) {
                            "Tier ${partialPlan.tier} • ${partial.latencyMs}ms"
                        } else {
                            "${partial.source.badgeLabel} • ${partial.latencyMs}ms"
                        }
                    )
                }
                if (partial.isFinal) {
                    pcmJob?.cancel()
                    container.audioCaptureManager.stop()
                    container.stopVoiceService()
                    _voiceState.update { it.copy(isListening = false) }
                    if (partial.text.isNotBlank()) {
                        handleTranscript(partial.text, auditSource = if (partial.source == SttSource.SYSTEM_STT) "SYSTEM_STT" else "VOICE_HUB")
                    }
                }
            }
        }
    }

    fun stopVoiceCapture() {
        val wasListening = _voiceState.value.isListening
        listenJob?.cancel()
        container.asrController.stop()
        container.stopVoiceService()
        _voiceState.update { state ->
            if (wasListening && state.extractedIntentText.startsWith("እየተነተነ")) {
                state.copy(
                    isListening = false,
                    pipelineState = VoicePipelineState.Idle,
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
                    }
                )
            }
        }
    }

    /** Global one-tap kill-switch: immediately aborts mic capture, TTS, foreground service, and pending confirmation. */
    fun killVoicePipeline() {
        val hadPending = _voiceState.value.confirmation
        listenJob?.cancel()
        countdownJob?.cancel()
        container.asrController.cancel()
        container.ttsManager.stop()
        container.stopVoiceService()
        _voiceState.update {
            it.copy(
                isListening = false,
                pipelineState = VoicePipelineState.Idle,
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
            val prefs = preferences.value
            val gates = featureGates.value
            val tier1Plan = DeterministicPlanner.parseOrNull(transcript)
            val plan: ActionPlan
            val tierBadge: String

            if (tier1Plan != null) {
                plan = tier1Plan
                tierBadge = "Tier 1 • ${tier1Plan.latencyMs}ms"
            } else if (gates.isSlmReady) {
                plan = container.slmPlanner.plan(transcript)
                tierBadge = "Tier 2 (${gates.activeSlmName ?: "Gemma"}) • ${plan.latencyMs}ms"
            } else if (SafetyPolicy.isSensitiveTranscript(transcript)) {
                // Fail-closed even when Tier 2 SLM is locked.
                plan = ActionPlan.LaunchAppIntent(
                    transcript = transcript,
                    appName = "Protected Financial Action",
                    packageName = "com.android.phone",
                    safetyGateTriggered = true,
                    tier = 1,
                    latencyMs = 10
                )
                tierBadge = "Safety Gate • Blocked"
            } else {
                val msg = "Tier 2 SLM Locked — Download Gemma in Models for open-ended commands."
                _voiceState.update {
                    it.copy(
                        transcriptText = "\"$transcript\"",
                        extractedIntentText = "የGemma ሞዴል አልተጫነም | Download Gemma for Tier 2 fallback",
                        tierLatencyTag = "Tier 2 • Locked",
                        pipelineState = VoicePipelineState.Idle,
                        executionBanner = msg,
                        executionBannerIsWarning = true,
                        executionBannerIsError = false
                    )
                }
                container.actionExecutor.speakConfirmation(
                    text = msg,
                    enabled = prefs.voiceConfirmationEnabled,
                    language = AppLanguage.ENGLISH,
                    englishFallback = msg
                )
                emitSnackbar(msg)
                return@launch
            }

            val needsConfirm = SafetyPolicy.requiresPhysicalConfirmation(plan, prefs)
            val hardBlocked = SafetyPolicy.isHardBlocked(plan, prefs)

            _voiceState.update {
                it.copy(
                    transcriptText = "\"$transcript\"",
                    extractedIntentText = "${plan.amharicSummary} | ${plan.englishSummary}",
                    tierLatencyTag = tierBadge,
                    executionBanner = null,
                    executionBannerIsWarning = false,
                    executionBannerIsError = false
                )
            }

            if (needsConfirm) {
                container.actionExecutor.speakConfirmation(
                    text = plan.amharicSummary,
                    enabled = prefs.voiceConfirmationEnabled,
                    language = prefs.selectedLanguage,
                    englishFallback = plan.englishSummary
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
        val prefs = preferences.value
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
            container.actionExecutor.speakConfirmation(
                text = "በደህንነት ፖሊሲ ተከልክሏል",
                enabled = prefs.voiceConfirmationEnabled,
                language = prefs.selectedLanguage,
                englishFallback = "Blocked by Safety Gate"
            )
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
        val prefs = preferences.value
        _voiceState.update { it.copy(pipelineState = VoicePipelineState.Executing) }
        if (plan is ActionPlan.SaveNote) {
            container.historyRepository.saveOfflineNote(plan.noteText)
        }
        val outcome = container.actionExecutor.execute(plan, prefs)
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
        container.actionExecutor.speakConfirmation(
            text = outcome.message.substringBefore(" / ").ifBlank { plan.amharicSummary },
            enabled = prefs.voiceConfirmationEnabled,
            language = prefs.selectedLanguage,
            englishFallback = outcome.message.substringAfter(" / ", missingDelimiterValue = outcome.message)
        )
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
            container.modelRegistryMigrator.updateCustomUrl(modelId, cleaned)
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
        pauseFlags[modelId]?.set(true)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        val diskBytes = if (current.isSimulated) {
            current.downloadedBytes
        } else {
            container.downloader.partFile(modelId).takeIf { it.exists() }?.length() ?: current.downloadedBytes
        }
        val paused = DownloadState.Paused(
            downloadedBytes = diskBytes.coerceIn(0L, current.totalBytes.coerceAtLeast(diskBytes)),
            totalBytes = current.totalBytes,
            isSimulated = current.isSimulated
        )
        _modelState.update { state ->
            state.copy(
                states = state.states + (modelId to paused),
                modelFeedback = "Paused $modelId — .part file preserved for Resume."
            )
        }
        viewModelScope.launch {
            persistModelState(modelId, paused)
        }
    }

    /** Aborts the active OkHttp call/coroutine and deletes only the `.part` file, preserving any verified `model.bin`. */
    fun cancelModelDownload(modelId: String) {
        cancelFlags[modelId]?.set(true)
        pauseFlags[modelId]?.set(false)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        viewModelScope.launch {
            container.downloader.cancelDownload(modelId)
            val existingBin = container.modelLayout.modelFile(modelId)
            if (existingBin.exists() && existingBin.length() > 0L) {
                val report = container.reconcileModelRegistry(com.example.engine.ModelRegistryMigrator.TRIGGER_MANUAL)
                applyReconciliationReport(report)
                _modelState.update { it.copy(modelFeedback = "Cancelled update download for $modelId — existing verified model preserved.") }
            } else {
                val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
                container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
                container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (modelId to DownloadState.Idle),
                        freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                        modelFeedback = "Cancelled $modelId — partial file deleted and reset to Idle."
                    )
                }
            }
        }
    }

    /** Keeps the existing verified model on disk and dismisses the catalog update prompt for that hash. */
    fun keepExistingModel(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        val current = _modelState.value.states[modelId] as? DownloadState.Ready ?: return
        viewModelScope.launch {
            container.modelRegistryMigrator.markKeepExisting(modelId, entry.sha256Hex)
            val updated = current.copy(updateAvailableForSha256 = null)
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to updated),
                    modelFeedback = "Keeping verified local ${entry.displayName} — no re-download needed."
                )
            }
        }
    }

    /** Downloads a newer catalog artifact into `downloads/<id>.part`, replacing `model.bin` only after verification. */
    fun updateModelToLatest(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        val wifiOnly = preferences.value.wifiOnlyDownload
        val customUrl = _modelState.value.customUrls[modelId]
        if (_modelState.value.simulatedDemoMode) {
            emitSnackbar("Turn off Simulated Demo Mode to download the updated model pack.")
            return
        }
        startRealDownload(entry, customUrl, wifiOnly, forceUpdate = true)
    }

    private fun startRealDownload(
        entry: ModelCatalogEntry,
        customUrl: String?,
        wifiOnly: Boolean,
        forceUpdate: Boolean = false
    ) {
        val cancelFlag = AtomicBoolean(false)
        val pauseFlag = AtomicBoolean(false)
        cancelFlags[entry.id] = cancelFlag
        pauseFlags[entry.id] = pauseFlag
        activeCalls.remove(entry.id)?.cancel()
        downloadJobs.remove(entry.id)?.cancel()
        _modelState.update { it.copy(modelFeedback = null) }

        downloadJobs[entry.id] = viewModelScope.launch {
            val result = container.downloader.download(
                entry = entry,
                overrideUrl = customUrl,
                wifiOnly = wifiOnly,
                isCancelled = { cancelFlag.get() },
                isPaused = { pauseFlag.get() },
                forceUpdate = forceUpdate,
                onCallCreated = { call -> activeCalls[entry.id] = call },
                onState = { newState ->
                    if (!cancelFlag.get()) {
                        _modelState.update { state ->
                            state.copy(states = state.states + (entry.id to newState))
                        }
                    }
                }
            )
            activeCalls.remove(entry.id)
            if (cancelFlag.get() || result is DownloadState.Idle) {
                val preservedUrl = _modelState.value.customUrls[entry.id].orEmpty()
                container.preferencesRepository.removeModelRecord(entry.id, preserveCustomUrl = preservedUrl)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (entry.id to DownloadState.Idle),
                        freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes())
                    )
                }
                return@launch
            }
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

        val cancelFlag = AtomicBoolean(false)
        val pauseFlag = AtomicBoolean(false)
        cancelFlags[entry.id] = cancelFlag
        pauseFlags[entry.id] = pauseFlag

        val total = entry.sizeBytes
        var downloaded = when (current) {
            is DownloadState.Paused -> current.downloadedBytes
            is DownloadState.Failed -> current.downloadedBytes
            else -> 0L
        }
        container.downloader.touchDemoPartFile(entry.id)

        downloadJobs.remove(entry.id)?.cancel()
        downloadJobs[entry.id] = viewModelScope.launch {
            val stepBytes = (total * 7L) / 100L
            val simSpeedMbps = if (entry.id == "gemma_3_1b_it_litert") 8.4 else 5.2
            while (downloaded < total) {
                if (cancelFlag.get() || pauseFlag.get()) return@launch
                downloaded = (downloaded + stepBytes).coerceAtMost(total)
                val remainingMb = ((total - downloaded).coerceAtLeast(0L)) / (1024.0 * 1024.0)
                val etaSec = (remainingMb / simSpeedMbps).toLong().coerceAtLeast(if (downloaded < total) 1L else 0L)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (
                            entry.id to DownloadState.Downloading(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedMbps = simSpeedMbps,
                                rangeSupported = true,
                                httpStatus = 206,
                                isSimulated = true,
                                etaSeconds = etaSec
                            )
                        )
                    )
                }
                delay(200)
            }
            if (cancelFlag.get() || pauseFlag.get()) return@launch
            _modelState.update { state ->
                state.copy(states = state.states + (entry.id to DownloadState.Verifying(total, isSimulated = true)))
            }
            delay(400)
            if (cancelFlag.get() || pauseFlag.get()) return@launch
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

    fun testSlmModel(modelId: String) {
        val sample = if (modelId == "gemma_3_1b_it_litert") {
            "ማንቂያ ሰዓት 12፡30 አድርግ"
        } else {
            "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው"
        }
        applyPlaygroundSample(sample)
        emitSnackbar("Tested $modelId in Local Intent Playground.")
    }

    fun deleteModel(modelId: String) {
        cancelFlags[modelId]?.set(true)
        pauseFlags[modelId]?.set(false)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        viewModelScope.launch {
            container.downloader.deleteModel(modelId)
            val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
            container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
            container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
            val report = container.reconcileModelRegistry(com.example.engine.ModelRegistryMigrator.TRIGGER_MANUAL)
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to DownloadState.Idle),
                    reusedModelBytes = report.totalReusedBytes,
                    lastReconcileSummary = report.summaryMessage,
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
        container.modelRegistryMigrator.recordState(
            modelId = modelId,
            state = state,
            customUrl = customUrl
        )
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
            val tier1 = DeterministicPlanner.parseOrNull(text)
            val output = when {
                tier1 != null -> tier1.toJsonString()
                featureGates.value.isSlmReady -> container.slmPlanner.plan(text).toJsonString()
                else -> """{ "intent": "UNMATCHED", "tier": 2, "slmStatus": "LOCKED", "hint": "Download Gemma 3 270M or 1B-IT in Models" }"""
            }
            _modelState.update { it.copy(playgroundOutputJson = output) }
        }
    }

    override fun onCleared() {
        countdownJob?.cancel()
        listenJob?.cancel()
        cancelFlags.values.forEach { it.set(true) }
        activeCalls.values.forEach { it.cancel() }
        downloadJobs.values.forEach { it.cancel() }
        container.asrController.cancel()
        container.ttsManager.stop()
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

