package com.example.engine

import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import android.os.StatFs
import com.example.model.DownloadState
import com.example.model.ModelCatalogEntry
import com.example.model.ModelKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

object NegaritModelCatalog {
    val entries: List<ModelCatalogEntry> = listOf(
        ModelCatalogEntry(
            id = "amharic_tiny_asr_int4",
            displayName = "Amharic / አማርኛ",
            subtitle = "TinyASR INT4 • 35 MB",
            languageLabel = "am",
            kind = ModelKind.ASR,
            formatTag = "INT4",
            sizeBytes = 35L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/amharic-tinyasr-int4.bin",
            sha256Hex = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Configure hosted HTTPS CDN URL in production build",
            hasLiveUrl = false
        ),
        ModelCatalogEntry(
            id = "oromo_zipformer",
            displayName = "Afaan Oromo / ኦሮምኛ",
            subtitle = "Zipformer • 42 MB",
            languageLabel = "om",
            kind = ModelKind.ASR,
            formatTag = "Zipformer",
            sizeBytes = 42L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/oromo-zipformer.bin",
            sha256Hex = "",
            isAvailable = false,
            isComingSoon = true
        ),
        ModelCatalogEntry(
            id = "tigrigna_zipformer",
            displayName = "Tigrigna / ትግርኛ",
            subtitle = "Zipformer • 38 MB",
            languageLabel = "ti",
            kind = ModelKind.ASR,
            formatTag = "Zipformer",
            sizeBytes = 38L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/asr/tigrigna-zipformer.bin",
            sha256Hex = "",
            isAvailable = false,
            isComingSoon = true
        ),
        ModelCatalogEntry(
            id = "gemma_3_270m_compact",
            displayName = "Gemma 3 270M Compact",
            subtitle = ".task / .tflite • 240 MB • Tier 2 SLM",
            languageLabel = "multi",
            kind = ModelKind.SLM,
            formatTag = ".tflite",
            sizeBytes = 240L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/slm/gemma-3-270m-compact.tflite",
            sha256Hex = "a7f1c3d982b04e671234567890abcdef11223344556677889900aabbccddeeff",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Optional LiteRT-LM pack • Gemma terms apply",
            hasLiveUrl = false
        ),
        ModelCatalogEntry(
            id = "gemma_3_1b_it_litert",
            displayName = "Gemma 3 1B-IT (LiteRT-LM)",
            subtitle = "INT4 .task • 530 MB • High-Accuracy SLM",
            languageLabel = "multi",
            kind = ModelKind.SLM,
            formatTag = ".task",
            sizeBytes = 530L * 1024L * 1024L,
            downloadUrl = "https://models.negarit.local/slm/gemma-3-1b-it-int4.task",
            sha256Hex = "",
            isAvailable = true,
            isComingSoon = false,
            licenseNote = "Optional LiteRT-LM pack • Recommended 6+ GB RAM",
            hasLiveUrl = false
        )
    )
}

sealed interface ManifestValidationResult {
    val isValid: Boolean

    data class Valid(val sha256Hex: String, val sizeBytes: Long) : ManifestValidationResult {
        override val isValid: Boolean = true
    }

    data class UnpinnedValid(val sha256Hex: String, val sizeBytes: Long) : ManifestValidationResult {
        override val isValid: Boolean = true
    }

    data class Missing(val path: String) : ManifestValidationResult {
        override val isValid: Boolean = false
    }

    data class SizeMismatch(val expectedBytes: Long, val actualBytes: Long) : ManifestValidationResult {
        override val isValid: Boolean = false
    }

    data class HashMismatch(val expectedPrefix: String, val actualHex: String) : ManifestValidationResult {
        override val isValid: Boolean = false
    }
}

/**
 * Pure-Kotlin validator run before marking any downloaded ASR or Gemma model pack Ready.
 * Checks existence, non-empty/expected file size, and SHA-256 digest when pinned.
 */
object ModelManifestValidator {
    fun computeSha256Hex(file: File): String? {
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val read = input.read(buf)
                    if (read == -1) break
                    digest.update(buf, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        }.getOrNull()
    }

