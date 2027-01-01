package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.engine.DownloadConstraintStatus
import com.example.engine.ModelManifestValidator
import com.example.engine.ModelRegistryMigrator
import com.example.engine.ModelStorageLayout
import com.example.engine.ResumableModelDownloader
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ResumableModelDownloaderTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer
    private lateinit var context: Context
    private lateinit var layout: ModelStorageLayout
    private lateinit var migrator: ModelRegistryMigrator
    private lateinit var client: OkHttpClient

    private val allowAllConstraints: (Long, Boolean, Long) -> DownloadConstraintStatus =
        { required, _, available ->
            DownloadConstraintStatus(
                hasNetwork = true,
                isUnmetered = true,
                hasEnoughStorage = true,
                availableBytes = available,
                requiredBytes = required,
                blockingReason = null
            )
        }

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        context = ApplicationProvider.getApplicationContext()
        layout = ModelStorageLayout(tempFolder.newFolder("files"))
        migrator = ModelRegistryMigrator(layout)
        client = OkHttpClient.Builder()
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .build()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun sampleEntry(
        id: String = "test_model",
        payload: ByteArray,
        sha256: String = sha256Hex(payload),
        url: String = server.url("/model.bin").toString()
    ) = ModelCatalogEntry(
        id = id,
        displayName = "Test Model",
        subtitle = "UnitTest",
        languageLabel = "Amharic",
        kind = ModelKind.ASR,
        formatTag = "BIN",
        sizeBytes = payload.size.toLong(),
        downloadUrl = url,
        sha256Hex = sha256
    )

    @Test
    fun download_resumesWithHttp206AndAtomicallyRenamesWithManifest() = runTest {
        val payload = ByteArray(1024) { idx -> (idx % 251).toByte() }
        val offset = 400
        val expectedHash = sha256Hex(payload)
        val entry = sampleEntry(payload = payload, sha256 = expectedHash)

        // Seed existing .part file
        val partFile = layout.partFile(entry.id)
        partFile.parentFile!!.mkdirs()
        partFile.writeBytes(payload.copyOfRange(0, offset))

        server.enqueue(
            MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $offset-${payload.size - 1}/${payload.size}")
                .setBody(Buffer().write(payload.copyOfRange(offset, payload.size)))
        )

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = true
        )

        val emittedStates = mutableListOf<DownloadState>()
        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            onState = { emittedStates.add(it) }
        )

        val recorded = server.takeRequest()
        assertEquals("bytes=$offset-", recorded.getHeader("Range"))
        assertTrue(result is DownloadState.Ready)
        result as DownloadState.Ready
        assertTrue(result.sha256Verified)
        assertEquals(expectedHash, result.fullSha256Hex)
        assertFalse(partFile.exists())
        val finalFile = layout.modelFile(entry.id)
        assertTrue(finalFile.exists())
        assertArrayEquals(payload, finalFile.readBytes())
        assertTrue(layout.manifestFile(entry.id).exists())
        assertTrue(emittedStates.any { it is DownloadState.Verifying })
    }

    @Test
    fun download_fallsBackToFullRestartOnHttp200() = runTest {
        val payload = ByteArray(512) { idx -> (idx * 3 % 256).toByte() }
        val entry = sampleEntry(payload = payload)

        // Seed stale .part bytes with wrong content
        val partFile = layout.partFile(entry.id)
        partFile.parentFile!!.mkdirs()
        partFile.writeBytes(ByteArray(128) { 0x7F })

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = true
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            onState = {}
        )

        val recorded = server.takeRequest()
        assertEquals("bytes=128-", recorded.getHeader("Range"))
        assertTrue(result is DownloadState.Ready)
        assertArrayEquals(payload, layout.modelFile(entry.id).readBytes())
        assertFalse(partFile.exists())
    }

    @Test
    fun download_pausePreservesPartFile() = runTest {
        val payload = ByteArray(64 * 1024) { idx -> (idx % 256).toByte() }
        val entry = sampleEntry(payload = payload)
        val paused = AtomicBoolean(false)

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = true
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            isPaused = { paused.get() },
            onState = { state ->
                if (state is DownloadState.Downloading) {
                    paused.set(true)
                }
            }
        )

        assertTrue("Expected Paused state, got $result", result is DownloadState.Paused)
        assertTrue(layout.partFile(entry.id).exists())
        assertTrue(layout.partFile(entry.id).length() > 0L)
        assertFalse(layout.modelFile(entry.id).exists())
    }

    @Test
    fun download_cancelDeletesPartFileAndPreservesExistingVerifiedBinary() = runTest {
        val existingBinPayload = "verified-v1-weights".toByteArray()
        val updatePayload = ByteArray(64 * 1024) { 1 }
        val entry = sampleEntry(payload = updatePayload)

        val finalFile = layout.modelFile(entry.id)
        finalFile.parentFile!!.mkdirs()
        finalFile.writeBytes(existingBinPayload)

        val cancelled = AtomicBoolean(false)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return MockResponse()
                    .setResponseCode(200)
                    .setBody(Buffer().write(updatePayload))
            }
        }

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = true
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { cancelled.get() },
            forceUpdate = true,
            onState = { state ->
                if (state is DownloadState.Downloading) {
                    cancelled.set(true)
                }
            }
        )

        assertEquals(DownloadState.Idle, result)
        assertFalse(layout.partFile(entry.id).exists())
        assertTrue(finalFile.exists())
        assertArrayEquals(existingBinPayload, finalFile.readBytes())
    }

    @Test
    fun download_enforcesWifiOnlyGuard() = runTest {
        val payload = "wifi-test".toByteArray()
        val entry = sampleEntry(payload = payload)

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = { required, wifiOnly, available ->
                DownloadConstraintStatus(
                    hasNetwork = true,
                    isUnmetered = false,
                    hasEnoughStorage = true,
                    availableBytes = available,
                    requiredBytes = required,
                    blockingReason = if (wifiOnly) "Wi-Fi / unmetered connection required for model download" else null
                )
            },
            allowLoopbackHttpForTest = true
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = true,
            isCancelled = { false },
            onState = {}
        )

        assertTrue(result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).message.contains("Wi-Fi", ignoreCase = true))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun download_rejectsNonHttpsUrls() = runTest {
        val payload = "insecure".toByteArray()
        val entry = sampleEntry(payload = payload, url = "http://example.com/model.bin")

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = false
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            onState = {}
        )

        assertTrue(result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).message.contains("HTTPS", ignoreCase = true))
    }

    @Test
    fun download_deletesPartOnSha256Mismatch() = runTest {
        val payload = "corrupted-payload-bytes".toByteArray()
        val entry = sampleEntry(payload = payload, sha256 = "f".repeat(64))

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(payload))
        )

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = true
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            onState = {}
        )

        assertTrue(result is DownloadState.Failed)
        assertTrue((result as DownloadState.Failed).message.contains("SHA-256 mismatch", ignoreCase = true))
        assertFalse(layout.partFile(entry.id).exists())
        assertFalse(layout.modelFile(entry.id).exists())
    }

    @Test
    fun download_blocksPlaceholderHostWithoutNetworkCall() = runTest {
        val payload = "placeholder".toByteArray()
        val entry = sampleEntry(
            payload = payload,
            url = "https://models.negarit.local/slm/gemma-3-270m-compact.tflite"
        )

        val downloader = ResumableModelDownloader(
            context = context,
            layout = layout,
            registryMigrator = migrator,
            client = client,
            constraintChecker = allowAllConstraints,
            allowLoopbackHttpForTest = false
        )

        val result = downloader.download(
            entry = entry,
            wifiOnly = false,
            isCancelled = { false },
            onState = {}
        )

        assertTrue(result is DownloadState.Failed)
        val message = (result as DownloadState.Failed).message
        assertTrue("Expected guidance for unconfigured host, got: $message", message.contains("Set HTTPS URL", ignoreCase = true))
        assertFalse("Should not surface raw UnknownHostException", message.contains("Unable to resolve host", ignoreCase = true))
        assertEquals(0, server.requestCount)
    }

    @Test
    fun formatDownloadError_mapsCommonNetworkExceptions() {
        val url = "https://cdn.example.org/models/gemma.task"
        val unknownHost = ResumableModelDownloader.formatDownloadError(
            java.net.UnknownHostException("Unable to resolve host \"cdn.example.org\""),
            url
        )
        assertEquals("Cannot reach cdn.example.org — check internet connection or verify URL", unknownHost)

        val timeout = ResumableModelDownloader.formatDownloadError(
            java.net.SocketTimeoutException("Read timed out"),
            url
        )
        assertEquals("Connection to cdn.example.org timed out — tap Retry to resume", timeout)

        val ssl = ResumableModelDownloader.formatDownloadError(
            javax.net.ssl.SSLException("Handshake failed"),
            url
        )
        assertEquals("Secure HTTPS handshake failed with cdn.example.org — check certificate or clock", ssl)
    }
}
