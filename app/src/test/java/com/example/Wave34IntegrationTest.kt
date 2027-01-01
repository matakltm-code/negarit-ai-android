package com.example

import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import com.example.engine.ContactFuzzyMatcher
import com.example.engine.LiteRtPlanSchemaValidator
import com.example.engine.ManifestValidationResult
import com.example.engine.ModelManifestValidator
import com.example.engine.NegaritModelCatalog
import com.example.engine.PcmAudioRecorder
import com.example.engine.SignatureCheckResult
import com.example.engine.VadEnergyGate
import com.example.model.ActionPlan
import com.example.model.FeatureGateState
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind
import com.example.ui.PendingConfirmationState
import com.example.ui.VoiceHubUiState
import com.example.ui.components.StatusPill
import com.example.ui.screens.QuickIntentGrid
import com.example.ui.screens.SafetyConfirmationCard
import com.example.ui.screens.VoiceOrbSection
import com.example.ui.theme.NegaritTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.KeyPairGenerator
import java.security.Signature
import java.util.Base64

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Wave34IntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun pcmRmsDb_andVadEnergyGate_respectThresholdHangoverAndReset() {
        val silence = ShortArray(1600) { 0 }
        val loud = ShortArray(1600) { 16_000 }

        val silenceDb = PcmAudioRecorder.computeRmsDb(silence)
        val loudDb = PcmAudioRecorder.computeRmsDb(loud)
        assertTrue("Silence should be near noise floor, was $silenceDb", silenceDb <= -59f)
        assertTrue("Loud frame should exceed -10 dB, was $loudDb", loudDb > -10f)

        val gate = VadEnergyGate(thresholdDb = -32, hangoverMs = 300L)
        assertFalse(gate.shouldPass(silenceDb, timestampMs = 1_000L))
        assertTrue(gate.shouldPass(-20f, timestampMs = 1_100L))
        // Within hangover window
        assertTrue(gate.shouldPass(-55f, timestampMs = 1_350L))
        // Past hangover window
        assertFalse(gate.shouldPass(-55f, timestampMs = 1_450L))

        // Reset clears hangover immediately
        assertTrue(gate.shouldPass(-18f, timestampMs = 2_000L))
        gate.reset()
        assertFalse(gate.shouldPass(-55f, timestampMs = 2_050L))
    }

    @Test
    fun modelManifestValidator_verifiesEd25519SignatureAndRejectsTampering() {
        val modelFile = tempFolder.newFile("tinyasr.bin").apply {
            writeBytes("negarit-amharic-asr-payload-v1".toByteArray())
        }
        val expectedSha = ModelManifestValidator.computeSha256Hex(modelFile)!!

        val keyPair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair()
        val signer = Signature.getInstance("Ed25519").apply {
            initSign(keyPair.private)
            update(modelFile.readBytes())
        }
        val signatureB64 = Base64.getEncoder().encodeToString(signer.sign())
        val pubKeyB64 = Base64.getEncoder().encodeToString(keyPair.public.encoded)

        val sigOk = ModelManifestValidator.verifyEd25519Signature(modelFile, signatureB64, pubKeyB64)
        assertTrue(sigOk is SignatureCheckResult.Verified)

        val validResult = ModelManifestValidator.validate(
            file = modelFile,
            expectedSizeBytes = modelFile.length(),
            expectedSha256Hex = expectedSha,
            requirePinnedHash = true,
            ed25519SignatureBase64 = signatureB64,
            ed25519PublicKeyBase64 = pubKeyB64
        )
        assertTrue(validResult is ManifestValidationResult.Valid)
        assertTrue((validResult as ManifestValidationResult.Valid).ed25519Verified)

        // Tamper 1 byte -> hash matches new file, Ed25519 signature MUST fail closed
        modelFile.writeBytes("negarit-amharic-asr-payload-v2".toByteArray())
        val tamperedSha = ModelManifestValidator.computeSha256Hex(modelFile)!!
        val tamperedResult = ModelManifestValidator.validate(
            file = modelFile,
            expectedSizeBytes = modelFile.length(),
            expectedSha256Hex = tamperedSha,
            requirePinnedHash = true,
            ed25519SignatureBase64 = signatureB64,
            ed25519PublicKeyBase64 = pubKeyB64
        )
        assertTrue(tamperedResult is ManifestValidationResult.SignatureMismatch)
    }

    @Test
    fun modelCatalog_resolveDownloadUrl_enforcesHttpsOverrides() {
        val placeholderEntry = ModelCatalogEntry(
            id = "test_asr",
            displayName = "Test ASR",
            subtitle = "INT4",
            languageLabel = "am",
            kind = ModelKind.ASR,
            formatTag = "INT4",
            sizeBytes = 1024L,
            downloadUrl = "https://models.negarit.local/asr/amharic.bin",
            sha256Hex = "",
            isAvailable = true,
            isComingSoon = false
        )

        val resolved = NegaritModelCatalog.resolveDownloadUrl(
            entry = placeholderEntry,
            baseUrlOverride = "https://cdn.example.org/negarit/"
        )
        assertEquals("https://cdn.example.org/negarit/asr/amharic.bin", resolved)

        val rejectedHttp = NegaritModelCatalog.resolveDownloadUrl(
            entry = placeholderEntry,
            baseUrlOverride = "http://insecure.example.org/negarit"
        )
        assertEquals(placeholderEntry.downloadUrl, rejectedHttp)

        assertTrue(NegaritModelCatalog.hasConfiguredLiveBaseUrl("https://cdn.example.org"))
        assertFalse(NegaritModelCatalog.hasConfiguredLiveBaseUrl("https://models.negarit.local"))
        assertFalse(NegaritModelCatalog.hasConfiguredLiveBaseUrl("http://cdn.example.org"))

        assertTrue(NegaritModelCatalog.isPlaceholderUrl(""))
        assertTrue(NegaritModelCatalog.isPlaceholderUrl("https://models.negarit.local/asr/am.bin"))
        assertTrue(NegaritModelCatalog.isPlaceholderUrl("https://foo.local/model.task"))
        assertTrue(NegaritModelCatalog.isPlaceholderUrl("https://localhost/model.task"))
        assertFalse(NegaritModelCatalog.isPlaceholderUrl("https://cdn.example.org/model.task"))

        assertFalse(NegaritModelCatalog.hasUsableDownloadUrl(placeholderEntry, baseUrlOverride = ""))
        assertTrue(NegaritModelCatalog.hasUsableDownloadUrl(placeholderEntry, overrideUrl = "https://cdn.example.org/am.bin", baseUrlOverride = ""))
        assertFalse(NegaritModelCatalog.hasUsableDownloadUrl(placeholderEntry, overrideUrl = "http://cdn.example.org/am.bin", baseUrlOverride = ""))

        assertEquals(null, NegaritModelCatalog.validateCustomHttpsUrl(""))
        assertEquals(null, NegaritModelCatalog.validateCustomHttpsUrl("https://cdn.example.org/models/gemma.task"))
        assertTrue(NegaritModelCatalog.validateCustomHttpsUrl("http://cdn.example.org/gemma.task")!!.contains("https://"))
        assertTrue(NegaritModelCatalog.validateCustomHttpsUrl("https://models.negarit.local/gemma.task")!!.contains(".local"))

        assertTrue(NegaritModelCatalog.isStalePlaceholderError("Unable to resolve host \"models.negarit.local\""))
        assertFalse(NegaritModelCatalog.isStalePlaceholderError("Connection timed out"))
    }

    @Test
    fun liteRtPlanSchemaValidator_validatesStrictSchemaAndFailsClosed() {
        val fencedAlarm = """
            ```json
            {"intent":"SET_ALARM","hour":6,"minute":30}
            ```
        """.trimIndent()
        val alarm = LiteRtPlanSchemaValidator.parseAndValidate(fencedAlarm, "ማንቂያ 6:30")
        assertTrue(alarm is ActionPlan.AlarmIntent)
        alarm as ActionPlan.AlarmIntent
        assertEquals(6, alarm.hour24)
        assertEquals(30, alarm.minute)

        // Banking app must always trigger safetyGate even if model emits false
        val bankJson = """{"intent":"LAUNCH_APP","package":"cn.tydic.ethiopay","appName":"Telebirr","safetyGate":false}"""
        val bankPlan = LiteRtPlanSchemaValidator.parseAndValidate(bankJson, "open telebirr")
        assertTrue(bankPlan is ActionPlan.LaunchAppIntent)
        assertTrue((bankPlan as ActionPlan.LaunchAppIntent).safetyGateTriggered)

        // Reject USSD dial number, unknown intent, malformed JSON, out-of-range hour
        assertNull(LiteRtPlanSchemaValidator.parseAndValidate("""{"intent":"DIAL_CONTACT","target":"Bank","number":"*804#"}""", "dial"))
        assertNull(LiteRtPlanSchemaValidator.parseAndValidate("""{"intent":"RUN_SHELL","cmd":"rm -rf"}""", "shell"))
        assertNull(LiteRtPlanSchemaValidator.parseAndValidate("""{"intent":"SET_ALARM","hour":29,"minute":10}""", "alarm"))
        assertNull(LiteRtPlanSchemaValidator.parseAndValidate("not json at all", "hello"))
    }

    @Test
    fun contactFuzzyMatcher_extractsQueriesHandlesHomophonesAndRanksDisambiguation() {
        assertEquals("አበበ", ContactFuzzyMatcher.extractTargetQuery("ለአበበ ደውል"))
        assertEquals("dawit", ContactFuzzyMatcher.extractTargetQuery("Please call Dawit now"))

        val contacts = listOf(
            "Abebe Bekele" to "+251911111111",
            "Abebe Kebede" to "+251922222222",
            "ዳዊት ተስፋዬ" to "+251933333333",
            "Bad USSD" to "*804#"
        )

        // Homophone ዐበበ -> folded to አበበ -> phonetic alias abebe -> returns both Abebe matches, skips USSD
        val matches = ContactFuzzyMatcher.rankMatches("ዐበበ", contacts)
        assertEquals(2, matches.size)
        assertTrue(matches.all { it.displayName.startsWith("Abebe") })

        val dawitMatches = ContactFuzzyMatcher.rankMatches("dawit", contacts)
        assertEquals(1, dawitMatches.size)
        assertEquals("ዳዊት ተስፋዬ", dawitMatches.first().displayName)
    }

    @Test
    fun geezTypography_rendersAtFontScale150_withTalkBackLiveRegions() {
        val pendingConfirm = PendingConfirmationState(
            plan = ActionPlan.AlarmIntent(
                transcript = "ማንቂያ ሰዓት 12፡30 አድርግ",
                hour24 = 6,
                minute = 30,
                displayLabel = "6:30 AM (12:30 LT)"
            ),
            totalSeconds = 5f,
            remainingSeconds = 4f,
            isHardBlockedByPolicy = false
        )

        composeRule.setContent {
            val currentDensity = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(currentDensity.density, fontScale = 1.5f)) {
                NegaritTheme {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.verticalScroll(rememberScrollState())
                    ) {
                        StatusPill(
                            text = "አማርኛ • የተረጋገጠ",
                            containerColor = androidx.compose.material3.MaterialTheme.colorScheme.primaryContainer,
                            contentColor = androidx.compose.material3.MaterialTheme.colorScheme.onPrimaryContainer,
                            borderColor = androidx.compose.material3.MaterialTheme.colorScheme.primary
                        )
                        SafetyConfirmationCard(
                            state = pendingConfirm,
                            onConfirm = {},
                            onManualLaunch = {},
                            onCancel = {}
                        )
                        VoiceOrbSection(
                            uiState = VoiceHubUiState(
                                isListening = true,
                                transcriptText = "ለአበበ ደውል",
                                extractedIntentText = "Intent: DIAL_CONTACT"
                            ),
                            featureGates = FeatureGateState(
                                isMicEnabled = true,
                                micGateReason = null
                            ),
                            isVoiceServiceRunning = false,
                            audioDb = -18f,
                            isVadOpen = true,
                            vadThresholdDb = -32,
                            onMicOrbClick = {},
                            onKillPipeline = {},
                            onGrantMicPermission = {},
                            onNavigateToModels = {}
                        )
                        QuickIntentGrid(onQuickIntent = {})
                    }
                }
            }
        }

        composeRule.onNodeWithText("አማርኛ • የተረጋገጠ").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_confirm_ok").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_confirm_cancel").assertIsDisplayed()
        composeRule.onNodeWithTag("label_live_audio_db").assertExists()

        // Verify TalkBack assertive live region on SafetyConfirmationCard
        val confirmLiveRegions = composeRule
            .onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(
                SemanticsProperties.LiveRegion,
                LiveRegionMode.Assertive
            ))
            .fetchSemanticsNodes()
        assertNotNull(confirmLiveRegions)
        assertTrue("Expected assertive live region on SafetyConfirmationCard", confirmLiveRegions.isNotEmpty())

        // Verify TalkBack polite live region on transcript card
        val politeLiveRegions = composeRule
            .onAllNodes(androidx.compose.ui.test.SemanticsMatcher.expectValue(
                SemanticsProperties.LiveRegion,
                LiveRegionMode.Polite
            ))
            .fetchSemanticsNodes()
        assertTrue("Expected polite live region on VoiceOrbSection transcript card", politeLiveRegions.isNotEmpty())
    }
}