    fun validate(
        file: File,
        expectedSizeBytes: Long,
        expectedSha256Hex: String,
        requirePinnedHash: Boolean = false
    ): ManifestValidationResult {
        if (!file.exists() || !file.isFile) {
            return ManifestValidationResult.Missing(file.absolutePath)
        }
        val actualSize = file.length()
        if (actualSize <= 0L) {
            return ManifestValidationResult.SizeMismatch(expectedSizeBytes.coerceAtLeast(1L), actualSize)
        }
        if (expectedSizeBytes > 0L && actualSize != expectedSizeBytes) {
            return ManifestValidationResult.SizeMismatch(expectedSizeBytes, actualSize)
        }
        val actualHash = computeSha256Hex(file)
            ?: return ManifestValidationResult.Missing(file.absolutePath)

        val normalizedExpected = expectedSha256Hex.trim().lowercase()
        val hasPinned = normalizedExpected.length == 64 && normalizedExpected.all { it in '0'..'9' || it in 'a'..'f' }
        if (requirePinnedHash && !hasPinned) {
            return ManifestValidationResult.HashMismatch("missing-pin", actualHash)
        }
        if (hasPinned) {
            return if (actualHash.equals(normalizedExpected, ignoreCase = true)) {
                ManifestValidationResult.Valid(sha256Hex = actualHash, sizeBytes = actualSize)
            } else {
                ManifestValidationResult.HashMismatch(
                    expectedPrefix = normalizedExpected.take(8),
                    actualHex = actualHash
                )
            }
        }
        return ManifestValidationResult.UnpinnedValid(sha256Hex = actualHash, sizeBytes = actualSize)
    }
}

/**
 * Parses numeric HTTP `Retry-After` headers (seconds) safely for Ethiopian flaky/throttled links.
 * Returns null if the value is missing, blank, negative, or non-numeric.
 */
fun parseRetryAfterSeconds(headerValue: String?): Long? {
    val raw = headerValue?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val seconds = raw.toLongOrNull() ?: return null
    return seconds.takeIf { it > 0L }?.coerceAtMost(86_400L)
}

data class DownloadConstraintStatus(
    val hasNetwork: Boolean,
    val isUnmetered: Boolean,
    val hasEnoughStorage: Boolean,
    val availableBytes: Long,
    val requiredBytes: Long,
    val blockingReason: String? = null
)

/**
 * Uses Android's built-in `ConnectivityManager` and `StatFs` to gate downloads without requiring
 * extra third-party scheduling artifacts.
 */
