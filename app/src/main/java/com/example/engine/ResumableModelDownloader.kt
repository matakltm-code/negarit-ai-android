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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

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
        .build(),
    private val constraintChecker: ((requiredBytes: Long, wifiOnly: Boolean, availableBytes: Long) -> DownloadConstraintStatus)? = null,
    private val allowLoopbackHttpForTest: Boolean = false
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
        val effectiveUrl = overrideUrl?.trim()?.takeIf { it.isNotEmpty() }
            ?: NegaritModelCatalog.resolveDownloadUrl(entry)

        val isHttps = effectiveUrl.startsWith("https://", ignoreCase = true)
        val isAllowedTestLoopback = allowLoopbackHttpForTest &&
            (effectiveUrl.startsWith("http://127.0.0.1:", ignoreCase = true) ||
                effectiveUrl.startsWith("http://localhost:", ignoreCase = true))
        if (!isHttps && !isAllowedTestLoopback) {
            return@withContext DownloadState.Failed(
                message = "Only HTTPS model URLs are permitted",
                downloadedBytes = existingBytes,
                isSimulated = false
            ).also(onState)
        }

        if (!isAllowedTestLoopback && NegaritModelCatalog.isPlaceholderUrl(effectiveUrl)) {
            return@withContext DownloadState.Failed(
                message = "No live HTTPS host configured — tap Set HTTPS URL or enable Simulated Demo",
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
        val constraints = constraintChecker?.invoke(remainingBytes, wifiOnly, availableStorageBytes())
            ?: constraintGuard.check(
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
                message = formatDownloadError(e, effectiveUrl),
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
            requirePinnedHash = false,
            ed25519SignatureBase64 = entry.ed25519SignatureBase64,
            ed25519PublicKeyBase64 = entry.ed25519PublicKeyBase64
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
            is ManifestValidationResult.SignatureMismatch -> {
                part.delete()
                DownloadState.Failed(
                    message = "Signature rejected: ${validation.reason}",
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
                requirePinnedHash = false,
                ed25519SignatureBase64 = entry.ed25519SignatureBase64,
                ed25519PublicKeyBase64 = entry.ed25519PublicKeyBase64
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
                is ManifestValidationResult.SignatureMismatch -> DownloadState.Failed(
                    message = "Signature rejected: ${validation.reason}",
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

        fun formatDownloadError(error: Exception, url: String): String {
            val host = NegaritModelCatalog.extractHost(url) ?: "model host"
            return when (error) {
                is UnknownHostException -> "Cannot reach $host — check internet connection or verify URL"
                is SocketTimeoutException -> "Connection to $host timed out — tap Retry to resume"
                is ConnectException -> "Connection refused by $host — verify URL or retry later"
                is SSLException -> "Secure HTTPS handshake failed with $host — check certificate or clock"
                is IOException -> {
                    val detail = error.message?.trim()?.takeIf { it.isNotEmpty() }?.take(64)
                    if (detail != null) "Network error: $detail" else "Network error connecting to $host"
                }
                else -> error.message?.trim()?.takeIf { it.isNotEmpty() }?.take(72)
                    ?: "Download failed — check connection and retry"
            }
        }
    }
}

