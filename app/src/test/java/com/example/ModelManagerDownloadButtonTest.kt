package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.engine.NegaritModelCatalog
import com.example.model.DownloadState
import com.example.model.FeatureGateState
import com.example.ui.ModelManagerUiState
import com.example.ui.screens.ModelManagerScreen
import com.example.ui.theme.NegaritTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelManagerDownloadButtonTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun unconfiguredModelCards_showDownloadAndSetUrlButtons_andOpenDemoOption() {
        var demoModeEnabled = false
        composeRule.setContent {
            NegaritTheme {
                ModelManagerScreen(
                    uiState = ModelManagerUiState(
                        catalog = NegaritModelCatalog.entries,
                        states = mapOf(
                            "amharic_tiny_asr_int4" to DownloadState.Idle,
                            "gemma_3_270m_compact" to DownloadState.Idle,
                            "gemma_3_1b_it_litert" to DownloadState.Idle
                        ),
                        customUrls = emptyMap(),
                        simulatedDemoMode = false
                    ),
                    featureGates = FeatureGateState(),
                    wifiOnly = true,
                    onToggleWifiOnly = {},
                    onToggleSimulatedDemo = { demoModeEnabled = it },
                    onRunAsrTest = {},
                    onTestSlm = {},
                    onToggleModelDownload = {},
                    onCancelModelDownload = {},
                    onKeepExistingModel = {},
                    onUpdateModelToLatest = {},
                    onDeleteModel = {},
                    onReverifyModel = {},
                    onSaveCustomUrl = { _, _ -> },
                    onDismissFeedback = {},
                    onPlaygroundInputChange = {},
                    onApplyPlaygroundSample = {},
                    onRunPlayground = {}
                )
            }
        }

        composeRule.onNodeWithTag("btn_slm_download").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_url_gemma_3_270m_compact").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_download_gemma_3_1b_it_litert").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_url_gemma_3_1b_it_litert").performScrollTo().assertIsDisplayed()

        // Tapping Download on Gemma 3 270M opens the HTTPS endpoint dialog with Use Demo fallback
        composeRule.onNodeWithTag("btn_slm_download").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("input_custom_model_url").assertIsDisplayed()
        composeRule.onNodeWithTag("btn_dialog_use_demo").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertTrue(demoModeEnabled)
    }

    @Test
    fun configuredOrDemoModelCards_showDownloadButton() {
        composeRule.setContent {
            NegaritTheme {
                ModelManagerScreen(
                    uiState = ModelManagerUiState(
                        catalog = NegaritModelCatalog.entries,
                        states = mapOf(
                            "gemma_3_270m_compact" to DownloadState.Idle
                        ),
                        simulatedDemoMode = true
                    ),
                    featureGates = FeatureGateState(),
                    wifiOnly = true,
                    onToggleWifiOnly = {},
                    onToggleSimulatedDemo = {},
                    onRunAsrTest = {},
                    onTestSlm = {},
                    onToggleModelDownload = {},
                    onCancelModelDownload = {},
                    onKeepExistingModel = {},
                    onUpdateModelToLatest = {},
                    onDeleteModel = {},
                    onReverifyModel = {},
                    onSaveCustomUrl = { _, _ -> },
                    onDismissFeedback = {},
                    onPlaygroundInputChange = {},
                    onApplyPlaygroundSample = {},
                    onRunPlayground = {}
                )
            }
        }

        composeRule.onNodeWithTag("btn_asr_download").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_slm_download").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_download_gemma_3_1b_it_litert").performScrollTo().assertIsDisplayed()
        val downloadButtons = composeRule.onAllNodes(
            androidx.compose.ui.test.hasText("Download")
        ).fetchSemanticsNodes()
        assertTrue("Expected at least 3 Download buttons, found ${downloadButtons.size}", downloadButtons.size >= 3)
    }
}
