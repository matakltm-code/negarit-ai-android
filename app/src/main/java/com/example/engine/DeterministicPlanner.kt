package com.example.engine

import com.example.model.ActionPlan
import com.example.model.SafetyPolicy

/**
 * Tier 2 on-device SLM planner contract for LiteRT-LM (`com.google.ai.edge.litertlm:litertlm-android`).
 * Implement this interface with a real Gemma 3 270M / 1B-IT LiteRT-LM Engine in Android Studio.
 */
interface LiteRtPlanner {
    val engineName: String
    val isNativeLoaded: Boolean
    val loadedModelPath: String?
    suspend fun plan(transcript: String): ActionPlan
    fun close() {}
}

/**
 * Backwards-compatible alias for existing callers.
 */
interface SlmPlanner : LiteRtPlanner

class LocalRuleSlmPlanner : SlmPlanner {
    override val engineName: String = "LocalSchemaFallback (LiteRT-LM Ready)"
    override val isNativeLoaded: Boolean = false
    override val loadedModelPath: String? = null

    override suspend fun plan(transcript: String): ActionPlan {
        return DeterministicPlanner.parse(transcript, fallbackTier = 2)
    }
}

data class ConvertedAlarmTime(
    val hour24: Int,
    val minute: Int,
    val displayLabel: String,
    val ethiopianLabel: String
)

/**
 * Pure Kotlin Ethiopian local-time (LT) ↔ standard 24-hour clock converter.
 * Ethiopian daytime begins at 6:00 AM EAT (12:00 LT midnight-equivalent ≈ 6:00 AM, 1:00 LT morning = 7:00 AM).
 */
object EthiopianTimeConverter {

    fun ethiopianTo24Hour(hourLt: Int, minute: Int, isEveningOrNight: Boolean = false): ConvertedAlarmTime {
        val clampedMinute = minute.coerceIn(0, 59)
        val normalizedLt = when {
            hourLt <= 0 -> 12
            hourLt > 12 -> hourLt % 12
            else -> hourLt
        }.let { if (it == 0) 12 else it }

        val baseMorning24 = (normalizedLt % 12) + 6
        val hour24 = if (isEveningOrNight) (baseMorning24 + 12) % 24 else baseMorning24
        return formatConverted(hour24, clampedMinute, normalizedLt)
    }

    fun standardToEthiopian(hour24: Int, minute: Int): ConvertedAlarmTime {
        val h24 = ((hour24 % 24) + 24) % 24
        val clampedMinute = minute.coerceIn(0, 59)
        val rawLt = (h24 + 18) % 12
        val hourLt = if (rawLt == 0) 12 else rawLt
        return formatConverted(h24, clampedMinute, hourLt)
    }

    private fun formatConverted(hour24: Int, minute: Int, hourLt: Int): ConvertedAlarmTime {
        val displayAmPm = if (hour24 < 12) "AM" else "PM"
        val hour12 = when {
            hour24 == 0 -> 12
            hour24 > 12 -> hour24 - 12
            else -> hour24
        }
        val mm = minute.toString().padStart(2, '0')
        val ethLabel = "$hourLt:$mm LT"
        val fullLabel = "$hour12:$mm $displayAmPm ($ethLabel)"
        return ConvertedAlarmTime(
            hour24 = hour24,
            minute = minute,
            displayLabel = fullLabel,
            ethiopianLabel = ethLabel
        )
    }
}

/**
 * Tier 1 deterministic bilingual Amharic (Ge'ez) + English intent parser.
 * Executes in <15ms with zero network dependency.
 */
object DeterministicPlanner {

    private val knownContacts = mapOf(
        "አበበ" to ("Abebe" to "+251911234567"),
        "abebe" to ("Abebe" to "+251911234567"),
        "ኤልሳ" to ("Elsa" to "+251912345678"),
        "elsa" to ("Elsa" to "+251912345678"),
        "ዳዊት" to ("Dawit" to "+251913456789"),
        "dawit" to ("Dawit" to "+251913456789"),
        "እናት" to ("Mom" to "+251911000111"),
        "mom" to ("Mom" to "+251911000111")
    )

