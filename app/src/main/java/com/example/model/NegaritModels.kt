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
    val isComingSoon: Boolean = false
) {
    val sizeMb: Double get() = sizeBytes / (1024.0 * 1024.0)
}

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Ready(val localPath: String, val sha256Verified: Boolean = true, val latencyMs: Int = 38) : DownloadState
    data class Paused(val downloadedBytes: Long, val totalBytes: Long) : DownloadState
    data class Downloading(
        val downloadedBytes: Long,
        val totalBytes: Long,
        val speedMbps: Double,
        val rangeSupported: Boolean
    ) : DownloadState
    data class Verifying(val totalBytes: Long) : DownloadState
    data class Failed(val message: String, val downloadedBytes: Long) : DownloadState
}

enum class CommandStatus(val label: String) {
    EXECUTED("Executed"),
    PENDING("Pending"),
    ABORTED("Aborted")
}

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
    val wifiOnlyDownload: Boolean = true,
    val accessibilityMode: AccessibilityMode = AccessibilityMode.STANDARD_INTENTS
)

/**
 * Fail-closed safety policy for Ethiopian financial apps, USSD payment codes, and auth screens.
 * Any action touching a sensitive package requires explicit physical tap confirmation.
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

    private val BANKING_KEYWORDS = listOf(
        "ቴሌብር", "telebirr", "cbe", "ባንክ", "bank", "birr", "ብር", "mpesa", "amole", "awash", "*804#", "*127#", "*889#"
    )

    fun isSensitivePackage(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return false
        return BLOCKED_PACKAGES.contains(packageName.lowercase())
    }

    fun isSensitiveTranscript(transcript: String): Boolean {
        val lower = transcript.lowercase()
        return BANKING_KEYWORDS.any { lower.contains(it) }
    }

    fun requiresPhysicalConfirmation(
        plan: ActionPlan,
        preferences: UserPreferences
    ): Boolean {
        // Fail-closed: banking/USSD always requires physical confirmation when policy is active.
        if (plan.safetyGateTriggered || isSensitivePackage(plan.targetPackage)) {
            return true
        }
        return if (preferences.alwaysAskEnabled) {
            plan.requiresConfirmation
        } else {
            plan is ActionPlan.LaunchAppIntent && isSensitivePackage(plan.packageName)
        }
    }

    fun isHardBlocked(plan: ActionPlan, preferences: UserPreferences): Boolean {
        return preferences.blockBankingAppsEnabled &&
            (plan.safetyGateTriggered || isSensitivePackage(plan.targetPackage))
    }
}
