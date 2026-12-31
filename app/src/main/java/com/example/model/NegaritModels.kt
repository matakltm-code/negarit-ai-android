package com.example.model

import androidx.compose.runtime.Immutable

enum class ModelKind { ASR, SLM }

@Immutable
data class ModelCatalogEntry(
    val id: String,
    val displayName: String,
    val subtitle: String,
    val languageLabel: String,
    val kind: ModelKind,
    val formatTag: String,
    val sizeBytes: Long,
    val downloadUrl: String,
    val sha256Hex: String,
    val isAvailable: Boolean = true,
    val isComingSoon: Boolean = false,
    val licenseNote: String = "",
    val hasLiveUrl: Boolean = false,
    val modelVersion: String = "1.0.0",
    val ed25519SignatureBase64: String = "",
    val ed25519PublicKeyBase64: String = ""
) {
    val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
    val hasEd25519Pin: Boolean
        get() = ed25519SignatureBase64.isNotBlank() && ed25519PublicKeyBase64.isNotBlank()
}

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Ready(
        val localPath: String,
        val sha256Verified: Boolean = true,
        val latencyMs: Int = 38,
        val isSimulated: Boolean = false,
        val sha256Short: String = "",
        val fullSha256Hex: String = "",
        val sizeBytes: Long = 0L,
        val reusedAfterUpdate: Boolean = false,
        val updateAvailableForSha256: String? = null
    ) : DownloadState
    data class Paused(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val isSimulated: Boolean = false
    ) : DownloadState
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedMbps: Double,
        val rangeSupported: Boolean,
        val httpStatus: Int = 206,
        val isSimulated: Boolean = false,
        val etaSeconds: Long? = null
    ) : DownloadState
    data class Verifying(val totalBytes: Long, val isSimulated: Boolean = false) : DownloadState
    data class Failed(
        val message: String,
        val downloadedBytes: Long,
        val isSimulated: Boolean = false
    ) : DownloadState
}

enum class CommandStatus(val label: String) {
    EXECUTED("Executed"),
    PENDING("Pending"),
    ABORTED("Aborted"),
    BLOCKED("Blocked")
}

enum class AudioCaptureMode(val label: String) {
    SIMULATED("Simulated"),
    LIVE_AUDIO("Live Audio")
}

sealed interface VoicePipelineState {
    val label: String
    val isActive: Boolean get() = false

    data object Idle : VoicePipelineState {
        override val label: String = "Idle"
    }
    data object Recording : VoicePipelineState {
        override val label: String = "Recording"
        override val isActive: Boolean = true
    }
    data object Transcribing : VoicePipelineState {
        override val label: String = "Transcribing"
        override val isActive: Boolean = true
    }
    data object Planning : VoicePipelineState {
        override val label: String = "Planning"
        override val isActive: Boolean = true
    }
    data object AwaitingConfirm : VoicePipelineState {
        override val label: String = "Awaiting Confirm"
        override val isActive: Boolean = true
    }
    data object Executing : VoicePipelineState {
        override val label: String = "Executing"
        override val isActive: Boolean = true
    }
    data class Done(val summary: String = "Done") : VoicePipelineState {
        override val label: String = "Done"
    }
    data class Error(val message: String) : VoicePipelineState {
        override val label: String = "Error"
    }
}

@Immutable
data class OfflineNoteRecord(
    val id: Long = 0,
    val content: String,
    val timestampMillis: Long = System.currentTimeMillis()
)

@Immutable
data class VoiceCommandRecord(
    val id: Long = 0,
    val transcriptAmharic: String,
    val englishSummary: String,
    val intentType: String,
    val targetLabel: String,
    val status: CommandStatus,
    val tierUsed: Int = 1,
    val latencyMs: Int = 12,
    val safetyGateTriggered: Boolean = false,
    val auditSource: String = "VOICE_HUB",
    val timestampMillis: Long = System.currentTimeMillis()
)

sealed interface ActionPlan {
    val transcript: String
    val englishSummary: String
    val amharicSummary: String
    val intentType: String
    val tier: Int
    val latencyMs: Int
    val requiresConfirmation: Boolean
    val safetyGateTriggered: Boolean
    val targetPackage: String? get() = null

