package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher

/**
 * Defensive helpers for launching runtime permission dialogs and Android Settings screens
 * across diverse OEM Android 12–16 builds without crashing or falsely marking grants.
 */
object PermissionSettingsHelper {

    fun canDrawOverlaysSafe(context: Context): Boolean {
        return runCatching {
            Settings.canDrawOverlays(context)
        }.getOrDefault(false)
    }

    fun safeLaunchPermission(
        launcher: ActivityResultLauncher<String>,
        permission: String,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        return runCatching {
            launcher.launch(permission)
            true
        }.getOrElse {
            onError?.invoke("ፈቃድ መጠየቂያውን መክፈት አልተቻለም / Unable to open permission prompt")
            false
        }
    }

    fun overlaySettingsCandidates(context: Context): List<Intent> {
        val packageName = context.packageName
        return listOf(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION),
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            )
        )
    }

    fun appInfoSettingsCandidates(context: Context): List<Intent> {
        val packageName = context.packageName
        return listOf(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null)
            ),
            Intent(Settings.ACTION_SETTINGS)
        )
    }

    /**
     * Tries package-scoped overlay settings first, then generic overlay settings, then App Info.
     * Never throws and never fakes overlay granted state on failure.
     */
    fun openOverlaySettings(
        context: Context,
        launcher: ActivityResultLauncher<Intent>? = null,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val candidates = overlaySettingsCandidates(context)
        if (launchFirstWorking(context, candidates, launcher)) {
            return true
        }
        onError?.invoke(
            "የOverlay ቅንብሮችን መክፈት አልተቻለም — Settings → Apps → Negarit AI → Display over other apps"
        )
        return false
    }

    fun openAppInfoSettings(
        context: Context,
        onError: ((String) -> Unit)? = null
    ): Boolean {
        val candidates = appInfoSettingsCandidates(context)
        if (launchFirstWorking(context, candidates, launcher = null)) {
            return true
        }
        onError?.invoke("ቅንብሮችን መክፈት አልተቻለም / Could not open App Info")
        return false
    }

    internal fun launchFirstWorking(
        context: Context,
        candidates: List<Intent>,
        launcher: ActivityResultLauncher<Intent>? = null,
        starter: (Intent) -> Unit = { intent ->
            val launchIntent = Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launchIntent)
        }
    ): Boolean {
        for (candidate in candidates) {
            val launched = runCatching {
                if (launcher != null) {
                    launcher.launch(candidate)
                } else {
                    starter(candidate)
                }
                true
            }.getOrDefault(false)
            if (launched) return true
        }
        return false
    }
}
