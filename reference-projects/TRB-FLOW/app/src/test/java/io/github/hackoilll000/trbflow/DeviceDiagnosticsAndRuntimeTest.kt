package io.github.hackoilll000.trbflow

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import io.github.hackoilll000.trbflow.core.database.DownloadedModelEntity
import io.github.hackoilll000.trbflow.core.diagnostics.DeviceHardwareSnapshot
import io.github.hackoilll000.trbflow.core.diagnostics.DevicePerformanceProfileSelector
import io.github.hackoilll000.trbflow.core.diagnostics.PerformanceTier
import io.github.hackoilll000.trbflow.domain.providers.LlamaNativeBridge
import io.github.hackoilll000.trbflow.domain.providers.LocalGgufRuntime
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.nehuatl.llamacpp.LlamaHelper
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceDiagnosticsAndRuntimeTest {

    @Test
    fun `32-bit armeabi-v7a profile strictly enforces memory and thread safety limits`() {
        val profile = DevicePerformanceProfileSelector.classify(
            totalRamMb = 4096,
            cpuCores = 8,
            androidSdk = 30,
            isLowRamDevice = false,
            is32BitOnly = true,
            isMediaTekChipset = false,
        )

        assertTrue(profile.is32BitOnly)
        assertEquals(PerformanceTier.LOW_END, profile.tier)
        assertTrue(profile.recommendedContextLength in 512..1024)
        assertEquals(64, profile.recommendedBatchSize)
        assertTrue(profile.recommendedThreads in 2..4)
        assertEquals(450, profile.recommendedMaxModelMb)
        assertEquals(0, profile.recommendedGpuLayers)
    }

    @Test
    fun `MediaTek Dimensity arm64-v8a profiles enforce CPU-safe gpu=0 and big-LITTLE thread caps`() {
        assertTrue(DevicePerformanceProfileSelector.isMediaTekChipset(socManufacturer = "Mediatek", socModel = "MT6877V/TTZA"))
        assertTrue(DevicePerformanceProfileSelector.isMediaTekChipset(hardware = "mt6878", board = "Dimensity 7300"))

        val tabP12 = DevicePerformanceProfileSelector.classify(
            totalRamMb = 8192,
            cpuCores = 8,
            androidSdk = 34,
            is32BitOnly = false,
            isMediaTekChipset = true,
            isTabletLayout = true,
        )
        assertEquals(PerformanceTier.HIGH_END, tabP12.tier)
        assertTrue(tabP12.isMediaTekChipset)
        assertTrue(tabP12.isTabletLayout)
        assertEquals(0, tabP12.recommendedGpuLayers)
        assertTrue(tabP12.recommendedThreads in 2..4)

        val vivoT4x = DevicePerformanceProfileSelector.classify(
            totalRamMb = 6144,
            cpuCores = 8,
            androidSdk = 35,
            is32BitOnly = false,
            isMediaTekChipset = true,
        )
        assertEquals(PerformanceTier.BALANCED, vivoT4x.tier)
        assertEquals(0, vivoT4x.recommendedGpuLayers)
        assertTrue(vivoT4x.recommendedThreads in 2..4)
    }

    @Test
    fun `LocalGgufRuntime validates GGUF magic header and file URI`() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val valid = File(app.cacheDir, "unit_valid.gguf").apply { writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0)) }
        val invalid = File(app.cacheDir, "unit_invalid.gguf").apply { writeText("NOT_A_GGUF_BINARY") }

        assertTrue(LocalGgufRuntime.hasGgufMagic(valid))
        assertFalse(LocalGgufRuntime.hasGgufMagic(invalid))
        assertTrue(LocalGgufRuntime.buildModelUriString(valid).startsWith("file:///"))

        valid.delete()
        invalid.delete()
    }

    @Test
    fun `LocalGgufRuntime catches UnsatisfiedLinkError cleanly and activates fallback without crashing`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val validFile = File(app.cacheDir, "fallback_test.gguf").apply {
            writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
        }

        val throwingRuntime = LocalGgufRuntime(app) { _, _ ->
            throw UnsatisfiedLinkError("dlopen failed: librnllama.so not found")
        }

        val profile = DevicePerformanceProfileSelector.classify(totalRamMb = 4096, cpuCores = 4, is32BitOnly = true)
        val hw = DeviceHardwareSnapshot(
            manufacturer = "TestOEM",
            model = "32BitPhone",
            androidVersion = "11",
            sdkInt = 30,
            abi = "armeabi-v7a",
            supportedAbis = listOf("armeabi-v7a"),
            is32BitOnly = true,
            totalRamMb = 4096,
            availableRamMb = 1200,
            freeStorageMb = 8000,
            cpuCores = 4,
            isMiuiLikely = false,
            performanceProfile = profile,
        )
        val model = DownloadedModelEntity(
            id = "m1",
            repoId = "test/repo",
            fileName = validFile.name,
            localPath = validFile.absolutePath,
            quantization = "Q4_K_M",
            sizeBytes = validFile.length(),
            expectedSha256 = "",
            actualSha256 = "",
            isVerified = true,
            isLoaded = false,
            downloadedAtMs = 0L,
        )

        val loadRes = throwingRuntime.loadModel(model, hw, 2048)
        assertTrue(loadRes.isFailure)
        assertTrue(throwingRuntime.state.value.nativeFallbackActive)
        assertTrue(throwingRuntime.state.value.statusMessage.contains("offline", ignoreCase = true))

        val firstChunk = throwingRuntime.streamGenerate("sys", "open settings").first()
        assertFalse(firstChunk.error.isNullOrBlank())

        validFile.delete()
    }

    @Test
    fun `LocalGgufRuntime catches UnsatisfiedLinkError thrown during load and predict without crashing`(): Unit = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val validFile = File(app.cacheDir, "predict_fail.gguf").apply {
            writeBytes(byteArrayOf('G'.code.toByte(), 'G'.code.toByte(), 'U'.code.toByte(), 'F'.code.toByte(), 3, 0, 0, 0))
        }

        val failingLoadRuntime = LocalGgufRuntime(app) { _, events ->
            object : LlamaNativeBridge {
                override val events: Flow<LlamaHelper.LLMEvent> = MutableSharedFlow()
                override fun load(path: String, contextLength: Int, loaded: () -> Unit, failed: (String) -> Unit) {
                    throw UnsatisfiedLinkError("Native load symbol missing")
                }
                override fun predict(prompt: String) = Unit
                override fun stopPrediction() = Unit
                override fun abort() = Unit
                override fun release() = Unit
            }
        }

        val profile = DevicePerformanceProfileSelector.classify(totalRamMb = 8192, cpuCores = 8, isMediaTekChipset = true)
        val hw = DeviceHardwareSnapshot(
            manufacturer = "Lenovo",
            model = "Tab P12",
            androidVersion = "14",
            sdkInt = 34,
            abi = "arm64-v8a",
            supportedAbis = listOf("arm64-v8a"),
            isMediaTek = true,
            socLabel = "Mediatek Dimensity 7050",
            totalRamMb = 8192,
            availableRamMb = 4500,
            freeStorageMb = 40000,
            cpuCores = 8,
            isMiuiLikely = false,
            performanceProfile = profile,
        )
        val model = DownloadedModelEntity(
            id = "m2",
            repoId = "test/repo",
            fileName = validFile.name,
            localPath = validFile.absolutePath,
            quantization = "Q4_K_M",
            sizeBytes = validFile.length(),
            expectedSha256 = "",
            actualSha256 = "",
            isVerified = true,
            isLoaded = false,
            downloadedAtMs = 0L,
        )

        val res = failingLoadRuntime.loadModel(model, hw, 4096)
        assertTrue(res.isFailure)
        assertTrue(failingLoadRuntime.state.value.nativeFallbackActive)
        assertTrue(failingLoadRuntime.state.value.lastDiagnostic.contains("UnsatisfiedLinkError"))

        validFile.delete()
    }
}
