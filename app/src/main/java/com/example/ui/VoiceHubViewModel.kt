package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.engine.ContactFuzzyMatcher
import com.example.engine.DeterministicPlanner
import com.example.engine.MatchedContact
import com.example.engine.SttSource
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.AudioCaptureMode
import com.example.model.CommandStatus
import com.example.model.FeatureGateState
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import com.example.model.VoicePipelineState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PendingConfirmationState(
    val plan: ActionPlan,
    val remainingSeconds: Float = 5.0f,
    val totalSeconds: Float = 5.0f,
    val isHardBlockedByPolicy: Boolean = false,
    val auditSource: String = "VOICE_HUB"
)

data class PendingContactDisambiguation(
    val query: String,
    val matches: List<MatchedContact>,
    val originalPlan: ActionPlan,
    val auditSource: String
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
    val contactDisambiguation: PendingContactDisambiguation? = null,
    val executionBanner: String? = null,
    val executionBannerIsWarning: Boolean = false,
    val executionBannerIsError: Boolean = false,
    val showFloatingOverlayPreview: Boolean = false,
    val activeSampleIndex: Int = 0
)

/**
 * Focused ViewModel managing Voice Hub capture, STT routing, Tier 1/2 planning,
 * 5-second safety confirmation countdowns, kill-switch, and overlay preview state.
 */