    data class DialIntent(
        override val transcript: String,
        val contactName: String,
        val phoneNumber: String,
        override val tier: Int = 1,
        override val latencyMs: Int = 12
    ) : ActionPlan {
        override val englishSummary: String = "Call $contactName ($phoneNumber)"
        override val amharicSummary: String = "ስልክ መደወል: $contactName"
        override val intentType: String = "DIAL_CONTACT"
        override val requiresConfirmation: Boolean = true
        override val safetyGateTriggered: Boolean = false
    }

    data class SmsDraftIntent(
        override val transcript: String,
        val contactName: String,
        val phoneNumber: String,
        val body: String,
        override val tier: Int = 1,
        override val latencyMs: Int = 14
    ) : ActionPlan {
        override val englishSummary: String = "Draft SMS to $contactName: $body"
        override val amharicSummary: String = "መልዕክት መላክ: $contactName"
        override val intentType: String = "SEND_SMS"
        override val requiresConfirmation: Boolean = true
        override val safetyGateTriggered: Boolean = false
    }

    data class LaunchAppIntent(
        override val transcript: String,
        val appName: String,
        val packageName: String,
        override val safetyGateTriggered: Boolean,
        override val tier: Int = 1,
        override val latencyMs: Int = 11
    ) : ActionPlan {
        override val targetPackage: String = packageName
        override val englishSummary: String =
            if (safetyGateTriggered) "Open $appName (Safety Gate Active)" else "Open $appName"
        override val amharicSummary: String = "$appName መክፈት"
        override val intentType: String = "LAUNCH_APP"
        override val requiresConfirmation: Boolean = true
    }

    data class AlarmIntent(
        override val transcript: String,
        val hour24: Int,
        val minute: Int,
        val displayLabel: String,
        override val tier: Int = 1,
        override val latencyMs: Int = 10
    ) : ActionPlan {
        override val englishSummary: String = "Set Alarm for $displayLabel"
        override val amharicSummary: String = "ማንቂያ ሰዓት: $displayLabel"
        override val intentType: String = "SET_ALARM"
        override val requiresConfirmation: Boolean = false
        override val safetyGateTriggered: Boolean = false
    }

    data class TorchToggle(
        override val transcript: String,
        val turnOn: Boolean,
        override val tier: Int = 1,
        override val latencyMs: Int = 8
    ) : ActionPlan {
        override val englishSummary: String = "Toggle Device Flashlight ${if (turnOn) "ON" else "OFF"}"
        override val amharicSummary: String = if (turnOn) "ፍላሽ ማብራት" else "ፍላሽ ማጥፋት"
        override val intentType: String = "TOGGLE_TORCH"
        override val requiresConfirmation: Boolean = false
        override val safetyGateTriggered: Boolean = false
    }

    data class SaveNote(
        override val transcript: String,
        val noteText: String,
        override val tier: Int = 1,
        override val latencyMs: Int = 15
    ) : ActionPlan {
        override val englishSummary: String = "Save Offline Note: $noteText"
        override val amharicSummary: String = "ማስታወሻ መያዝ"
        override val intentType: String = "SAVE_NOTE"
        override val requiresConfirmation: Boolean = false
        override val safetyGateTriggered: Boolean = false
    }

    fun toJsonString(): String {
        val escapedTranscript = transcript.replace("\"", "\\\"")
        return when (this) {
            is DialIntent -> """{ "intent": "DIAL_CONTACT", "target": "$contactName", "number": "$phoneNumber", "tier": $tier }"""
            is SmsDraftIntent -> """{ "intent": "SEND_SMS", "contact": "$contactName", "body": "$body", "tier": $tier }"""
            is LaunchAppIntent -> """{ "intent": "LAUNCH_APP", "package": "$packageName", "safetyGate": $safetyGateTriggered, "tier": $tier }"""
            is AlarmIntent -> """{ "intent": "SET_ALARM", "hour": $hour24, "minute": $minute, "label": "$displayLabel", "tier": $tier }"""
            is TorchToggle -> """{ "intent": "TOGGLE_TORCH", "state": "${if (turnOn) "ON" else "OFF"}", "tier": $tier }"""
            is SaveNote -> """{ "intent": "SAVE_NOTE", "body": "$noteText", "raw": "$escapedTranscript", "tier": $tier }"""
        }
    }
}

