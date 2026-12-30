package com.example.engine

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.provider.AlarmClock
import android.speech.tts.TextToSpeech
import androidx.core.content.ContextCompat
import com.example.model.ActionPlan
import com.example.model.UserPreferences
import java.util.Locale

data class ExecutionOutcome(
    val success: Boolean,
    val message: String,
    val isError: Boolean = false,
    val usedFallbackBanner: Boolean = false,
    val actionTag: String = "INTENT"
)

/**
 * Executes safe Android standard Intents without requiring Accessibility privileges.
 * - Uses Intent.ACTION_DIAL by default; ACTION_CALL only when explicitly enabled AND CALL_PHONE granted.
 * - Handles ActivityNotFoundException & CameraAccessException with bilingual Amharic/English feedback.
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

    fun hasCallPhonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CALL_PHONE
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun execute(
        plan: ActionPlan,
        preferences: UserPreferences = UserPreferences()
    ): ExecutionOutcome {
        return when (plan) {
            is ActionPlan.DialIntent -> executeDial(plan, preferences)

            is ActionPlan.SmsDraftIntent -> launchIntent(
                intent = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${Uri.encode(plan.phoneNumber)}")).apply {
                    putExtra("sms_body", plan.body)
                },
                successMessage = "መልዕክት ተከፍቷል / Opened SMS draft to ${plan.contactName}",
                notFoundMessage = "የSMS መተግበሪያ አልተገኘም / No SMS app installed for ${plan.phoneNumber}",
                actionTag = "ACTION_SENDTO"
            )

            is ActionPlan.LaunchAppIntent -> {
                val launch = context.packageManager.getLaunchIntentForPackage(plan.packageName)
                if (launch != null) {
                    launchIntent(
                        intent = launch,
                        successMessage = "ተከፍቷል / Opened ${plan.appName}",
                        notFoundMessage = "${plan.appName} ማስጀመር አልተቻለም / Unable to launch ${plan.packageName}",
                        actionTag = "LAUNCH_APP"
                    )
                } else {
                    ExecutionOutcome(
                        success = false,
                        isError = true,
                        usedFallbackBanner = true,
                        message = "${plan.appName} አልተጫነም / Not installed (${plan.packageName})",
                        actionTag = "APP_MISSING"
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
                successMessage = "ማንቂያ ተዘጋጅቷል / Alarm set for ${plan.displayLabel}",
                notFoundMessage = "የሰዓት መተግበሪያ አልተገኘም / No Clock app found for ${plan.displayLabel}",
                actionTag = "ACTION_SET_ALARM"
            )

            is ActionPlan.TorchToggle -> toggleFlashlight(plan.turnOn)

            is ActionPlan.SaveNote -> ExecutionOutcome(
                success = true,
                message = "በስልክ ላይ ተቀምጧል / Saved note locally: ${plan.noteText}",
                actionTag = "ROOM_NOTE"
            )
        }
    }

    private fun executeDial(plan: ActionPlan.DialIntent, preferences: UserPreferences): ExecutionOutcome {
        val useDirectCall = preferences.directCallEnabled && hasCallPhonePermission()
        val action = if (useDirectCall) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val tag = if (useDirectCall) "ACTION_CALL" else "ACTION_DIAL"
        return try {
            val intent = Intent(action, Uri.parse("tel:${plan.phoneNumber}")).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            ExecutionOutcome(
                success = true,
                message = if (useDirectCall) {
                    "በቀጥታ እየደወለ ነው / Calling ${plan.contactName}..."
                } else {
                    "መደወያ ተከፍቷል / Opened Dialer: ${plan.contactName} (${plan.phoneNumber})"
                },
                actionTag = tag
            )
        } catch (_: ActivityNotFoundException) {
            ExecutionOutcome(
                success = false,
                isError = true,
                message = "የስልክ መተግበሪያ አልተገኘም / No dialer app available",
                actionTag = tag
            )
        } catch (_: SecurityException) {
            // Safely fall back to ACTION_DIAL if direct call permission was revoked
            launchIntent(
                intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${plan.phoneNumber}")),
                successMessage = "መደወያ ተከፍቷል / Fallback Dialer: ${plan.contactName}",
                notFoundMessage = "የስልክ መተግበሪያ አልተገኘም / No dialer app available",
                actionTag = "ACTION_DIAL_FALLBACK"
            )
        }
    }

    private fun toggleFlashlight(turnOn: Boolean): ExecutionOutcome {
        return try {
            val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                ?: return ExecutionOutcome(
                    success = false,
                    isError = true,
                    message = "የካሜራ አገልግሎት የለም / Camera service unavailable",
                    actionTag = "TORCH_UNAVAILABLE"
                )
            val cameraId = cameraManager.cameraIdList.firstOrNull { id ->
                cameraManager.getCameraCharacteristics(id)
                    .get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
            if (cameraId != null) {
                cameraManager.setTorchMode(cameraId, turnOn)
                torchEnabled = turnOn
                ExecutionOutcome(
                    success = true,
                    message = if (turnOn) "ፍላሽ በርቷል / Flashlight ON" else "ፍላሽ ጠፍቷል / Flashlight OFF",
                    actionTag = "CAMERA_TORCH"
                )
            } else {
                ExecutionOutcome(
                    success = false,
                    isError = true,
                    usedFallbackBanner = true,
                    message = "ፍላሽ አልተገኘም / No flashlight hardware detected on this device",
                    actionTag = "NO_TORCH_HW"
                )
            }
        } catch (e: CameraAccessException) {
            ExecutionOutcome(
                success = false,
                isError = true,
                message = "ፍላሽ መክፈት አልተቻለም / Camera busy or unavailable (${e.reason})",
                actionTag = "TORCH_ERROR"
            )
        } catch (e: SecurityException) {
            ExecutionOutcome(
                success = false,
                isError = true,
                message = "ፍላሽ ፈቃድ የለም / Flashlight permission denied",
                actionTag = "TORCH_DENIED"
            )
        } catch (_: Exception) {
            ExecutionOutcome(
                success = false,
                isError = true,
                message = "ፍላሽ አልተሳካም / Flashlight toggle failed",
                actionTag = "TORCH_ERROR"
            )
        }
    }

    fun shareNote(content: String): ExecutionOutcome {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, content)
        }
        val chooser = Intent.createChooser(shareIntent, "Share offline note")
        return launchIntent(
            intent = chooser,
            successMessage = "ማስታወሻ ተጋርቷል / Share sheet opened",
            notFoundMessage = "ማጋሪያ መተግበሪያ አልተገኘም / No app available to share note",
            actionTag = "SHARE_NOTE"
        )
    }

    private fun launchIntent(
        intent: Intent,
        successMessage: String,
        notFoundMessage: String,
        actionTag: String
    ): ExecutionOutcome {
        return try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            ExecutionOutcome(success = true, message = successMessage, actionTag = actionTag)
        } catch (_: ActivityNotFoundException) {
            ExecutionOutcome(
                success = false,
                isError = true,
                usedFallbackBanner = true,
                message = notFoundMessage,
                actionTag = actionTag
            )
        } catch (_: SecurityException) {
            ExecutionOutcome(
                success = false,
                isError = true,
                message = "ፈቃድ ተከልክሏል / Permission denied for $actionTag",
                actionTag = actionTag
            )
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
