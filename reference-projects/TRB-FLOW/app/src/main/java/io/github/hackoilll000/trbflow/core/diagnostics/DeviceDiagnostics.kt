package io.github.hackoilll000.trbflow.core.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.os.StatFs
import java.io.File

data class DeviceHardwareSnapshot(
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val sdkInt: Int,
    val abi: String,
    val supportedAbis: List<String> = emptyList(),
    val is32BitOnly: Boolean = false,
    val isMediaTek: Boolean = false,
    val socLabel: String = "",
    val totalRamMb: Long,
    val availableRamMb: Long,
    val freeStorageMb: Long,
    val cpuCores: Int,
    val isMiuiLikely: Boolean,
    val performanceProfile: DevicePerformanceProfile,
)

object DeviceDiagnostics {
    fun captureSnapshot(context: Context): DeviceHardwareSnapshot {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am.getMemoryInfo(memInfo) }

        val stat = StatFs(context.filesDir.absolutePath)
        val freeBytes = stat.availableBlocksLong * stat.blockSizeLong

        val mfg = Build.MANUFACTURER.orEmpty()
        val brand = Build.BRAND.orEmpty()
        val miui = mfg.equals("Xiaomi", ignoreCase = true) ||
            brand.equals("Redmi", ignoreCase = true) ||
            brand.equals("POCO", ignoreCase = true) ||
            Build.DISPLAY.contains("MIUI", ignoreCase = true)

        val profile = DevicePerformanceProfileSelector.detect(context)
        val supportedAbis = Build.SUPPORTED_ABIS?.toList().orEmpty()
        val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.orEmpty() else ""
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        val socLabel = listOf(socMfg, socModel, Build.HARDWARE.orEmpty())
            .filter { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            .distinct()
            .joinToString(" ")
            .ifBlank { Build.BOARD.orEmpty() }

        return DeviceHardwareSnapshot(
            manufacturer = mfg,
            model = Build.MODEL.orEmpty(),
            androidVersion = Build.VERSION.RELEASE.orEmpty(),
            sdkInt = Build.VERSION.SDK_INT,
            abi = supportedAbis.firstOrNull() ?: "arm64-v8a",
            supportedAbis = supportedAbis,
            is32BitOnly = profile.is32BitOnly,
            isMediaTek = profile.isMediaTekChipset,
            socLabel = socLabel,
            totalRamMb = memInfo.totalMem / (1024L * 1024L),
            availableRamMb = memInfo.availMem / (1024L * 1024L),
            freeStorageMb = freeBytes / (1024L * 1024L),
            cpuCores = Runtime.getRuntime().availableProcessors(),
            isMiuiLikely = miui,
            performanceProfile = profile,
        )
    }

    fun modelsDir(context: Context): File =
        File(context.filesDir, "models").apply { mkdirs() }
}
