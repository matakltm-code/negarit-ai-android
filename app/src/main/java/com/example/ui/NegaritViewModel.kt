package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.engine.MatchedContact
import com.example.engine.TtsAvailabilityStatus
import com.example.model.AccessibilityMode
import com.example.model.AppLanguage
import com.example.model.FeatureGateCalculator
import com.example.model.FeatureGateState
import com.example.model.OfflineNoteRecord
import com.example.model.UserPreferences
import com.example.model.VoiceCommandRecord
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * Thin coordinator ViewModel composing [SettingsViewModel], [HistoryViewModel],
 * [ModelManagerViewModel], and [VoiceHubViewModel] around a single reactive [featureGates] flow.
 */
class NegaritViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _hasMicPermission = MutableStateFlow(container.audioCaptureManager.hasMicPermission())
    private val _hasOverlayPermission = MutableStateFlow(container.canDrawOverlays())

    private val _snackbarEvents = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val snackbarEvents: SharedFlow<String> = _snackbarEvents.asSharedFlow()

    lateinit var featureGates: StateFlow<FeatureGateState>
        private set

    val settingsVm: SettingsViewModel = SettingsViewModel(
        container = container,
        modelStatesProvider = { modelVm.modelState.value.states },
        onEmitSnackbar = ::emitSnackbar,
        externalScope = viewModelScope
    )

    val modelVm: ModelManagerViewModel = ModelManagerViewModel(
        container = container,
        preferencesProvider = { settingsVm.preferences.value },
        featureGatesProvider = { featureGates.value },
        onEmitSnackbar = ::emitSnackbar,
        externalScope = viewModelScope
    )

    val historyVm: HistoryViewModel = HistoryViewModel(
        container = container,
        preferencesProvider = { settingsVm.preferences.value },
        onEmitSnackbar = ::emitSnackbar,
        externalScope = viewModelScope
    )

    val voiceVm: VoiceHubViewModel = VoiceHubViewModel(
        container = container,
        preferencesProvider = { settingsVm.preferences.value },
        featureGatesProvider = { featureGates.value },
        onRefreshPermissions = ::refreshRuntimePermissions,
        onLogCommand = historyVm::logCommand,
        onSaveOfflineNote = historyVm::saveOfflineNoteNow,
        onEmitSnackbar = ::emitSnackbar,
        externalScope = viewModelScope
    )

    val preferences: StateFlow<UserPreferences> = settingsVm.preferences
    val onboardingCompleteResolved: StateFlow<Boolean?> = settingsVm.onboardingCompleteResolved
    val commandHistory: StateFlow<List<VoiceCommandRecord>> = historyVm.commandHistory
    val offlineNotes: StateFlow<List<OfflineNoteRecord>> = historyVm.offlineNotes
    val modelState: StateFlow<ModelManagerUiState> = modelVm.modelState
    val voiceState: StateFlow<VoiceHubUiState> = voiceVm.voiceState
    val audioDb: StateFlow<Float> = voiceVm.audioDb
    val isVadOpen: StateFlow<Boolean> = voiceVm.isVadOpen
    val isVoiceServiceRunning: StateFlow<Boolean> = voiceVm.isVoiceServiceRunning
    val isOverlayServiceRunning: StateFlow<Boolean> = voiceVm.isOverlayServiceRunning

    init {
        featureGates = combine(
            preferences,
            modelState,
            _hasMicPermission,
            _hasOverlayPermission,
            container.ttsManager.status,
            container.ttsManager.statusDetail
        ) { values ->
            val prefs = values[0] as UserPreferences
            val mState = values[1] as ModelManagerUiState
            val hasMic = values[2] as Boolean
            val hasOverlay = values[3] as Boolean
            val ttsStatus = values[4] as TtsAvailabilityStatus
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

        refreshRuntimePermissions()
    }

    fun emitSnackbar(message: String) {
        _snackbarEvents.tryEmit(message)
    }

    fun refreshRuntimePermissions() {
        val mic = container.audioCaptureManager.hasMicPermission()
        val overlay = container.canDrawOverlays()
        _hasMicPermission.value = mic
        _hasOverlayPermission.value = overlay
        if (!overlay) {
            voiceVm.onOverlayPermissionRevoked()
        }
        val prefs = preferences.value
        container.ttsManager.refreshState(prefs.selectedLanguage, prefs.voiceConfirmationEnabled)
    }

    // Settings delegates
    fun completeOnboarding() = settingsVm.completeOnboarding()
    fun setAccessibilityMode(mode: AccessibilityMode) = settingsVm.setAccessibilityMode(mode)
    fun setLanguage(language: AppLanguage) = settingsVm.setLanguage(language)
    fun setVadSensitivityDb(db: Int) = settingsVm.setVadSensitivityDb(db)
    fun setVoiceConfirmationEnabled(enabled: Boolean) = settingsVm.setVoiceConfirmationEnabled(enabled)
    fun setAlwaysAskEnabled(enabled: Boolean) = settingsVm.setAlwaysAskEnabled(enabled)
    fun setBlockBankingAppsEnabled(enabled: Boolean) = settingsVm.setBlockBankingAppsEnabled(enabled)
    fun setDirectCallEnabled(enabled: Boolean) = settingsVm.setDirectCallEnabled(enabled)
    fun setWifiOnlyDownload(wifiOnly: Boolean) = settingsVm.setWifiOnlyDownload(wifiOnly)

    // Voice Hub delegates
    fun toggleFloatingOverlayPreview() = voiceVm.toggleFloatingOverlayPreview()
    fun hideFloatingOverlayPreview() = voiceVm.hideFloatingOverlayPreview()
    fun toggleSystemVoiceService() = voiceVm.toggleSystemVoiceService()
    fun dismissExecutionBanner() = voiceVm.dismissExecutionBanner()
    fun startVoiceCapture() = voiceVm.startVoiceCapture()
    fun stopVoiceCapture() = voiceVm.stopVoiceCapture()
    fun killVoicePipeline() = voiceVm.killVoicePipeline()
    fun triggerQuickIntent(transcript: String) = voiceVm.triggerQuickIntent(transcript)
    fun selectDisambiguatedContact(contact: MatchedContact) = voiceVm.selectDisambiguatedContact(contact)
    fun dismissContactDisambiguation() = voiceVm.dismissContactDisambiguation()
    fun confirmPendingAction(allowManualLaunch: Boolean = false) = voiceVm.confirmPendingAction(allowManualLaunch)
    fun cancelPendingAction() = voiceVm.cancelPendingAction()

    // History & Notes delegates
    fun editAndRerunCommand(record: VoiceCommandRecord, newTranscript: String) = historyVm.editAndRerunCommand(record, newTranscript)
    fun retryHistoryCommand(record: VoiceCommandRecord) = historyVm.retryHistoryCommand(record)
    fun addOfflineNote(content: String) = historyVm.addOfflineNote(content)
    fun updateOfflineNote(id: Long, newContent: String) = historyVm.updateOfflineNote(id, newContent)
    fun deleteOfflineNote(id: Long) = historyVm.deleteOfflineNote(id)
    fun shareOfflineNote(content: String) = historyVm.shareOfflineNote(content)
    fun clearLocalHistory() = historyVm.clearLocalHistory()

    // Model Manager delegates
    fun setSimulatedDemoMode(enabled: Boolean) = modelVm.setSimulatedDemoMode(enabled)
    fun dismissModelFeedback() = modelVm.dismissModelFeedback()
    fun updateCustomModelUrl(modelId: String, url: String, startDownloadAfterSave: Boolean = false) =
        modelVm.updateCustomModelUrl(modelId, url, startDownloadAfterSave)
    fun runAsrSelfTest() = modelVm.runAsrSelfTest()
    fun toggleModelDownload(modelId: String) = modelVm.toggleModelDownload(modelId)
    fun cancelModelDownload(modelId: String) = modelVm.cancelModelDownload(modelId)
    fun keepExistingModel(modelId: String) = modelVm.keepExistingModel(modelId)
    fun updateModelToLatest(modelId: String) = modelVm.updateModelToLatest(modelId)
    fun testSlmModel(modelId: String) = modelVm.testSlmModel(modelId)
    fun deleteModel(modelId: String) = modelVm.deleteModel(modelId)
    fun reverifyModel(modelId: String) = modelVm.reverifyModel(modelId)
    fun updatePlaygroundInput(value: String) = modelVm.updatePlaygroundInput(value)
    fun applyPlaygroundSample(prompt: String) = modelVm.applyPlaygroundSample(prompt)
    fun runIntentPlayground() = modelVm.runIntentPlayground()

    override fun onCleared() {
        voiceVm.release()
        modelVm.release()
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
