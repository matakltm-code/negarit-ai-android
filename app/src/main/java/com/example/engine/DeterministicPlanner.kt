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

/**
 * Strictly validates JSON emitted by on-device Gemma 3 270M / 1B-IT LiteRT-LM models
 * before any [ActionPlan] is allowed to reach [SafetyPolicy] or [ActionExecutor].
 */
object LiteRtPlanSchemaValidator {
    private val ALLOWED_INTENTS = setOf(
        "DIAL_CONTACT", "SEND_SMS", "LAUNCH_APP", "SET_ALARM", "TOGGLE_TORCH", "SAVE_NOTE"
    )

    fun parseAndValidate(
        rawJson: String,
        originalTranscript: String,
        tier: Int = 2,
        latencyMs: Int = 120
    ): ActionPlan? {
        val cleaned = rawJson
            .trim()
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        if (!cleaned.startsWith("{") || !cleaned.endsWith("}")) return null

        val obj = runCatching { org.json.JSONObject(cleaned) }.getOrNull() ?: return null
        val intent = obj.optString("intent", "").trim().uppercase()
        if (intent !in ALLOWED_INTENTS) return null

        return when (intent) {
            "DIAL_CONTACT" -> {
                val target = obj.optString("target", "").trim().take(80)
                val number = obj.optString("number", "").trim().take(32)
                if (target.isEmpty() || number.isEmpty()) return null
                if (ActionExecutor.sanitizeDialNumber(number) == null) return null
                ActionPlan.DialIntent(originalTranscript, target, number, tier = tier, latencyMs = latencyMs)
            }
            "SEND_SMS" -> {
                val contact = obj.optString("contact", "").trim().take(80)
                val number = obj.optString("number", "+251912345678").trim().take(32)
                val body = obj.optString("body", "").trim().take(320)
                if (contact.isEmpty() || body.isEmpty()) return null
                if (ActionExecutor.sanitizeDialNumber(number) == null) return null
                ActionPlan.SmsDraftIntent(originalTranscript, contact, number, body, tier = tier, latencyMs = latencyMs)
            }
            "LAUNCH_APP" -> {
                val pkg = obj.optString("package", "").trim().take(128)
                val appName = obj.optString("appName", pkg).trim().take(80)
                if (!Regex("""^[a-zA-Z0-9._]+$""").matches(pkg) || !pkg.contains('.')) return null
                val sensitive = obj.optBoolean("safetyGate", false) ||
                    SafetyPolicy.isSensitivePackage(pkg) ||
                    SafetyPolicy.isSensitiveTranscript(originalTranscript)
                ActionPlan.LaunchAppIntent(
                    transcript = originalTranscript,
                    appName = appName,
                    packageName = pkg,
                    safetyGateTriggered = sensitive,
                    tier = tier,
                    latencyMs = latencyMs
                )
            }
            "SET_ALARM" -> {
                if (!obj.has("hour") || !obj.has("minute")) return null
                val hour = obj.optInt("hour", -1)
                val minute = obj.optInt("minute", -1)
                if (hour !in 0..23 || minute !in 0..59) return null
                val converted = EthiopianTimeConverter.standardToEthiopian(hour, minute)
                val label = obj.optString("label", converted.displayLabel).ifBlank { converted.displayLabel }
                ActionPlan.AlarmIntent(originalTranscript, hour, minute, label, tier = tier, latencyMs = latencyMs)
            }
            "TOGGLE_TORCH" -> {
                val stateStr = obj.optString("state", "").trim().uppercase()
                if (stateStr != "ON" && stateStr != "OFF") return null
                ActionPlan.TorchToggle(originalTranscript, turnOn = stateStr == "ON", tier = tier, latencyMs = latencyMs)
            }
            "SAVE_NOTE" -> {
                val body = obj.optString("body", "").trim().take(1_000)
                if (body.isEmpty()) return null
                ActionPlan.SaveNote(originalTranscript, body, tier = tier, latencyMs = latencyMs)
            }
            else -> null
        }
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

    /**
     * Folds common Amharic/Ge'ez homophones to canonical forms for resilient ASR matching:
     * - ሐ/ኀ families -> ሀ family
     * - ሠ family -> ሰ family
     * - ዐ family -> አ family
     * - ፀ family -> ጸ family
     */
    fun foldGeezHomophones(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            val code = ch.code
            val mapped = when (code) {
                in 0x1210..0x1216 -> (0x1200 + (code - 0x1210)).toChar() // ሐ-ሖ -> ሀ-ሆ
                in 0x1280..0x1286 -> (0x1200 + (code - 0x1280)).toChar() // ኀ-ኆ -> ሀ-ሆ
                in 0x1220..0x1226 -> (0x1230 + (code - 0x1220)).toChar() // ሠ-ሦ -> ሰ-ሶ
                in 0x12D0..0x12D6 -> (0x12A0 + (code - 0x12D0)).toChar() // ዐ-ዖ -> አ-ኦ
                in 0x1340..0x1346 -> (0x1338 + (code - 0x1340)).toChar() // ፀ-ፆ -> ጸ-ጾ
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    /** Converts contiguous Ethiopic numerals (፩–፺፱) into Arabic digits for time parsing. */
    fun convertEthiopicNumerals(input: String): String {
        val values = mapOf(
            '፩' to 1, '፪' to 2, '፫' to 3, '፬' to 4, '፭' to 5,
            '፮' to 6, '፯' to 7, '፰' to 8, '፱' to 9,
            '፲' to 10, '፳' to 20, '፴' to 30, '፵' to 40, '፶' to 50,
            '፷' to 60, '፸' to 70, '፹' to 80, '፺' to 90
        )
        val out = StringBuilder(input.length)
        var i = 0
        while (i < input.length) {
            val first = values[input[i]]
            if (first == null) {
                out.append(input[i])
                i++
            } else {
                var total = 0
                while (i < input.length) {
                    val v = values[input[i]] ?: break
                    total += v
                    i++
                }
                out.append(total)
            }
        }
        return out.toString()
    }

    fun parseOrNull(raw: String): ActionPlan? {
        val text = normalize(raw)
        if (text.isEmpty()) return null
        val matchText = foldGeezHomophones(convertEthiopicNumerals(text))
        val lower = matchText.lowercase()

        // 1. Banking / USSD / Password or Known App launches (checked early so safety gate is always fail-closed)
        for ((keywords, target) in openableApps) {
            if (keywords.any { kw -> lower.contains(foldGeezHomophones(kw)) }) {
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
        if (lower.contains("ማንቂያ") || lower.contains("alarm") || lower.contains(foldGeezHomophones("ሰዓት"))) {
            val converted = extractAlarmTime(matchText)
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
            val (name, phone) = extractContact(matchText) ?: ("Elsa" to "+251912345678")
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
            val (name, phone) = extractContact(matchText) ?: ("Abebe" to "+251911234567")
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
        val folded = foldGeezHomophones(text).lowercase()
        return knownContacts.entries.firstOrNull { (key, _) -> folded.contains(foldGeezHomophones(key)) }?.value
    }

    private fun extractMessageBody(text: String): String {
        val colonPart = text
            .substringAfter("፡", missingDelimiterValue = "")
            .ifBlank { text.substringAfter(":", missingDelimiterValue = "") }
            .trim()
        return colonPart.ifBlank { "ሰላም ነው" }
    }

    fun extractAlarmTime(text: String): ConvertedAlarmTime {
        val convertedDigits = convertEthiopicNumerals(foldGeezHomophones(text))
        val normalized = convertedDigits
            .replace("፡", ":")
            .replace(Regex("""\s*:\s*"""), ":")
            .lowercase()
        val regex = Regex("""(\d{1,2}):(\d{2})\s*(am|pm|lt)?""")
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
                suffix == "lt" || normalized.contains("ማንቂያ") || text.contains("፡") -> {
                    val isEvening = normalized.contains("ማታ") ||
                        normalized.contains("ምሽት") ||
                        normalized.contains(foldGeezHomophones("ከሰዓት")) ||
                        normalized.contains("ከሰአት") ||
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
