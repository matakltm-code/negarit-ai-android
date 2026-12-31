package com.example.model

import androidx.compose.runtime.Immutable
import com.example.engine.SttSource
import com.example.engine.TtsAvailabilityStatus

enum class MicGateAction {
    NONE,
    GRANT_MIC_PERMISSION,
    GO_TO_MODELS
}

/**
 * Single reactive source of truth for feature availability across Voice Hub,
 * Model Manager, Floating Overlay, and Settings.
 */
@Immutable
data class FeatureGateState(
    val hasMicPermission: Boolean = false,
    val hasOverlayPermission: Boolean = false,
    val simulatedDemoMode: Boolean = true,
    val selectedLanguage: AppLanguage = AppLanguage.AMHARIC,
    val isLanguageModelReady: Boolean = false,
    val isNativeAsrReady: Boolean = false,
    val isSystemSttAvailable: Boolean = false,
    val isSlmReady: Boolean = false,
    val activeSlmName: String? = null,
    val isTtsEnabled: Boolean = true,
    val ttsStatus: TtsAvailabilityStatus = TtsAvailabilityStatus.INITIALIZING,
    val ttsStatusDetail: String = "Checking device TTS voice packs...",
    val isBankingSafetyEnabled: Boolean = true,
    // Derived gates
    val isMicEnabled: Boolean = true,
    val isOfflineTinyAsrLocked: Boolean = false,
    val canUseSystemSttFallback: Boolean = false,
    val micGateReason: String? = null,
    val micGateAction: MicGateAction = MicGateAction.NONE,
    val activeSttSource: SttSource = SttSource.SIMULATED,
    val languageWarning: String? = null,
    val slmGateBadge: String = "Locked — Download Gemma in Models",
    val canStartOverlay: Boolean = false,
    val overlayGateReason: String? = null
)

/**
 * Pure Kotlin calculator deriving `FeatureGateState` from permissions, verified model states,
 * preferences, and TTS readiness. Directly unit-testable on the JVM.
 */
object FeatureGateCalculator {

    private fun requiredAsrModelId(language: AppLanguage): String = when (language) {
        AppLanguage.AMHARIC, AppLanguage.ENGLISH -> "amharic_tiny_asr_int4"
        AppLanguage.AFAAN_OROMO -> "oromo_zipformer"
        AppLanguage.TIGRIGNA -> "tigrigna_zipformer"
    }

    private fun requiredAsrLabel(language: AppLanguage): String = when (language) {
        AppLanguage.AMHARIC, AppLanguage.ENGLISH -> "Amharic ASR model (35 MB)"
        AppLanguage.AFAAN_OROMO -> "Afaan Oromo Zipformer (42 MB)"
        AppLanguage.TIGRIGNA -> "Tigrigna Zipformer (38 MB)"
    }