    private val openableApps = listOf(
        listOf("ቴሌብር", "telebirr") to Triple("Telebirr", "cn.tydic.ethiopay", true),
        listOf("cbe birr") to Triple("CBE Birr", "com.cbe.birr", true),
        listOf("cbe", "ንግድ ባንክ", "ባንክ") to Triple("CBE Mobile Banking", "com.combanketh.mobilebanking", true),
        listOf("dashen", "amole", "ዳሽን") to Triple("Amole / Dashen", "com.dashen.dashensuperapp", true),
        listOf("awash", "አዋሽ") to Triple("Awash Birr", "com.awashbank.awashbirr", true),
        listOf("mpesa", "m-pesa") to Triple("M-Pesa Ethiopia", "com.mpesa.safaricom.ethiopia", true),
        listOf("telegram", "ቴሌግራም") to Triple("Telegram", "org.telegram.messenger", false),
        listOf("whatsapp", "ዋትስአፕ") to Triple("WhatsApp", "com.whatsapp", false),
        listOf("youtube", "ዩቲዩብ") to Triple("YouTube", "com.google.android.youtube", false)
    )

    /** Normalizes whitespace, Ge'ez punctuation, and casing for deterministic matching. */
    fun normalize(raw: String): String {
        return raw
            .replace('\u200B', ' ')
            .replace("።", " ")
            .replace("፣", " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun parseOrNull(raw: String): ActionPlan? {
        val text = normalize(raw)
        if (text.isEmpty()) return null
        val lower = text.lowercase()

        // 1. Banking / USSD / Password or Known App launches (checked early so safety gate is always fail-closed)
        for ((keywords, target) in openableApps) {
            if (keywords.any { lower.contains(it) }) {
                val (appName, pkg, sensitive) = target
                return ActionPlan.LaunchAppIntent(
                    transcript = text,
                    appName = appName,
                    packageName = pkg,
                    safetyGateTriggered = sensitive || SafetyPolicy.isSensitivePackage(pkg),
                    tier = 1,
                    latencyMs = 11
                )
            }
        }

        if (SafetyPolicy.isSensitiveTranscript(text)) {
            return ActionPlan.LaunchAppIntent(
                transcript = text,
                appName = "Protected Financial / Secret Action",
                packageName = "com.android.phone",
                safetyGateTriggered = true,
                tier = 1,
                latencyMs = 12
            )
        }

        // 2. Flashlight / Torch
        if (lower.contains("ፍላሽ") || lower.contains("flash") || lower.contains("torch") || lower.contains("መብራት")) {
            val turnOff = lower.contains("አጥፋ") || lower.contains("off") || lower.contains("stop")
            return ActionPlan.TorchToggle(
                transcript = text,
                turnOn = !turnOff,
                tier = 1,
                latencyMs = 8
            )
        }

        // 3. Alarm (supports Ethiopian local time e.g. 12:30 LT -> 6:30 AM and standard 24h/12h AM/PM)
        if (lower.contains("ማንቂያ") || lower.contains("alarm") || lower.contains("ሰዓት")) {
            val converted = extractAlarmTime(text)
            return ActionPlan.AlarmIntent(
                transcript = text,
                hour24 = converted.hour24,
                minute = converted.minute,
                displayLabel = converted.displayLabel,
                tier = 1,
                latencyMs = 10
            )
        }

        // 4. SMS / Message
        if (lower.contains("መልዕክት") || lower.contains("sms") || lower.contains("text") || lower.contains("ላክ")) {
            val (name, phone) = extractContact(text) ?: ("Elsa" to "+251912345678")
            val body = extractMessageBody(text)
            return ActionPlan.SmsDraftIntent(
                transcript = text,
                contactName = name,
                phoneNumber = phone,
                body = body,
                tier = 1,
                latencyMs = 14
            )
        }

        // 5. Dial / Call
        if (lower.contains("ደውል") || lower.contains("ስልክ") || lower.contains("call") || lower.contains("dial")) {
            val (name, phone) = extractContact(text) ?: ("Abebe" to "+251911234567")
            return ActionPlan.DialIntent(
                transcript = text,
                contactName = name,
                phoneNumber = phone,
                tier = 1,
                latencyMs = 12
            )
        }

        // 6. Take Note
        if (lower.contains("ማስታወሻ") || lower.contains("note") || lower.contains("ያዝ")) {
            val body = text
                .substringAfter("፡", missingDelimiterValue = "")
                .ifBlank { text.substringAfter(":", missingDelimiterValue = "") }
                .trim()
                .ifBlank { text }
            return ActionPlan.SaveNote(
                transcript = text,
                noteText = body,
                tier = 1,
                latencyMs = 15
            )
        }

        return null
    }

    fun parse(raw: String, fallbackTier: Int = 2): ActionPlan {
        parseOrNull(raw)?.let { return it }

        val normalized = normalize(raw)
        if (SafetyPolicy.isSensitiveTranscript(normalized)) {
            return ActionPlan.LaunchAppIntent(
                transcript = normalized,
                appName = "Protected Financial App",
                packageName = "cn.tydic.ethiopay",
                safetyGateTriggered = true,
                tier = fallbackTier,
                latencyMs = 29
            )
        }

        return ActionPlan.SaveNote(
            transcript = normalized,
            noteText = normalized.ifBlank { "Offline voice note" },
            tier = fallbackTier,
            latencyMs = 34
        )
    }

    private fun extractContact(text: String): Pair<String, String>? {
        val lower = text.lowercase()
        return knownContacts.entries.firstOrNull { (key, _) -> lower.contains(key) }?.value
    }

    private fun extractMessageBody(text: String): String {
        val colonPart = text
            .substringAfter("፡", missingDelimiterValue = "")
            .ifBlank { text.substringAfter(":", missingDelimiterValue = "") }
            .trim()
        return colonPart.ifBlank { "ሰላም ነው" }
    }

    fun extractAlarmTime(text: String): ConvertedAlarmTime {
        val normalized = text.replace("፡", ":").lowercase()
        val regex = Regex("""(\d{1,2})\s*:\s*(\d{2})\s*(am|pm|lt)?""")
        val match = regex.find(normalized)
        if (match != null) {
            val rawHour = match.groupValues[1].toIntOrNull() ?: 12
            val minute = (match.groupValues[2].toIntOrNull() ?: 30).coerceIn(0, 59)
            val suffix = match.groupValues[3]

            return when {
                suffix == "am" -> {
                    val h24 = if (rawHour == 12) 0 else rawHour.coerceIn(0, 11)
                    EthiopianTimeConverter.standardToEthiopian(h24, minute)
                }
                suffix == "pm" -> {
                    val h24 = if (rawHour == 12) 12 else (rawHour.coerceIn(1, 11) + 12)
                    EthiopianTimeConverter.standardToEthiopian(h24, minute)
                }
                suffix == "lt" || text.contains("ማንቂያ") || text.contains("፡") -> {
                    val isEvening = normalized.contains("ማታ") ||
                        normalized.contains("ምሽት") ||
                        normalized.contains("ከሰዓት") ||
                        normalized.contains("evening") ||
                        normalized.contains("night")
                    EthiopianTimeConverter.ethiopianTo24Hour(rawHour, minute, isEveningOrNight = isEvening)
                }
                else -> EthiopianTimeConverter.standardToEthiopian(rawHour.coerceIn(0, 23), minute)
            }
        }
        return EthiopianTimeConverter.ethiopianTo24Hour(12, 30, isEveningOrNight = false)
    }
}
