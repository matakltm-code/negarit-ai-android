package com.example

import com.example.engine.DeterministicPlanner
import com.example.engine.EthiopianTimeConverter
import com.example.engine.ManifestValidationResult
import com.example.engine.ModelManifestValidator
import com.example.engine.PcmRingBuffer
import com.example.engine.SttSource
import com.example.engine.TtsAvailabilityStatus
import com.example.engine.parseRetryAfterSeconds
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.DownloadState
import com.example.model.FeatureGateCalculator
import com.example.model.MicGateAction
import com.example.model.SafetyPolicy
import com.example.model.UserPreferences
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class NegaritCoreUnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // ---- 1. Intent Normalization & Amharic/English Parsing ----

    @Test
    fun normalize_stripsZeroWidthAndGeezPunctuation() {
        val raw = "  ለአበበ\u200B  ደውል።  "
        assertEquals("ለአበበ ደውል", DeterministicPlanner.normalize(raw))
    }

    @Test
    fun parseOrNull_handlesBilingualTier1Intents() {
        val call = DeterministicPlanner.parseOrNull("ለአበበ ደውል")
        assertTrue(call is ActionPlan.DialIntent)
        call as ActionPlan.DialIntent
        assertEquals("Abebe", call.contactName)
        assertEquals("+251911234567", call.phoneNumber)

        val sms = DeterministicPlanner.parseOrNull("መልዕክት ለኤልሳ ላክ፡ ሰላም ነው")
        assertTrue(sms is ActionPlan.SmsDraftIntent)
        sms as ActionPlan.SmsDraftIntent
        assertEquals("Elsa", sms.contactName)
        assertEquals("ሰላም ነው", sms.body)

        val torchOff = DeterministicPlanner.parseOrNull("ፍላሽ አጥፋ")
        assertTrue(torchOff is ActionPlan.TorchToggle)
        assertFalse((torchOff as ActionPlan.TorchToggle).turnOn)

        val note = DeterministicPlanner.parseOrNull("ማስታወሻ ያዝ፡ ስብሰባ አለኝ")
        assertTrue(note is ActionPlan.SaveNote)
        assertEquals("ስብሰባ አለኝ", (note as ActionPlan.SaveNote).noteText)

        val telegram = DeterministicPlanner.parseOrNull("Open Telegram")
        assertTrue(telegram is ActionPlan.LaunchAppIntent)
        telegram as ActionPlan.LaunchAppIntent
        assertEquals("org.telegram.messenger", telegram.packageName)
        assertFalse(telegram.safetyGateTriggered)
    }

    @Test
    fun parseOrNull_flagsBankingAppsWithSafetyGate() {
        val telebirr = DeterministicPlanner.parseOrNull("ቴሌብር ክፈት")
        assertTrue(telebirr is ActionPlan.LaunchAppIntent)
        telebirr as ActionPlan.LaunchAppIntent
        assertEquals("cn.tydic.ethiopay", telebirr.packageName)
        assertTrue(telebirr.safetyGateTriggered)

        val cbe = DeterministicPlanner.parseOrNull("Open CBE bank app")
        assertTrue(cbe is ActionPlan.LaunchAppIntent)
        assertTrue((cbe as ActionPlan.LaunchAppIntent).safetyGateTriggered)
    }

    // ---- 2. Fail-Closed Banking, USSD & Secret Blocklist ----

    @Test
    fun safetyPolicy_blocksPackagesUssdAndSecretKeywords() {
        val prefs = UserPreferences(blockBankingAppsEnabled = true, alwaysAskEnabled = false)

        assertTrue(SafetyPolicy.isSensitivePackage("cn.tydic.ethiopay"))
        assertTrue(SafetyPolicy.isSensitivePackage("COM.COMBANKETH.MOBILEBANKING"))
        assertFalse(SafetyPolicy.isSensitivePackage("org.telegram.messenger"))

        assertTrue(SafetyPolicy.isSensitiveTranscript("*804#"))
        assertTrue(SafetyPolicy.isSensitiveTranscript("dial *123*45# now"))
        assertTrue(SafetyPolicy.isSensitiveTranscript("Enter my OTP code"))
        assertTrue(SafetyPolicy.isSensitiveTranscript("የይለፍ ቃል ንገረኝ"))
        assertFalse(SafetyPolicy.isSensitiveTranscript("Turn on flashlight"))

        val ussdPlan = DeterministicPlanner.parseOrNull("*804#")
        assertNotNull(ussdPlan)
        assertTrue(SafetyPolicy.requiresPhysicalConfirmation(ussdPlan!!, prefs))
        assertTrue(SafetyPolicy.isHardBlocked(ussdPlan, prefs))

        val telebirrPlan = DeterministicPlanner.parseOrNull("ቴሌብር ክፈት")!!
        assertFalse(SafetyPolicy.canProceedWithManualLaunch(telebirrPlan, prefs, userApprovedManualLaunch = false))
        assertTrue(SafetyPolicy.canProceedWithManualLaunch(telebirrPlan, prefs, userApprovedManualLaunch = true))
    }

    // ---- 3. Ethiopian Local Time <-> 24h Alarm Parsing ----

    @Test
    fun ethiopianTimeConverter_andExtractAlarmTime() {
        val dawn = EthiopianTimeConverter.ethiopianTo24Hour(12, 30, isEveningOrNight = false)
        assertEquals(6, dawn.hour24)
        assertEquals(30, dawn.minute)
        assertEquals("12:30 LT", dawn.ethiopianLabel)

        val morning = DeterministicPlanner.extractAlarmTime("ማንቂያ ሰዓት 3፡00 ጠዋት")
        assertEquals(9, morning.hour24)
        assertEquals(0, morning.minute)

        val evening = DeterministicPlanner.extractAlarmTime("ማንቂያ ሰዓት 1፡00 ማታ")
        assertEquals(19, evening.hour24)
        assertEquals(0, evening.minute)

        val pm = DeterministicPlanner.extractAlarmTime("Set alarm 9:15 pm")
        assertEquals(21, pm.hour24)
        assertEquals(15, pm.minute)

        val am = DeterministicPlanner.extractAlarmTime("Set alarm 7:00 am")
        assertEquals(7, am.hour24)
        assertEquals(0, am.minute)

        val roundTrip = EthiopianTimeConverter.standardToEthiopian(19, 30)
        assertEquals("1:30 LT", roundTrip.ethiopianLabel)
    }

    // ---- 4. ModelManifestValidator & SHA-256 Verification ----

    @Test
    fun manifestValidator_verifiesValidMissingSizeAndHashMismatch() {
        val missing = File(tempFolder.root, "does_not_exist.bin")
        assertTrue(ModelManifestValidator.validate(missing, 10L, "") is ManifestValidationResult.Missing)

        val sample = tempFolder.newFile("sample_model.bin")
        sample.writeText("negarit-offline-model")
        val realHash = ModelManifestValidator.computeSha256Hex(sample)!!
        assertEquals(64, realHash.length)

        val valid = ModelManifestValidator.validate(sample, sample.length(), realHash)
        assertTrue(valid is ManifestValidationResult.Valid)

        val unpinned = ModelManifestValidator.validate(sample, sample.length(), "")
        assertTrue(unpinned is ManifestValidationResult.UnpinnedValid)

        val sizeMismatch = ModelManifestValidator.validate(sample, sample.length() + 5L, realHash)
        assertTrue(sizeMismatch is ManifestValidationResult.SizeMismatch)

        val badHash = "0".repeat(64)
        val hashMismatch = ModelManifestValidator.validate(sample, sample.length(), badHash)
        assertTrue(hashMismatch is ManifestValidationResult.HashMismatch)
    }

    // ---- 5. HTTP Retry-After Header Parsing ----

    @Test
    fun parseRetryAfterSeconds_handlesValidAndInvalidHeaders() {
        assertEquals(120L, parseRetryAfterSeconds("120"))
        assertEquals(45L, parseRetryAfterSeconds("  45 "))
        assertEquals(86_400L, parseRetryAfterSeconds("999999"))
        assertNull(parseRetryAfterSeconds(null))
        assertNull(parseRetryAfterSeconds(""))
        assertNull(parseRetryAfterSeconds("0"))
        assertNull(parseRetryAfterSeconds("-5"))
        assertNull(parseRetryAfterSeconds("Wed, 21 Oct 2026 07:28:00 GMT"))
    }

    // ---- 6. Bounded PCM Ring Buffer ----

    @Test
    fun pcmRingBuffer_wrapsAroundWithoutGrowing() {
        val ring = PcmRingBuffer(capacitySamples = 4)
        ring.write(shortArrayOf(1, 2, 3), 3)
        assertArrayEquals(shortArrayOf(1, 2, 3), ring.snapshot())

        ring.write(shortArrayOf(4, 5, 6), 3)
        assertArrayEquals(shortArrayOf(3, 4, 5, 6), ring.snapshot())

        ring.clear()
        assertEquals(0, ring.snapshot().size)
    }

    // ---- 7. FeatureGateCalculator (All 6 Interrelated Gates) ----

    @Test
    fun featureGates_demoModeUsesSimulatedSttAndNeverPretendsNative() {
        val gate = FeatureGateCalculator.compute(
            preferences = UserPreferences(selectedLanguage = AppLanguage.AMHARIC),
            modelStates = emptyMap(),
            hasMicPermission = false,
            hasOverlayPermission = false,
            simulatedDemoMode = true,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.MISSING_VOICE_PACK,
            ttsStatusDetail = "No Amharic voice installed on device"
        )
        assertTrue(gate.isMicEnabled)
        assertEquals(SttSource.SIMULATED, gate.activeSttSource)
        assertNull(gate.micGateReason)
        assertEquals(MicGateAction.NONE, gate.micGateAction)
        assertFalse(gate.canStartOverlay)
        assertNotNull(gate.overlayGateReason)
        assertFalse(gate.isSlmReady)
        assertEquals("Locked — Download Gemma in Models", gate.slmGateBadge)
        assertEquals(TtsAvailabilityStatus.MISSING_VOICE_PACK, gate.ttsStatus)
    }

    @Test
    fun featureGates_liveModeGatesMissingMicAndModelsProperly() {
        val basePrefs = UserPreferences(selectedLanguage = AppLanguage.AMHARIC)

        // Missing RECORD_AUDIO permission hard-locks live mic
        val noMic = FeatureGateCalculator.compute(
            preferences = basePrefs,
            modelStates = emptyMap(),
            hasMicPermission = false,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertFalse(noMic.isMicEnabled)
        assertEquals(MicGateAction.GRANT_MIC_PERMISSION, noMic.micGateAction)
        assertTrue(noMic.canStartOverlay)

        // Mic granted, no native .so or model, System STT available -> explicit System STT badge + Go to Models CTA
        val systemFallback = FeatureGateCalculator.compute(
            preferences = basePrefs,
            modelStates = emptyMap(),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertTrue(systemFallback.isMicEnabled)
        assertTrue(systemFallback.isOfflineTinyAsrLocked)
        assertTrue(systemFallback.canUseSystemSttFallback)
        assertEquals(SttSource.SYSTEM_STT, systemFallback.activeSttSource)
        assertEquals(MicGateAction.GO_TO_MODELS, systemFallback.micGateAction)

        // Mic granted, no model, System STT unavailable -> hard-disabled mic with GO_TO_MODELS
        val hardLocked = FeatureGateCalculator.compute(
            preferences = basePrefs,
            modelStates = emptyMap(),
            hasMicPermission = true,
            hasOverlayPermission = false,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = false,
            ttsStatus = TtsAvailabilityStatus.DISABLED,
            ttsStatusDetail = "Disabled"
        )
        assertFalse(hardLocked.isMicEnabled)
        assertEquals(MicGateAction.GO_TO_MODELS, hardLocked.micGateAction)

        // Native ASR loaded + verified non-simulated model -> TinyASR ready
        val nativeReady = FeatureGateCalculator.compute(
            preferences = basePrefs,
            modelStates = mapOf(
                "amharic_tiny_asr_int4" to DownloadState.Ready(
                    localPath = "/data/files/models/amharic_tiny_asr_int4.bin",
                    sha256Short = "abcdef12",
                    sha256Verified = true,
                    isSimulated = false
                )
            ),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = true,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertTrue(nativeReady.isMicEnabled)
        assertFalse(nativeReady.isOfflineTinyAsrLocked)
        assertEquals(SttSource.NATIVE_TINY_ASR, nativeReady.activeSttSource)
        assertNull(nativeReady.micGateReason)
    }

    @Test
    fun featureGates_comingSoonLanguagesWarnAndGateLiveStt() {
        val oromoGate = FeatureGateCalculator.compute(
            preferences = UserPreferences(selectedLanguage = AppLanguage.AFAAN_OROMO),
            modelStates = emptyMap(),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = true,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.MISSING_VOICE_PACK,
            ttsStatusDetail = "Missing"
        )
        assertFalse(oromoGate.isMicEnabled)
        assertNotNull(oromoGate.languageWarning)
        assertTrue(oromoGate.languageWarning!!.contains("Afaan Oromo"))
        assertEquals(MicGateAction.GO_TO_MODELS, oromoGate.micGateAction)

        val tigrignaGate = FeatureGateCalculator.compute(
            preferences = UserPreferences(selectedLanguage = AppLanguage.TIGRIGNA),
            modelStates = emptyMap(),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.MISSING_VOICE_PACK,
            ttsStatusDetail = "Missing"
        )
        assertFalse(tigrignaGate.isMicEnabled)
        assertNotNull(tigrignaGate.languageWarning)
        assertTrue(tigrignaGate.languageWarning!!.contains("Tigrigna"))
    }

    @Test
    fun featureGates_slmUnlocksForGemma270mOr1bAndMirrorsBankingSafety() {
        val gemma270m = FeatureGateCalculator.compute(
            preferences = UserPreferences(blockBankingAppsEnabled = true),
            modelStates = mapOf(
                "gemma_3_270m_compact" to DownloadState.Ready(
                    localPath = "/data/files/models/gemma_3_270m_compact.task",
                    sha256Short = "11112222",
                    sha256Verified = true,
                    isSimulated = false
                )
            ),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertTrue(gemma270m.isSlmReady)
        assertEquals("Gemma 3 270M Compact", gemma270m.activeSlmName)
        assertEquals("Tier 2 Ready • Gemma 3 270M Compact", gemma270m.slmGateBadge)
        assertTrue(gemma270m.isBankingSafetyEnabled)

        val gemma1b = FeatureGateCalculator.compute(
            preferences = UserPreferences(blockBankingAppsEnabled = false),
            modelStates = mapOf(
                "gemma_3_1b_it_litert" to DownloadState.Ready(
                    localPath = "/data/files/models/gemma_3_1b_it_litert.task",
                    sha256Short = "33334444",
                    sha256Verified = true,
                    isSimulated = false
                )
            ),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertTrue(gemma1b.isSlmReady)
        assertEquals("Gemma 3 1B-IT", gemma1b.activeSlmName)
        assertFalse(gemma1b.isBankingSafetyEnabled)
    }
}