    fun compute(
        preferences: UserPreferences,
        modelStates: Map<String, DownloadState>,
        hasMicPermission: Boolean,
        hasOverlayPermission: Boolean,
        simulatedDemoMode: Boolean,
        isNativeAsrLoaded: Boolean,
        isSystemSttAvailable: Boolean,
        ttsStatus: TtsAvailabilityStatus,
        ttsStatusDetail: String
    ): FeatureGateState {
        val lang = preferences.selectedLanguage
        val asrModelId = requiredAsrModelId(lang)
        val asrState = modelStates[asrModelId]
        val isVerifiedFileReady = asrState is DownloadState.Ready && !asrState.isSimulated
        val isAnyReadyForDemo = asrState is DownloadState.Ready
        val isLangModelReady = if (simulatedDemoMode) isAnyReadyForDemo else isVerifiedFileReady
        val isUnsupportedComingSoonLang = lang == AppLanguage.AFAAN_OROMO || lang == AppLanguage.TIGRIGNA

        val gemma1bReady = modelStates["gemma_3_1b_it_litert"] is DownloadState.Ready
        val gemma270mReady = modelStates["gemma_3_270m_compact"] is DownloadState.Ready
        val isSlmReady = gemma1bReady || gemma270mReady
        val activeSlmName = when {
            gemma1bReady -> "Gemma 3 1B-IT"
            gemma270mReady -> "Gemma 3 270M Compact"
            else -> null
        }

        val slmGateBadge = if (isSlmReady && activeSlmName != null) {
            "Tier 2 Ready • $activeSlmName"
        } else {
            "Locked — Download Gemma in Models"
        }

        val languageWarning = when {
            isUnsupportedComingSoonLang && !isVerifiedFileReady -> {
                val langName = if (lang == AppLanguage.AFAAN_OROMO) "Afaan Oromo" else "Tigrigna"
                "$langName model not downloaded (Coming Soon). Live STT for $langName is gated until its model is ready."
            }
            !simulatedDemoMode && !isVerifiedFileReady -> {
                "Download ${requiredAsrLabel(lang)} to enable offline TinyASR."
            }
            else -> null
        }

        val micGateReason: String?
        val micGateAction: MicGateAction
        val isMicEnabled: Boolean
        val isOfflineTinyAsrLocked: Boolean
        val canUseSystemSttFallback: Boolean
        val activeSttSource: SttSource

        when {
            simulatedDemoMode && !isUnsupportedComingSoonLang -> {
                isMicEnabled = true
                isOfflineTinyAsrLocked = false
                canUseSystemSttFallback = false
                micGateReason = null
                micGateAction = MicGateAction.NONE
                activeSttSource = SttSource.SIMULATED
            }
            isUnsupportedComingSoonLang && !isVerifiedFileReady -> {
                isMicEnabled = false
                isOfflineTinyAsrLocked = true
                canUseSystemSttFallback = false
                val langName = if (lang == AppLanguage.AFAAN_OROMO) "Afaan Oromo" else "Tigrigna"
                micGateReason = "$langName speech model is not downloaded (Coming Soon). Switch language or check Models."
                micGateAction = MicGateAction.GO_TO_MODELS
                activeSttSource = SttSource.NATIVE_TINY_ASR
            }
            !hasMicPermission -> {
                isMicEnabled = false
                isOfflineTinyAsrLocked = true
                canUseSystemSttFallback = false
                micGateReason = "Grant Microphone permission (RECORD_AUDIO) to enable live voice recognition."
                micGateAction = MicGateAction.GRANT_MIC_PERMISSION
                activeSttSource = if (isNativeAsrLoaded && isVerifiedFileReady) SttSource.NATIVE_TINY_ASR else SttSource.SYSTEM_STT
            }
            isNativeAsrLoaded && isVerifiedFileReady -> {
                isMicEnabled = true
                isOfflineTinyAsrLocked = false
                canUseSystemSttFallback = false
                micGateReason = null
                micGateAction = MicGateAction.NONE
                activeSttSource = SttSource.NATIVE_TINY_ASR
            }
            isSystemSttAvailable -> {
                // Live mode without native .so libraries yet: explicitly label Android System STT
                // and keep offline TinyASR download CTA visible when the offline pack isn't ready.
                isMicEnabled = true
                isOfflineTinyAsrLocked = !isVerifiedFileReady
                canUseSystemSttFallback = true
                micGateReason = if (!isVerifiedFileReady) {
                    "Download ${requiredAsrLabel(lang)} for offline TinyASR. Tap the mic to test with Android System STT."
                } else {
                    "Native TinyASR runtime not linked in this build — using Android System STT."
                }
                micGateAction = if (!isVerifiedFileReady) MicGateAction.GO_TO_MODELS else MicGateAction.NONE
                activeSttSource = SttSource.SYSTEM_STT
            }
            else -> {
                isMicEnabled = false
                isOfflineTinyAsrLocked = true
                canUseSystemSttFallback = false
                micGateReason = "Download ${requiredAsrLabel(lang)} to enable voice recognition (System STT unavailable)."
                micGateAction = MicGateAction.GO_TO_MODELS
                activeSttSource = SttSource.NATIVE_TINY_ASR
            }
        }

        val overlayGateReason = if (hasOverlayPermission) {
            null
        } else {
            "Grant Draw Over Other Apps permission (SYSTEM_ALERT_WINDOW) to enable the Floating Overlay."
        }

        return FeatureGateState(
            hasMicPermission = hasMicPermission,
            hasOverlayPermission = hasOverlayPermission,
            simulatedDemoMode = simulatedDemoMode,
            selectedLanguage = lang,
            isLanguageModelReady = isLangModelReady,
            isNativeAsrReady = isNativeAsrLoaded && isVerifiedFileReady,
            isSystemSttAvailable = isSystemSttAvailable,
            isSlmReady = isSlmReady,
            activeSlmName = activeSlmName,
            isTtsEnabled = preferences.voiceConfirmationEnabled,
            ttsStatus = ttsStatus,
            ttsStatusDetail = ttsStatusDetail,
            isBankingSafetyEnabled = preferences.blockBankingAppsEnabled,
            isMicEnabled = isMicEnabled,
            isOfflineTinyAsrLocked = isOfflineTinyAsrLocked,
            canUseSystemSttFallback = canUseSystemSttFallback,
            micGateReason = micGateReason,
            micGateAction = micGateAction,
            activeSttSource = activeSttSource,
            languageWarning = languageWarning,
            slmGateBadge = slmGateBadge,
            canStartOverlay = hasOverlayPermission,
            overlayGateReason = overlayGateReason
        )
    }
}
