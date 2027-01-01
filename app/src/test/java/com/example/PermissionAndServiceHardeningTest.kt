package com.example

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import com.example.engine.TtsAvailabilityStatus
import com.example.engine.TtsFeedbackManager
import com.example.model.AccessibilityMode
import com.example.model.AppLanguage
import com.example.service.NegaritOverlayService
import com.example.service.NegaritVoiceService
import com.example.ui.PermissionSettingsHelper
import com.example.ui.findActivity
import com.example.ui.screens.OnboardingScreen
import com.example.ui.theme.NegaritTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PermissionAndServiceHardeningTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun negaritVoiceService_handlesMissingMicAndActionStopWithoutCrashing() {
        val app = ApplicationProvider.getApplicationContext<NegaritApplication>()
        assertFalse(NegaritVoiceService.start(app))
        NegaritVoiceService.stop(app)
        assertFalse(NegaritVoiceService.isRunning.value)

        val controller = Robolectric.buildService(NegaritVoiceService::class.java).create()
        controller.withIntent(Intent(app, NegaritVoiceService::class.java)).startCommand(0, 1)
        assertFalse(NegaritVoiceService.isRunning.value)

        controller.withIntent(
            Intent(app, NegaritVoiceService::class.java).setAction(NegaritVoiceService.ACTION_STOP)
        ).startCommand(0, 2)
        assertFalse(NegaritVoiceService.isRunning.value)
        controller.destroy()

        assertFalse(NegaritOverlayService.canDrawOverlays(app))
        assertFalse(NegaritOverlayService.start(app))
        NegaritOverlayService.stop(app)
        assertFalse(NegaritOverlayService.isRunning.value)
    }

    @Test
    fun permissionSettingsHelper_fallsBackAcrossCandidatesAndReportsFailureWithoutThrowing() {
        val app = ApplicationProvider.getApplicationContext<NegaritApplication>()
        val candidates = PermissionSettingsHelper.overlaySettingsCandidates(app)
        assertEquals(3, candidates.size)
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, candidates[0].action)
        assertTrue(candidates[0].dataString?.contains(app.packageName) == true)
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, candidates[1].action)
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, candidates[2].action)

        // Falls back to second candidate when first throws ActivityNotFoundException
        var attempts = 0
        val recovered = PermissionSettingsHelper.launchFirstWorking(
            context = app,
            candidates = candidates
        ) {
            attempts++
            if (attempts == 1) throw ActivityNotFoundException("No package-scoped overlay screen")
        }
        assertTrue(recovered)
        assertEquals(2, attempts)

        // When ActivityResultLauncher throws on every candidate, openOverlaySettings reports error cleanly
        val launchedIntents = mutableListOf<Intent>()
        val throwingLauncher = object : ActivityResultLauncher<Intent>() {
            override val contract: ActivityResultContract<Intent, *>
                get() = ActivityResultContracts.StartActivityForResult()

            override fun launch(input: Intent, options: ActivityOptionsCompat?) {
                launchedIntents.add(input)
                throw ActivityNotFoundException("No Settings activity")
            }

            override fun unregister() = Unit
        }
        var overlayError: String? = null
        val opened = PermissionSettingsHelper.openOverlaySettings(
            context = app,
            launcher = throwingLauncher,
            onError = { overlayError = it }
        )
        assertFalse(opened)
        assertEquals(3, launchedIntents.size)
        assertNotNull(overlayError)
        assertTrue(overlayError!!.contains("Display over other apps"))

        val openAppFailed = PermissionSettingsHelper.launchFirstWorking(
            context = app,
            candidates = PermissionSettingsHelper.appInfoSettingsCandidates(app)
        ) {
            throw SecurityException("Blocked")
        }
        assertFalse(openAppFailed)
        assertFalse(PermissionSettingsHelper.canDrawOverlaysSafe(app))
    }

    @Test
    fun ttsFeedbackManager_releaseAndReinitializeCycleIsSafe() {
        val app = ApplicationProvider.getApplicationContext<NegaritApplication>()
        val ttsManager = TtsFeedbackManager(app)
        ttsManager.refreshState(AppLanguage.AMHARIC, enabled = true)
        ttsManager.releaseIfIdle()
        ttsManager.ensureInitialized()
        ttsManager.refreshState(AppLanguage.ENGLISH, enabled = false)
        assertEquals(TtsAvailabilityStatus.DISABLED, ttsManager.status.value)
        ttsManager.releaseIfIdle()
        ttsManager.shutdown()
    }

    @Test
    fun onboardingScreen_overlayClickDoesNotCrashAndNeverFakesGranted() {
        composeRule.setContent {
            NegaritTheme {
                OnboardingScreen(
                    accessibilityMode = AccessibilityMode.STANDARD_INTENTS,
                    onSelectAccessibilityMode = {},
                    onGetStarted = {}
                )
            }
        }

        // Mic not granted -> Get Started must stay disabled
        composeRule.onNodeWithTag("btn_get_started").performScrollTo().assertIsNotEnabled()
        composeRule.onNodeWithText("Not Granted").performScrollTo().assertIsDisplayed()

        // Tapping overlay permission must never crash or falsely flip badge to Granted,
        // and should surface Settings guidance + Open App Info fallback button.
        composeRule.onNodeWithTag("btn_overlay_perm").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Not Granted").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("onboarding_permission_feedback").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_feedback_open_app_info").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("btn_get_started").performScrollTo().assertIsNotEnabled()
    }

    @Test
    fun contextWrapper_findActivityUnwrapsNestedContextAndGuardsFirstOpenPrompt() {
        val app = ApplicationProvider.getApplicationContext<NegaritApplication>()
        assertNull(app.findActivity())

        val activityController = Robolectric.buildActivity(MainActivity::class.java).create()
        val activity = activityController.get()
        val nested = ContextWrapper(ContextWrapper(activity))
        assertSame(activity, nested.findActivity())

        // Never treat permission as permanently denied before user has been prompted once
        assertFalse(
            PermissionSettingsHelper.isPermanentlyDenied(
                context = nested,
                permission = Manifest.permission.RECORD_AUDIO,
                hasPrompted = false
            )
        )
        activityController.destroy()
    }

    @Test
    fun permissionSettingsHelper_appendsMiuiEditorFallbackOnlyWhenResolved() {
        val app = ApplicationProvider.getApplicationContext<NegaritApplication>()
        val shadowPm = shadowOf(app.packageManager)
        val miuiComponent = ComponentName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
        shadowPm.addActivityIfNotPresent(miuiComponent)
        shadowPm.addIntentFilterForActivity(
            miuiComponent,
            IntentFilter("miui.intent.action.APP_PERM_EDITOR").apply {
                addCategory(Intent.CATEGORY_DEFAULT)
            }
        )

        val candidates = PermissionSettingsHelper.overlaySettingsCandidates(app)
        assertEquals(4, candidates.size)
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, candidates[0].action)
        assertEquals(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, candidates[1].action)
        assertEquals("miui.intent.action.APP_PERM_EDITOR", candidates[2].action)
        assertEquals(app.packageName, candidates[2].getStringExtra("extra_pkgname"))
        assertEquals(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, candidates[3].action)
    }
}