enum class AccessibilityMode(val title: String) {
    STANDARD_INTENTS("Standard Intents (Safe)"),
    ADVANCED_SCREEN_CONTROL("Advanced Screen Control")
}

enum class AppLanguage(val code: String, val label: String, val statusLabel: String) {
    AMHARIC("am", "አማርኛ (Default)", "አማርኛ / Amharic"),
    ENGLISH("en", "English", "English"),
    AFAAN_OROMO("om", "Afaan Oromo", "Afaan Oromo"),
    TIGRIGNA("ti", "ትግርኛ / Tigrigna", "ትግርኛ / Tigrigna")
}

@Immutable
data class UserPreferences(
    val onboardingComplete: Boolean = false,
    val selectedLanguage: AppLanguage = AppLanguage.AMHARIC,
    val vadSensitivityDb: Int = -32,
    val voiceConfirmationEnabled: Boolean = true,
    val alwaysAskEnabled: Boolean = true,
    val blockBankingAppsEnabled: Boolean = true,
    val directCallEnabled: Boolean = false,
    val wifiOnlyDownload: Boolean = true,
    val accessibilityMode: AccessibilityMode = AccessibilityMode.STANDARD_INTENTS
)

/**
 * Fail-closed safety policy for Ethiopian financial apps, USSD payment codes, OTP/password terms, and auth screens.
 * Any action touching a sensitive package or keyword blocks automated execution and requires explicit manual user approval.
 */
object SafetyPolicy {
    val BLOCKED_PACKAGES: Set<String> = setOf(
        "cn.tydic.ethiopay",                // Telebirr
        "com.combanketh.mobilebanking",     // CBE Mobile Banking
        "com.cbe.birr",                     // CBE Birr
        "com.dashen.dashensuperapp",        // Amole / Dashen
        "com.awashbank.awashbirr",          // Awash Birr
        "com.boa.mobilebanking",            // Bank of Abyssinia
        "com.mpesa.safaricom.ethiopia",     // M-Pesa Ethiopia
        "com.android.phone"                 // Raw USSD execution surfaces
    )

    private val BANKING_AND_SECRET_KEYWORDS = listOf(
        "ቴሌብር", "telebirr", "cbe", "ባንክ", "bank", "birr", "ብር", "mpesa", "amole", "awash",
        "password", "passcode", "pin", "otp", "cvv", "secret", "የይለፍ ቃል", "የይለፍ", "ፒን", "ኮድ",
        "ussd", "*804#", "*127#", "*889#", "*999#", "*847#"
    )

    private val USSD_PATTERN = Regex("""\*\d{2,4}(?:\*[\d#]+)*#""")

    fun isSensitivePackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return BLOCKED_PACKAGES.contains(packageName.lowercase())
    }

    fun isSensitiveTranscript(transcript: String): Boolean {
        val lower = transcript.lowercase()
        return USSD_PATTERN.containsMatchIn(lower) ||
            BANKING_AND_SECRET_KEYWORDS.any { lower.contains(it) }
    }

    fun requiresPhysicalConfirmation(
        plan: ActionPlan,
        preferences: UserPreferences
    ): Boolean {
        // Fail-closed: banking/USSD/secrets always require physical confirmation.
        if (plan.safetyGateTriggered || isSensitivePackage(plan.targetPackage) || isSensitiveTranscript(plan.transcript)) {
            return true
        }
        return if (preferences.alwaysAskEnabled) {
            plan.requiresConfirmation
        } else {
            false
        }
    }

    fun isHardBlocked(plan: ActionPlan, preferences: UserPreferences): Boolean {
        return preferences.blockBankingAppsEnabled &&
            (plan.safetyGateTriggered || isSensitivePackage(plan.targetPackage) || isSensitiveTranscript(plan.transcript))
    }

    fun canProceedWithManualLaunch(
        plan: ActionPlan,
        preferences: UserPreferences,
        userApprovedManualLaunch: Boolean
    ): Boolean {
        if (!isHardBlocked(plan, preferences)) return true
        return userApprovedManualLaunch && plan is ActionPlan.LaunchAppIntent
    }
}
