package com.example.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.result.ActivityResultLauncher
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

/**
 * Unwraps nested [ContextWrapper] instances (such as Compose or Material themes)
 * to locate the underlying [Activity] when checking permission rationale or starting Settings.
 */
tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}

/**
 * Defensive helpers for launching runtime permission dialogs and Android Settings screens
 * across diverse OEM Android 12–16 builds (including MIUI/HyperOS) without crashing or
 * falsely marking grants.
 */
object PermissionSettingsHelper {

    private const val ACTION_MIUI_PERM_EDITOR = "miui.intent.action.APP_PERM_EDITOR"
    private const val EXTRA_MIUI_PKG_NAME = "extra_pkgname"

    fun isPermissionGranted(context: Context, permission: String): Boolean {
        return runCatching {
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
    }

    fun isPermanentlyDenied(
        context: Context,
        permission: String,
        hasPrompted: Boolean
    ): Boolean {
        if (!hasPrompted || isPermissionGranted(context, permission)) return false
        val activity = context.findActivity() ?: return false
        return runCatching {
            !ActivityCompat.shouldShowRequestPermissionRationale(activity, permission)
        }.getOrDefault(false)
    }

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
        val candidates = mutableListOf(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            ),
            Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION)
        )
        // Only append OEM-specific MIUI/HyperOS editor when the device actually resolves it.
        val miuiIntent = Intent(ACTION_MIUI_PERM_EDITOR).putExtra(EXTRA_MIUI_PKG_NAME, packageName)
        val hasMiuiEditor = runCatching {
            context.packageManager.resolveActivity(miuiIntent, PackageManager.MATCH_DEFAULT_ONLY) != null
        }.getOrDefault(false)
        if (hasMiuiEditor) {
            candidates += miuiIntent
        }
        candidates += Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null)
        )
        return candidates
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
     * Tries package-scoped overlay settings first, then generic overlay settings, optional MIUI/HyperOS
     * permission editor, and finally App Info. Never throws and never fakes overlay granted state.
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
            startSettingsIntent(context, intent)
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

    private fun startSettingsIntent(context: Context, intent: Intent) {
        val activity = context.findActivity()
        if (activity != null && !activity.isFinishing && !activity.isDestroyed) {
            val launchedInTask = runCatching {
                activity.startActivity(Intent(intent))
                true
            }.getOrDefault(false)
            if (launchedInTask) return
        }
        context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