class VoiceHubViewModel(
    private val container: AppContainer,
    private val preferencesProvider: () -> UserPreferences,
    private val featureGatesProvider: () -> FeatureGateState,
    private val onRefreshPermissions: () -> Unit,
    private val onLogCommand: suspend (ActionPlan, CommandStatus, String, String?) -> Unit,
    private val onSaveOfflineNote: suspend (String) -> Unit,
    private val onEmitSnackbar: (String) -> Unit,
    externalScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    val audioDb: StateFlow<Float> = container.audioCaptureManager.currentDb
    val isVadOpen: StateFlow<Boolean> = container.audioCaptureManager.isVadOpen
    val isVoiceServiceRunning: StateFlow<Boolean> = container.isVoiceServiceRunning
    val isOverlayServiceRunning: StateFlow<Boolean> = container.isOverlayServiceRunning

    private val _voiceState = MutableStateFlow(VoiceHubUiState())
    val voiceState: StateFlow<VoiceHubUiState> = _voiceState.asStateFlow()

    private var countdownJob: Job? = null
    private var listenJob: Job? = null

    init {
        scope.launch {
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

    fun onOverlayPermissionRevoked() {
        if (_voiceState.value.showFloatingOverlayPreview) {
            _voiceState.update { it.copy(showFloatingOverlayPreview = false) }
        }
    }

    fun toggleFloatingOverlayPreview() {
        onRefreshPermissions()
        val gates = featureGatesProvider()
        if (!gates.canStartOverlay && !_voiceState.value.showFloatingOverlayPreview) {
            onEmitSnackbar(gates.overlayGateReason ?: "Grant Draw Over Other Apps permission first.")
            return
        }
        val nextShow = !_voiceState.value.showFloatingOverlayPreview
        _voiceState.update { it.copy(showFloatingOverlayPreview = nextShow) }
        if (nextShow) {
            container.startOverlayService()
        } else {
            container.stopOverlayService()
        }
    }

    fun hideFloatingOverlayPreview() {
        _voiceState.update { it.copy(showFloatingOverlayPreview = false) }
        container.stopOverlayService()
    }

    fun toggleSystemVoiceService() {
        onRefreshPermissions()
        if (container.isVoiceServiceRunning.value) {
            container.stopVoiceService()
            onEmitSnackbar("Background listener stopped")
        } else {
            val started = container.startVoiceService()
            if (!started) {
                onEmitSnackbar("Grant Microphone permission first to start background listener.")
            } else {
                onEmitSnackbar("Local background voice service started")
            }
        }
    }

    fun dismissExecutionBanner() {
        _voiceState.update { it.copy(executionBanner = null, executionBannerIsError = false) }
    }

    fun startVoiceCapture() {
        if (_voiceState.value.isListening) {
            stopVoiceCapture()
            return
        }
        onRefreshPermissions()
        val gates = featureGatesProvider()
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
            onEmitSnackbar(reason)
            return
        }

        countdownJob?.cancel()
        container.ttsManager.stop()

        val currentIdx = _voiceState.value.activeSampleIndex
        val activeSource = gates.activeSttSource
        val prefs = preferencesProvider()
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
        listenJob = scope.launch {
            container.asrController.transcribe(
                source = activeSource,
                language = prefs.selectedLanguage,
                sampleIndex = currentIdx,
                vadSensitivityDb = prefs.vadSensitivityDb
            ).collect { partial ->
                if (!partial.errorMessage.isNullOrBlank()) {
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
                    container.audioCaptureManager.stop()
                    container.stopVoiceService()
                    _voiceState.update { it.copy(isListening = false) }
                    if (partial.text.isNotBlank()) {
                        handleTranscript(
                            partial.text,
                            auditSource = if (partial.source == SttSource.SYSTEM_STT) "SYSTEM_STT" else "VOICE_HUB"
                        )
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

    /** Global one-tap kill-switch: aborts mic capture, TTS, foreground service, and pending confirmation. */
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
            scope.launch {
                onLogCommand(hadPending.plan, CommandStatus.ABORTED, "KILL_SWITCH", null)
            }
        }
        onEmitSnackbar("ቆሟል / Voice pipeline stopped")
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
        scope.launch {
            val prefs = preferencesProvider()
            val gates = featureGatesProvider()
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
                onEmitSnackbar(msg)
                return@launch
            }

            val resolvedPlan = if (
                (plan is ActionPlan.DialIntent || plan is ActionPlan.SmsDraftIntent) &&
                container.contactLookupRepository.hasContactsPermission()
            ) {
                val query = ContactFuzzyMatcher.extractTargetQuery(transcript)
                val matches = if (!query.isNullOrBlank()) {
                    container.contactLookupRepository.findMatches(query)
                } else emptyList()
                when {
                    matches.size > 1 -> {
                        _voiceState.update {
                            it.copy(
                                transcriptText = "\"$transcript\"",
                                extractedIntentText = "እውቂያ ይምረጡ | Select matching contact (${matches.size} found)",
                                tierLatencyTag = tierBadge,
                                pipelineState = VoicePipelineState.AwaitingConfirm,
                                contactDisambiguation = PendingContactDisambiguation(
                                    query = query.orEmpty(),
                                    matches = matches,
                                    originalPlan = plan,
                                    auditSource = auditSource
                                )
                            )
                        }
                        return@launch
                    }
                    matches.size == 1 -> {
                        val hit = matches.first()
                        when (plan) {
                            is ActionPlan.DialIntent -> plan.copy(contactName = hit.displayName, phoneNumber = hit.phoneNumber)
                            is ActionPlan.SmsDraftIntent -> plan.copy(contactName = hit.displayName, phoneNumber = hit.phoneNumber)
                            else -> plan
                        }
                    }
                    else -> plan
                }
            } else {
                plan
            }

            val needsConfirm = SafetyPolicy.requiresPhysicalConfirmation(resolvedPlan, prefs)
            val hardBlocked = SafetyPolicy.isHardBlocked(resolvedPlan, prefs)

            _voiceState.update {
                it.copy(
                    transcriptText = "\"$transcript\"",
                    extractedIntentText = "${resolvedPlan.amharicSummary} | ${resolvedPlan.englishSummary}",
                    tierLatencyTag = tierBadge,
                    contactDisambiguation = null,
                    executionBanner = null,
                    executionBannerIsWarning = false,
                    executionBannerIsError = false
                )
            }

            if (needsConfirm) {
                container.actionExecutor.speakConfirmation(
                    text = resolvedPlan.amharicSummary,
                    enabled = prefs.voiceConfirmationEnabled,
                    language = prefs.selectedLanguage,
                    englishFallback = resolvedPlan.englishSummary
                )
                startConfirmationCountdown(resolvedPlan, hardBlocked, auditSource)
            } else {
                countdownJob?.cancel()
                _voiceState.update { it.copy(confirmation = null) }
                executeAndLog(resolvedPlan, auditSource)
            }
        }
    }

    fun selectDisambiguatedContact(contact: MatchedContact) {
        val pending = _voiceState.value.contactDisambiguation ?: return
        val updatedPlan = when (val orig = pending.originalPlan) {
            is ActionPlan.DialIntent -> orig.copy(contactName = contact.displayName, phoneNumber = contact.phoneNumber)
            is ActionPlan.SmsDraftIntent -> orig.copy(contactName = contact.displayName, phoneNumber = contact.phoneNumber)
            else -> orig
        }
        _voiceState.update {
            it.copy(
                contactDisambiguation = null,
                extractedIntentText = "${updatedPlan.amharicSummary} | ${updatedPlan.englishSummary}"
            )
        }
        val prefs = preferencesProvider()
        val needsConfirm = SafetyPolicy.requiresPhysicalConfirmation(updatedPlan, prefs)
        val hardBlocked = SafetyPolicy.isHardBlocked(updatedPlan, prefs)
        if (needsConfirm) {
            startConfirmationCountdown(updatedPlan, hardBlocked, pending.auditSource)
        } else {
            scope.launch { executeAndLog(updatedPlan, pending.auditSource) }
        }
    }

    fun dismissContactDisambiguation() {
        _voiceState.update {
            it.copy(
                contactDisambiguation = null,
                pipelineState = VoicePipelineState.Idle,
                extractedIntentText = "ተሰርዟል | Contact selection cancelled"
            )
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
        countdownJob = scope.launch {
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
            onLogCommand(
                timedOut.plan,
                status,
                if (timedOut.isHardBlockedByPolicy) "SAFETY_GATE" else timedOut.auditSource,
                null
            )
        }
    }

    fun confirmPendingAction(allowManualLaunch: Boolean = false) {
        countdownJob?.cancel()
        val pending = _voiceState.value.confirmation ?: return
        _voiceState.update { it.copy(confirmation = null) }

        val prefs = preferencesProvider()
        val allowed = SafetyPolicy.canProceedWithManualLaunch(
            plan = pending.plan,
            preferences = prefs,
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
            container.actionExecutor.speakConfirmation(
                text = "በደህንነት ፖሊሲ ተከልክሏል",
                enabled = prefs.voiceConfirmationEnabled,
                language = prefs.selectedLanguage,
                englishFallback = "Blocked by Safety Gate"
            )
            onEmitSnackbar(msg)
            scope.launch {
                onLogCommand(pending.plan, CommandStatus.BLOCKED, "SAFETY_GATE", null)
            }
            return
        }

        val auditSource = if (pending.isHardBlockedByPolicy && allowManualLaunch) {
            "MANUAL_OVERRIDE"
        } else {
            pending.auditSource
        }
        scope.launch {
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
            scope.launch {
                onLogCommand(
                    pending.plan,
                    status,
                    if (pending.isHardBlockedByPolicy) "SAFETY_GATE" else pending.auditSource,
                    null
                )
            }
        }
    }

    private suspend fun executeAndLog(plan: ActionPlan, auditSource: String) {
        val prefs = preferencesProvider()
        _voiceState.update { it.copy(pipelineState = VoicePipelineState.Executing) }
        if (plan is ActionPlan.SaveNote) {
            onSaveOfflineNote(plan.noteText)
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
            onEmitSnackbar(outcome.message)
        }
        onLogCommand(
            plan,
            if (outcome.success) CommandStatus.EXECUTED else CommandStatus.ABORTED,
            auditSource,
            if (outcome.success) null else outcome.message
        )
    }

    fun release() {
        countdownJob?.cancel()
        listenJob?.cancel()
        container.asrController.cancel()
        container.ttsManager.stop()
        container.stopVoiceService()
    }

    override fun onCleared() {
        release()
        super.onCleared()
    }
}
