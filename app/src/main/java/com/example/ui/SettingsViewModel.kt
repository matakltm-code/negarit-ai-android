package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.model.AccessibilityMode
import com.example.model.AppLanguage
import com.example.model.DownloadState
import com.example.model.UserPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Focused ViewModel managing onboarding, localization, VAD, safety toggles, and TTS status refresh.
 */
class SettingsViewModel(
    private val container: AppContainer,
    private val modelStatesProvider: () -> Map<String, DownloadState> = { emptyMap() },
    private val onEmitSnackbar: (String) -> Unit = {},
    externalScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    val preferences: StateFlow<UserPreferences> = container.preferencesRepository.preferencesFlow
        .stateIn(scope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

    val onboardingCompleteResolved: StateFlow<Boolean?> = container.preferencesRepository.preferencesFlow
        .map<UserPreferences, Boolean?> { it.onboardingComplete }
        .stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch {
            preferences.collect { prefs ->
                container.ttsManager.refreshState(prefs.selectedLanguage, prefs.voiceConfirmationEnabled)
            }
        }
    }

    fun completeOnboarding() {
        scope.launch {
            container.preferencesRepository.setOnboardingComplete(true)
        }
    }

    fun setAccessibilityMode(mode: AccessibilityMode) {
        scope.launch {
            container.preferencesRepository.setAccessibilityMode(mode)
        }
    }

    fun setLanguage(language: AppLanguage) {
        scope.launch {
            container.preferencesRepository.setLanguage(language)
            container.ttsManager.refreshState(language, preferences.value.voiceConfirmationEnabled)
            if (language == AppLanguage.AFAAN_OROMO || language == AppLanguage.TIGRIGNA) {
                val modelId = if (language == AppLanguage.AFAAN_OROMO) "oromo_zipformer" else "tigrigna_zipformer"
                val ready = modelStatesProvider()[modelId] is DownloadState.Ready
                if (!ready) {
                    val name = if (language == AppLanguage.AFAAN_OROMO) "Afaan Oromo" else "Tigrigna"
                    onEmitSnackbar("$name speech model not downloaded yet (Coming Soon) — live STT gated.")
                }
            }
        }
    }

    fun setVadSensitivityDb(db: Int) {
        scope.launch {
            container.preferencesRepository.setVadSensitivityDb(db)
        }
    }

    fun setVoiceConfirmationEnabled(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setVoiceConfirmationEnabled(enabled)
            container.ttsManager.refreshState(preferences.value.selectedLanguage, enabled)
        }
    }

    fun setAlwaysAskEnabled(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setAlwaysAskEnabled(enabled)
        }
    }

    fun setBlockBankingAppsEnabled(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setBlockBankingAppsEnabled(enabled)
        }
    }

    fun setDirectCallEnabled(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setDirectCallEnabled(enabled)
        }
    }

    fun setWifiOnlyDownload(wifiOnly: Boolean) {
        scope.launch {
            container.preferencesRepository.setWifiOnlyDownload(wifiOnly)
        }
    }
}
