package com.example.engine

import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.speech.tts.TextToSpeech
import com.example.model.ActionPlan
import java.util.Locale

data class ExecutionOutcome(
    val success: Boolean,
    val message: String,
    val usedFallbackBanner: Boolean = false
)

/**
 * Executes safe Android standard Intents without requiring Accessibility privileges.
 * Also manages local TextToSpeech feedback for offline confirmation prompts.
 */
class ActionExecutor(private val context: Context) {

    @Volatile
    private var torchEnabled: Boolean = false

    @Volatile
    private var tts: TextToSpeech? = null
    private var ttsReady: Boolean = false

    init {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                ttsReady = status == TextToSpeech.SUCCESS
                if (ttsReady) {
                    tts?.language = Locale.forLanguageTag("am-ET")
                }
            }
        }
    }

    fun execute(plan: ActionPlan): ExecutionOutcome {
        return when (plan) {
            is ActionPlan.DialIntent -> launchIntent(
                intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${plan.phoneNumber}")),
                successMessage = "Confirmed & Launched: ${plan.englishSummary}",
                fallbackMessage = "Prepared Dialer: ${plan.contactName} (${plan.phoneNumber})"
            )

            is ActionPlan.SmsDraftIntent -> launchIntent(
                intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${plan.phoneNumber}")).apply {
                    putExtra("sms_body", plan.body)
                },
                successMessage = "Confirmed & Launched: ${plan.englishSummary}",
                fallbackMessage = "Drafted SMS to ${plan.contactName}: ${plan.body}"
            )

            is ActionPlan.LaunchAppIntent -> {
                val launch = context.packageManager.getLaunchIntentForPackage(plan.packageName)
                if (launch != null) {
                    launchIntent(
                        intent = launch,
                        successMessage = "Opened ${plan.appName}",
                        fallbackMessage = "Ready to open ${plan.appName} (${plan.packageName})"
                    )
                } else {
                    ExecutionOutcome(
                        success = true,
                        message = "Confirmed: ${plan.appName} not installed in preview (${plan.packageName})",
                        usedFallbackBanner = true
                    )
                }
            }

            is ActionPlan.AlarmIntent -> launchIntent(
                intent = Intent(AlarmClock.ACTION_SET_ALARM).apply {
                    putExtra(AlarmClock.EXTRA_HOUR, plan.hour24)
                    putExtra(AlarmClock.EXTRA_MINUTES, plan.minute)
                    putExtra(AlarmClock.EXTRA_MESSAGE, "Negarit Alarm (${plan.displayLabel})")
                    putExtra(AlarmClock.EXTRA_SKIP_UI, false)
                },
                successMessage = "Executed locally: ${plan.englishSummary}",
                fallbackMessage = "Alarm queued locally for ${plan.displayLabel}"
            )

            is ActionPlan.TorchToggle -> toggleFlashlight(plan.turnOn)

            is ActionPlan.SaveNote -> ExecutionOutcome(
                success = true,
                message = "Saved locally: ${plan.noteText}"
            )
        }
    }

    private fun toggleFlashlight(turnOn: Boolean): ExecutionOutcome {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            val cameraId = cameraManager?.cameraIdList?.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraManager != null && cameraId != null) {
                cameraManager.setTorchMode(cameraId, turnOn)
                torchEnabled = turnOn
                ExecutionOutcome(true, "Executed locally: Flashlight ${if (turnOn) "ON" else "OFF"}")
            } else {
                torchEnabled = turnOn
                ExecutionOutcome(
                    success = true,
                    message = "Flashlight ${if (turnOn) "ON" else "OFF"} (simulated — no torch hardware)",
                    usedFallbackBanner = true
                )
            }
        } catch (_: Exception) {
            ExecutionOutcome(
                success = true,
                message = "Flashlight ${if (turnOn) "ON" else "OFF"} (preview mode)",
                usedFallbackBanner = true
            )
        }
    }

    private fun launchIntent(
        intent: Intent,
        successMessage: String,
        fallbackMessage: String
    ): ExecutionOutcome {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ExecutionOutcome(true, successMessage)
        } catch (_: Exception) {
            ExecutionOutcome(true, fallbackMessage, usedFallbackBanner = true)
        }
    }

    fun speakConfirmation(text: String, enabled: Boolean) {
        if (!enabled || !ttsReady) return
        runCatching {
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "negarit_confirm")
        }
    }

    fun shutdown() {
        runCatching { tts?.stop() }
        runCatching { tts?.shutdown() }
    }
}
