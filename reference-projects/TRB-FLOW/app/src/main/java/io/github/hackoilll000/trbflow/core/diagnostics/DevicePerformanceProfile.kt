package io.github.hackoilll000.trbflow.core.diagnostics

import android.app.ActivityManager
import android.content.Context
import android.os.Build

enum class PerformanceTier(
    val displayName: String,
    val badge: String,
    val summary: String,
) {
    LOW_END(
        displayName = "Eco / 32-bit Safe",
        badge = "ECO",
        summary = "Strict 32-bit & low-RAM tuning: capped ctx (512-1024), batch 64 & safe threads",
    ),
    BALANCED(
        displayName = "Balanced",
        badge = "BALANCED",
        summary = "Smooth 3D cursor & thermally-safe CPU inference (n_gpu_layers=0)",
    ),
    HIGH_END(
        displayName = "Performance / High-End",
        badge = "PRO",
        summary = "Full RAM & tablet layout tuning with safe CPU inference",
    ),
}

data class DevicePerformanceProfile(
    val tier: PerformanceTier,
    val totalRamMb: Int,
    val cpuCores: Int,
    val androidSdk: Int,
    val recommendedThreads: Int,
    val recommendedBatchSize: Int,
    val recommendedContextLength: Int,
    val recommendedMaxModelMb: Int,
    val cursorTrailPoints: Int,
    val frameThrottleMs: Long,
    val downloadStreams: Int,
    val useSoftwareCursorLayer: Boolean,
    val is32BitOnly: Boolean = false,
    val isMediaTekChipset: Boolean = false,
    val recommendedGpuLayers: Int = 0,
    val isTabletLayout: Boolean = false,
)

object DevicePerformanceProfileSelector {

    fun detect(context: Context): DevicePerformanceProfile {
        val am = runCatching { context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager }.getOrNull()
        val memInfo = ActivityManager.MemoryInfo()
        runCatching { am?.getMemoryInfo(memInfo) }
        val totalRamMb = (memInfo.totalMem / (1024L * 1024L)).toInt().coerceAtLeast(1024)
        val isLowRamDevice = runCatching { am?.isLowRamDevice == true }.getOrDefault(false)
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val is32BitOnly = Build.SUPPORTED_64_BIT_ABIS.isEmpty()
        val socMfg = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MANUFACTURER.orEmpty() else ""
        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL.orEmpty() else ""
        val isMtk = isMediaTekChipset(
            socManufacturer = socMfg,
            socModel = socModel,
            hardware = Build.HARDWARE.orEmpty(),
            board = Build.BOARD.orEmpty(),
        )
        val isTablet = runCatching { context.resources.configuration.smallestScreenWidthDp >= 600 }.getOrDefault(false)

        return classify(
            totalRamMb = totalRamMb,
            cpuCores = cores,
            androidSdk = Build.VERSION.SDK_INT,
            isLowRamDevice = isLowRamDevice,
            is32BitOnly = is32BitOnly,
            isMediaTekChipset = isMtk,
            isTabletLayout = isTablet,
        )
    }

    fun isMediaTekChipset(
        socManufacturer: String = "",
        socModel: String = "",
        hardware: String = "",
        board: String = "",
    ): Boolean {
        val combined = "$socManufacturer $socModel $hardware $board".lowercase()
        return combined.contains("mediatek") ||
            combined.contains("dimensity") ||
            combined.contains("helio") ||
            Regex("""\bmt[68][0-9]{3}""").containsMatchIn(combined)
    }

    fun classify(
        totalRamMb: Int,
        cpuCores: Int,
        androidSdk: Int = 34,
        isLowRamDevice: Boolean = false,
        is32BitOnly: Boolean = false,
        isMediaTekChipset: Boolean = false,
        isTabletLayout: Boolean = false,
    ): DevicePerformanceProfile {
        if (is32BitOnly) {
            val safeCtx32 = if (totalRamMb >= 2_500) 1024 else 512
            return DevicePerformanceProfile(
                tier = PerformanceTier.LOW_END,
                totalRamMb = totalRamMb,
                cpuCores = cpuCores,
                androidSdk = androidSdk,
                recommendedThreads = (cpuCores / 2).coerceIn(2, 4),
                recommendedBatchSize = 64,
                recommendedContextLength = safeCtx32.coerceIn(512, 1024),
                recommendedMaxModelMb = 450,
                cursorTrailPoints = 8,
                frameThrottleMs = 450L,
                downloadStreams = 4,
                useSoftwareCursorLayer = androidSdk <= 27,
                is32BitOnly = true,
                isMediaTekChipset = isMediaTekChipset,
                recommendedGpuLayers = 0,
                isTabletLayout = isTabletLayout,
            )
        }

        val tier = when {
            isLowRamDevice || totalRamMb <= 3_400 || cpuCores <= 4 -> PerformanceTier.LOW_END
            totalRamMb >= 7_500 && cpuCores >= 8 && androidSdk >= 30 -> PerformanceTier.HIGH_END
            else -> PerformanceTier.BALANCED
        }

        val mtkSafeThreads = (cpuCores / 2).coerceIn(2, 4)

        return when (tier) {
            PerformanceTier.LOW_END -> DevicePerformanceProfile(
                tier = tier,
                totalRamMb = totalRamMb,
                cpuCores = cpuCores,
                androidSdk = androidSdk,
                recommendedThreads = (cpuCores / 2).coerceIn(2, 4),
                recommendedBatchSize = 128,
                recommendedContextLength = 1024,
                recommendedMaxModelMb = 650,
                cursorTrailPoints = 8,
                frameThrottleMs = 450L,
                downloadStreams = 4,
                useSoftwareCursorLayer = androidSdk <= 27,
                is32BitOnly = false,
                isMediaTekChipset = isMediaTekChipset,
                recommendedGpuLayers = 0,
                isTabletLayout = isTabletLayout,
            )
            PerformanceTier.BALANCED -> DevicePerformanceProfile(
                tier = tier,
                totalRamMb = totalRamMb,
                cpuCores = cpuCores,
                androidSdk = androidSdk,
                recommendedThreads = if (isMediaTekChipset) mtkSafeThreads else (cpuCores / 2).coerceIn(4, 6),
                recommendedBatchSize = 256,
                recommendedContextLength = 2048,
                recommendedMaxModelMb = 1200,
                cursorTrailPoints = 14,
                frameThrottleMs = 240L,
                downloadStreams = 6,
                useSoftwareCursorLayer = false,
                is32BitOnly = false,
                isMediaTekChipset = isMediaTekChipset,
                recommendedGpuLayers = 0,
                isTabletLayout = isTabletLayout,
            )
            PerformanceTier.HIGH_END -> DevicePerformanceProfile(
                tier = tier,
                totalRamMb = totalRamMb,
                cpuCores = cpuCores,
                androidSdk = androidSdk,
                recommendedThreads = if (isMediaTekChipset) mtkSafeThreads else (cpuCores - 2).coerceIn(4, 8),
                recommendedBatchSize = if (isMediaTekChipset) 256 else 512,
                recommendedContextLength = if (isMediaTekChipset) 2048 else 4096,
                recommendedMaxModelMb = 2800,
                cursorTrailPoints = 20,
                frameThrottleMs = 150L,
                downloadStreams = 8,
                useSoftwareCursorLayer = false,
                is32BitOnly = false,
                isMediaTekChipset = isMediaTekChipset,
                recommendedGpuLayers = 0,
                isTabletLayout = isTabletLayout,
            )
        }
    }
}
