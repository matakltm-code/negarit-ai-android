package com.example

import androidx.test.core.app.ApplicationProvider
import com.example.engine.SttSource
import com.example.engine.TtsAvailabilityStatus
import com.example.model.ActionPlan
import com.example.model.AppLanguage
import com.example.model.CommandStatus
import com.example.model.DownloadState
import com.example.model.FeatureGateCalculator
import com.example.model.FeatureGateState
import com.example.model.UserPreferences
import com.example.model.VoicePipelineState
import com.example.ui.ModelManagerViewModel
import com.example.ui.VoiceHubViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NegaritViewModelTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var app: NegaritApplication

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun featureGateTransitions_systemSttVsSimulatedAndTier2SlmLock() {
        val prefs = UserPreferences(selectedLanguage = AppLanguage.AMHARIC)

        val demoGate = FeatureGateCalculator.compute(
            preferences = prefs,
            modelStates = emptyMap(),
            hasMicPermission = false,
            hasOverlayPermission = false,
            simulatedDemoMode = true,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.MISSING_VOICE_PACK,
            ttsStatusDetail = "Missing"
        )
        assertEquals(SttSource.SIMULATED, demoGate.activeSttSource)
        assertFalse(demoGate.isSlmReady)

        val liveSystemSttGate = FeatureGateCalculator.compute(
            preferences = prefs,
            modelStates = emptyMap(),
            hasMicPermission = true,
            hasOverlayPermission = true,
            simulatedDemoMode = false,
            isNativeAsrLoaded = false,
            isSystemSttAvailable = true,
            ttsStatus = TtsAvailabilityStatus.READY,
            ttsStatusDetail = "Ready"
        )
        assertEquals(SttSource.SYSTEM_STT, liveSystemSttGate.activeSttSource)
        assertTrue(liveSystemSttGate.isMicEnabled)
        assertFalse(liveSystemSttGate.isSlmReady)

        val unlockedSlmGate = FeatureGateCalculator.compute(
            preferences = prefs,
            modelStates = mapOf(
                "gemma_3_270m_compact" to DownloadState.Ready(
                    localPath = "/files/negarit_models/gemma_3_270m_compact/model.bin",
                    sha256Short = "deadbeef1234",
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
        assertTrue(unlockedSlmGate.isSlmReady)
        assertEquals("Gemma 3 270M Compact", unlockedSlmGate.activeSlmName)
    }

    @Test
    fun voiceHubViewModel_confirmationCountdownAutoAbortsAfter5Seconds() = runTest(testDispatcher) {
        val logged = mutableListOf<Triple<ActionPlan, CommandStatus, String>>()
        val vm = VoiceHubViewModel(
            container = app.container,
            preferencesProvider = { UserPreferences(alwaysAskEnabled = true, voiceConfirmationEnabled = false) },
            featureGatesProvider = { FeatureGateState(isMicEnabled = true, activeSttSource = SttSource.SIMULATED) },
            onRefreshPermissions = {},
            onLogCommand = { plan, status, source, _ -> logged.add(Triple(plan, status, source)) },
            onSaveOfflineNote = {},
            onEmitSnackbar = {},
            externalScope = backgroundScope
        )

        vm.triggerQuickIntent("ለአበበ ደውል")
        runCurrent()

        assertNotNull(vm.voiceState.value.confirmation)
        assertEquals(VoicePipelineState.AwaitingConfirm, vm.voiceState.value.pipelineState)

        // Advance past the 5-second countdown
        advanceTimeBy(5_500L)
        runCurrent()

        assertNull(vm.voiceState.value.confirmation)
        assertEquals(VoicePipelineState.Idle, vm.voiceState.value.pipelineState)
        assertTrue(vm.voiceState.value.executionBanner?.contains("Timed out") == true)
        assertEquals(1, logged.size)
        assertEquals(CommandStatus.ABORTED, logged[0].second)
        vm.release()
    }

    @Test
    fun voiceHubViewModel_bankingActionAutoBlocksOnTimeoutAndRejectsConfirm() = runTest(testDispatcher) {
        val logged = mutableListOf<Pair<CommandStatus, String>>()
        val vm = VoiceHubViewModel(
            container = app.container,
            preferencesProvider = {
                UserPreferences(
                    blockBankingAppsEnabled = true,
                    alwaysAskEnabled = false,
                    voiceConfirmationEnabled = false
                )
            },
            featureGatesProvider = { FeatureGateState(isMicEnabled = true, activeSttSource = SttSource.SIMULATED) },
            onRefreshPermissions = {},
            onLogCommand = { _, status, source, _ -> logged.add(status to source) },
            onSaveOfflineNote = {},
            onEmitSnackbar = {},
            externalScope = backgroundScope
        )

        vm.triggerQuickIntent("ቴሌብር ክፈት")
        runCurrent()
        assertTrue(vm.voiceState.value.confirmation!!.isHardBlockedByPolicy)

        // Attempting confirm without manual override must fail closed
        vm.confirmPendingAction(allowManualLaunch = false)
        runCurrent()
        assertEquals(CommandStatus.BLOCKED, logged.last().first)
        assertEquals("SAFETY_GATE", logged.last().second)

        // Trigger again and let timeout auto-block
        vm.triggerQuickIntent("ቴሌብር ክፈት")
        runCurrent()
        advanceTimeBy(5_500L)
        runCurrent()
        assertEquals(CommandStatus.BLOCKED, logged.last().first)
        assertEquals("SAFETY_GATE", logged.last().second)
        vm.release()
    }

    @Test
    fun voiceHubViewModel_tier2SlmLockedReportsFallbackMessage() = runTest(testDispatcher) {
        val snackbars = mutableListOf<String>()
        val vm = VoiceHubViewModel(
            container = app.container,
            preferencesProvider = { UserPreferences(voiceConfirmationEnabled = false) },
            featureGatesProvider = {
                FeatureGateState(
                    isMicEnabled = true,
                    activeSttSource = SttSource.SYSTEM_STT,
                    isSlmReady = false
                )
            },
            onRefreshPermissions = {},
            onLogCommand = { _, _, _, _ -> },
            onSaveOfflineNote = {},
            onEmitSnackbar = { snackbars.add(it) },
            externalScope = backgroundScope
        )

        vm.triggerQuickIntent("ነገ የአየር ሁኔታ ምን ይመስላል")
        runCurrent()

        assertEquals("Tier 2 • Locked", vm.voiceState.value.tierLatencyTag)
        assertTrue(vm.voiceState.value.executionBanner?.contains("Tier 2 SLM Locked") == true)
        assertTrue(snackbars.any { it.contains("Tier 2 SLM Locked") })
        vm.release()
    }

    @Test
    fun modelManagerViewModel_playgroundLockedAndCancelCleansUpPartFile() = runTest(testDispatcher) {
        val modelVm = ModelManagerViewModel(
            container = app.container,
            preferencesProvider = { UserPreferences() },
            featureGatesProvider = { FeatureGateState(isSlmReady = false) },
            onEmitSnackbar = {},
            externalScope = backgroundScope
        )
        runCurrent()

        modelVm.applyPlaygroundSample("ነገ የአየር ሁኔታ ምን ይመስላል")
        runCurrent()
        val stateAfter = modelVm.modelState.value
        assertTrue(
            "Expected LOCKED in playgroundOutputJson (input='${stateAfter.playgroundInput}'), got: ${stateAfter.playgroundOutputJson}",
            stateAfter.playgroundOutputJson.contains("\"LOCKED\"")
        )

        // Seed a .part file and cancel download -> deletes .part and resets state to Idle
        val partFile = app.container.downloader.partFile("gemma_3_270m_compact")
        partFile.parentFile!!.mkdirs()
        partFile.writeBytes(ByteArray(256) { 5 })
        assertTrue(partFile.exists())

        modelVm.cancelModelDownload("gemma_3_270m_compact")
        runCurrent()

        assertFalse("Expected .part file deleted", partFile.exists())
        // Wait for DataStore IO (removeModelRecord) to resume back onto testDispatcher
        val deadline = System.currentTimeMillis() + 5_000L
        while (modelVm.modelState.value.states["gemma_3_270m_compact"] != DownloadState.Idle &&
            System.currentTimeMillis() < deadline
        ) {
            Thread.sleep(20)
            runCurrent()
        }
        assertEquals(DownloadState.Idle, modelVm.modelState.value.states["gemma_3_270m_compact"])
        modelVm.release()
    }
}