class NetworkConstraintGuard(private val context: Context) {
    fun isOnWifi(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun hasAnyNetwork(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    fun check(
        requiredModelBytes: Long,
        wifiOnly: Boolean,
        availableBytes: Long
    ): DownloadConstraintStatus {
        val hasNet = hasAnyNetwork()
        val unmetered = isOnWifi()
        val requiredWithReserve = requiredModelBytes + ResumableModelDownloader.MIN_STORAGE_RESERVE_BYTES
        val enoughStorage = availableBytes <= 0L || availableBytes >= requiredWithReserve

        val reason = when {
            !enoughStorage -> {
                val neededMb = (requiredWithReserve / (1024L * 1024L)).coerceAtLeast(1L)
                val freeMb = (availableBytes / (1024L * 1024L)).coerceAtLeast(0L)
                "Low storage: need ~$neededMb MB free (including 100 MB safety reserve), only $freeMb MB available"
            }
            !hasNet -> "No active network connection — reconnect to download"
            wifiOnly && !unmetered -> "Wi-Fi / unmetered connection required for model download"
            else -> null
        }

        return DownloadConstraintStatus(
            hasNetwork = hasNet,
            isUnmetered = unmetered,
            hasEnoughStorage = enoughStorage,
            availableBytes = availableBytes,
            requiredBytes = requiredWithReserve,
            blockingReason = reason
        )
    }
}

/**
 * Helper to construct platform `JobInfo` constraints (`NETWORK_TYPE_UNMETERED` / `ANY` +
 * `setRequiresStorageNotLow`) when handing off to a background `JobService` in Android Studio.
 */
object ModelDownloadJobScheduler {
    const val JOB_ID_MODEL_DOWNLOAD = 4107

    fun buildConstraints(
        context: Context,
        serviceClass: Class<*>,
        wifiOnly: Boolean
    ): JobInfo {
        val networkType = if (wifiOnly) JobInfo.NETWORK_TYPE_UNMETERED else JobInfo.NETWORK_TYPE_ANY
        val builder = JobInfo.Builder(
            JOB_ID_MODEL_DOWNLOAD,
            ComponentName(context, serviceClass)
        )
            .setRequiredNetworkType(networkType)
            .setBackoffCriteria(30_000L, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
            .setPersisted(false)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setRequiresStorageNotLow(true)
        }
        return builder.build()
    }

    fun cancelScheduled(context: Context) {
        val scheduler = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler
        scheduler?.cancel(JOB_ID_MODEL_DOWNLOAD)
    }
}

/**
 * Production-ready resumable downloader using OkHttp.
 * - Enforces HTTPS-only URLs, Wi-Fi-only/unmetered transport, and storage-low reserve checks
 * - Stores files durably under `filesDir/negarit_models/` (never `cacheDir`):
 *   - `downloads/<id>.part` (resumable HTTP Range temp file)
 *   - `<id>/model.bin` + `<id>/manifest.json` (verified model & integrity manifest)
 *   - `registry.json` (schema-versioned update-safe registry)
 * - Sends HTTP `Range: bytes=<offset>-` (`206 Partial Content` resume, graceful fallback to `200 OK`)
 * - Honors `Retry-After` on HTTP `429`/`503` and recovers cleanly from `416 Range Not Satisfiable`
 * - Runs `ModelManifestValidator` (existence, size, SHA-256) before atomically renaming `<id>.part` -> `<id>/model.bin`
 */
class ResumableModelDownloader(
    private val context: Context,
    val layout: ModelStorageLayout = ModelStorageLayout(context.filesDir),
    val registryMigrator: ModelRegistryMigrator = ModelRegistryMigrator(layout),
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()
) {
    val constraintGuard: NetworkConstraintGuard = NetworkConstraintGuard(context)

    fun partFile(modelId: String): File {
        layout.ensureDirectories()
        return layout.partFile(modelId)
    }

    fun finalFile(modelId: String): File {
        val dir = layout.modelDir(modelId)
        if (!dir.exists()) dir.mkdirs()
        return layout.modelFile(modelId)
    }

    fun manifestFile(modelId: String): File = layout.manifestFile(modelId)

    fun isOnWifi(): Boolean = constraintGuard.isOnWifi()

    suspend fun download(
        entry: ModelCatalogEntry,
        overrideUrl: String? = null,
        wifiOnly: Boolean,
        isCancelled: () -> Boolean,
        isPaused: () -> Boolean = { false },
        forceUpdate: Boolean = false,
        onCallCreated: ((Call) -> Unit)? = null,
        onState: (DownloadState) -> Unit
    ): DownloadState = withContext(Dispatchers.IO) {
        layout.ensureDirectories()
        val part = partFile(entry.id)
        val existingBytes = if (part.exists()) part.length() else 0L
        val effectiveUrl = overrideUrl?.trim()?.takeIf { it.isNotEmpty() } ?: entry.downloadUrl

        if (!effectiveUrl.startsWith("https://", ignoreCase = true)) {
            return@withContext DownloadState.Failed(
                message = "Only HTTPS model URLs are permitted",
                downloadedBytes = existingBytes,
                isSimulated = false
            ).also(onState)
        }

        val target = finalFile(entry.id)
        val hasPinnedHash = entry.sha256Hex.length == 64 && overrideUrl.isNullOrBlank()
        if (!forceUpdate && target.exists() && target.length() > 0L) {
            val validation = ModelManifestValidator.validate(
                file = target,
                expectedSizeBytes = if (hasPinnedHash) entry.sizeBytes else 0L,
                expectedSha256Hex = if (hasPinnedHash) entry.sha256Hex else "",
                requirePinnedHash = false
            )
            if (validation is ManifestValidationResult.Valid) {
                registryMigrator.writeManifest(entry, validation.sha256Hex, validation.sizeBytes)
                return@withContext DownloadState.Ready(
                    localPath = target.absolutePath,
                    sha256Verified = true,
                    isSimulated = false,
                    sha256Short = validation.sha256Hex.take(12),
                    fullSha256Hex = validation.sha256Hex,
                    sizeBytes = validation.sizeBytes
                ).also(onState)
            }
        }

        val remainingBytes = (entry.sizeBytes - existingBytes).coerceAtLeast(0L)
        val constraints = constraintGuard.check(
            requiredModelBytes = remainingBytes,
            wifiOnly = wifiOnly,
            availableBytes = availableStorageBytes()
        )
        if (constraints.blockingReason != null) {
            return@withContext DownloadState.Failed(
                message = constraints.blockingReason,
                downloadedBytes = existingBytes,
                isSimulated = false
            ).also(onState)
        }

        val requestBuilder = Request.Builder().url(effectiveUrl)
        if (existingBytes > 0L) {
            requestBuilder.addHeader("Range", "bytes=$existingBytes-")
        }

        val call = client.newCall(requestBuilder.build())
        onCallCreated?.invoke(call)
        try {
            call.execute().use { response ->
                val isPartial = response.code == 206
                if (response.code == 416) {
                    if (part.exists() && part.length() > 0L) {
                        val finalized = finalizePartFile(
                            entry = entry,
                            part = part,
                            target = target,
                            hasPinnedHash = hasPinnedHash,
                            expectedSizeBytes = if (hasPinnedHash) entry.sizeBytes else 0L,
                            onState = onState
                        )
                        if (finalized is DownloadState.Ready) {
                            return@withContext finalized
                        }
                        part.delete()
                    }
                    return@withContext DownloadState.Failed(
                        message = "HTTP 416: Partial file invalid and cleared — tap Retry to restart",
                        downloadedBytes = 0L,
                        isSimulated = false
                    ).also(onState)
                }

                if (response.code == 429 || response.code == 503) {
                    val retryAfterSec = parseRetryAfterSeconds(response.header("Retry-After"))
                    val msg = if (retryAfterSec != null) {
                        "HTTP ${response.code}: Server busy — retry after ${retryAfterSec}s"
                    } else {
                        "HTTP ${response.code}: Server busy — retry shortly"
                    }
                    return@withContext DownloadState.Failed(
                        message = msg,
                        downloadedBytes = existingBytes,
                        isSimulated = false
                    ).also(onState)
                }

                if (!response.isSuccessful && !isPartial) {
                    return@withContext DownloadState.Failed(
                        message = "HTTP ${response.code}: Unable to fetch model",
                        downloadedBytes = existingBytes,
                        isSimulated = false
                    ).also(onState)
                }

                val body = response.body ?: return@withContext DownloadState.Failed(
                    message = "Empty response body",
                    downloadedBytes = existingBytes,
                    isSimulated = false
                ).also(onState)

                val startOffset = if (isPartial) existingBytes else 0L
                val totalBytes = if (body.contentLength() > 0L) {
                    startOffset + body.contentLength()
                } else {
                    entry.sizeBytes
                }

                if (!isPartial && part.exists()) {
                    part.delete()
                }

                var downloaded = startOffset
                val startTimeMs = System.currentTimeMillis()
                var lastEmitMs = 0L
                val buffer = ByteArray(16 * 1024)

                RandomAccessFile(part, "rw").use { raf ->
                    if (isPartial) {
                        raf.seek(startOffset)
                    } else {
                        raf.setLength(0L)
                    }
                    body.byteStream().use { input ->
                        while (true) {
                            if (isCancelled()) {
                                part.delete()
                                return@withContext DownloadState.Idle.also(onState)
                            }
                            if (isPaused()) {
                                return@withContext DownloadState.Paused(
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    isSimulated = false
                                ).also(onState)
                            }
                            val read = input.read(buffer)
                            if (read == -1) break
                            raf.write(buffer, 0, read)
                            downloaded += read
                            val now = System.currentTimeMillis()
                            if (now - lastEmitMs >= 120L || downloaded >= totalBytes) {
                                lastEmitMs = now
                                val elapsedSec = ((now - startTimeMs) / 1000.0).coerceAtLeast(0.1)
                                val bytesPerSec = ((downloaded - startOffset) / elapsedSec).coerceAtLeast(1.0)
                                val speedMbps = bytesPerSec / (1024.0 * 1024.0)
                                val remaining = (totalBytes - downloaded).coerceAtLeast(0L)
                                val etaSec = if (remaining > 0L && bytesPerSec > 1024.0) {
                                    (remaining / bytesPerSec).toLong().coerceAtLeast(1L)
                                } else {
                                    0L
                                }
                                onState(
                                    DownloadState.Downloading(
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes,
                                        speedMbps = speedMbps,
                                        rangeSupported = isPartial,
                                        httpStatus = response.code,
                                        isSimulated = false,
                                        etaSeconds = etaSec
                                    )
                                )
                            }
                        }
                    }
                }

                finalizePartFile(
                    entry = entry,
                    part = part,
                    target = target,
                    hasPinnedHash = hasPinnedHash,
                    expectedSizeBytes = if (body.contentLength() > 0L) totalBytes else 0L,
                    onState = onState
                )
            }
        } catch (e: Exception) {
            if (isCancelled()) {
                part.delete()
                return@withContext DownloadState.Idle.also(onState)
            }
            if (isPaused()) {
                val savedBytes = part.takeIf { it.exists() }?.length() ?: existingBytes
                return@withContext DownloadState.Paused(
                    downloadedBytes = savedBytes,
                    totalBytes = entry.sizeBytes.coerceAtLeast(savedBytes),
                    isSimulated = false
                ).also(onState)
            }
            DownloadState.Failed(
                message = e.message?.take(72) ?: "Offline — model host unreachable",
                downloadedBytes = part.takeIf { it.exists() }?.length() ?: 0L,
                isSimulated = false
            ).also(onState)
        }
    }

    private fun finalizePartFile(
        entry: ModelCatalogEntry,
        part: File,
        target: File,
        hasPinnedHash: Boolean,
        expectedSizeBytes: Long,
        onState: (DownloadState) -> Unit
    ): DownloadState {
        val total = part.length()
        onState(DownloadState.Verifying(totalBytes = total, isSimulated = false))

        val validation = ModelManifestValidator.validate(
            file = part,
            expectedSizeBytes = expectedSizeBytes,
            expectedSha256Hex = if (hasPinnedHash) entry.sha256Hex else "",
            requirePinnedHash = false
        )

        return when (validation) {
            is ManifestValidationResult.Valid -> {
                moveAtomically(part, target)
                registryMigrator.writeManifest(entry, validation.sha256Hex, validation.sizeBytes)
                DownloadState.Ready(
                    localPath = target.absolutePath,
                    sha256Verified = true,
                    isSimulated = false,
                    sha256Short = validation.sha256Hex.take(12),
                    fullSha256Hex = validation.sha256Hex,
                    sizeBytes = validation.sizeBytes
                ).also(onState)
            }
            is ManifestValidationResult.UnpinnedValid -> {
                moveAtomically(part, target)
                registryMigrator.writeManifest(entry, validation.sha256Hex, validation.sizeBytes)
                DownloadState.Ready(
                    localPath = target.absolutePath,
                    sha256Verified = false,
                    isSimulated = false,
                    sha256Short = validation.sha256Hex.take(12),
                    fullSha256Hex = validation.sha256Hex,
                    sizeBytes = validation.sizeBytes
                ).also(onState)
            }
            is ManifestValidationResult.HashMismatch -> {
                part.delete()
                DownloadState.Failed(
                    message = "SHA-256 mismatch (got ${validation.actualHex.take(8)}, expected ${validation.expectedPrefix})",
                    downloadedBytes = 0L,
                    isSimulated = false
                ).also(onState)
            }
            is ManifestValidationResult.SizeMismatch -> {
                part.delete()
                DownloadState.Failed(
                    message = "Size mismatch (got ${validation.actualBytes} B, expected ${validation.expectedBytes} B)",
                    downloadedBytes = 0L,
                    isSimulated = false
                ).also(onState)
            }
            is ManifestValidationResult.Missing -> {
                DownloadState.Failed(
                    message = "Downloaded file missing before verification",
                    downloadedBytes = 0L,
                    isSimulated = false
                ).also(onState)
            }
        }
    }

    private fun moveAtomically(part: File, target: File) {
        target.parentFile?.let { if (!it.exists()) it.mkdirs() }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }
    }

    /** Deletes only the active `.part` file, preserving any already-verified `model.bin` on disk. */
    fun cancelDownload(modelId: String): Boolean {
        val deletedPart = layout.partFile(modelId).let { if (it.exists()) it.delete() else true }
        val deletedLegacyPart = layout.legacyPartFile(modelId).let { if (it.exists()) it.delete() else true }
        return deletedPart && deletedLegacyPart
    }

    fun deleteModel(modelId: String): Boolean {
        val deletedPart = cancelDownload(modelId)
        val deletedManifest = layout.manifestFile(modelId).let { if (it.exists()) it.delete() else true }
        val deletedFinal = layout.modelFile(modelId).let { if (it.exists()) it.delete() else true }
        val deletedLegacyBin = layout.legacyBinFile(modelId).let { if (it.exists()) it.delete() else true }
        layout.modelDir(modelId).let { dir ->
            if (dir.exists() && dir.listFiles().isNullOrEmpty()) dir.delete()
        }
        return deletedPart && deletedManifest && deletedFinal && deletedLegacyBin
    }

    fun inspectLocalState(entry: ModelCatalogEntry): DownloadState? {
        val target = finalFile(entry.id)
        if (target.exists() && target.length() > 0L) {
            val validation = ModelManifestValidator.validate(
                file = target,
                expectedSizeBytes = 0L,
                expectedSha256Hex = entry.sha256Hex,
                requirePinnedHash = false
            )
            return when (validation) {
                is ManifestValidationResult.Valid -> DownloadState.Ready(
                    localPath = target.absolutePath,
                    sha256Verified = true,
                    isSimulated = false,
                    sha256Short = validation.sha256Hex.take(12)
                )
                is ManifestValidationResult.UnpinnedValid -> DownloadState.Ready(
                    localPath = target.absolutePath,
                    sha256Verified = false,
                    isSimulated = false,
                    sha256Short = validation.sha256Hex.take(12)
                )
                is ManifestValidationResult.HashMismatch -> DownloadState.Failed(
                    message = "SHA-256 mismatch (${validation.actualHex.take(8)}) — re-download required",
                    downloadedBytes = target.length(),
                    isSimulated = false
                )
                is ManifestValidationResult.SizeMismatch,
                is ManifestValidationResult.Missing -> DownloadState.Failed(
                    message = "Corrupted model file — delete and retry",
                    downloadedBytes = target.length(),
                    isSimulated = false
                )
            }
        }
        val part = partFile(entry.id)
        if (part.exists() && part.length() > 0L) {
            return DownloadState.Paused(
                downloadedBytes = part.length(),
                totalBytes = entry.sizeBytes.coerceAtLeast(part.length()),
                isSimulated = false
            )
        }
        return null
    }

    /** Creates an empty valid partial marker file for explicit Simulated Demo mode only. */
    fun touchDemoPartFile(modelId: String) {
        runCatching {
            val file = partFile(modelId)
            if (!file.exists()) {
                FileOutputStream(file).use { it.write(byteArrayOf()) }
            }
        }
    }

    fun computeSha256Hex(file: File): String? = ModelManifestValidator.computeSha256Hex(file)

    fun verifySha256(file: File, expectedHex: String): Boolean {
        val actual = computeSha256Hex(file) ?: return false
        return actual.equals(expectedHex, ignoreCase = true)
    }

    fun computeDirectoryFootprintBytes(): Long {
        return layout.computeFootprintBytes()
    }

    fun availableStorageBytes(): Long {
        return runCatching {
            val stat = StatFs(context.filesDir.absolutePath)
            stat.availableBlocksLong * stat.blockSizeLong
        }.getOrDefault(0L)
    }

    companion object {
        const val MIN_STORAGE_RESERVE_BYTES: Long = 100L * 1024L * 1024L
    }
}

