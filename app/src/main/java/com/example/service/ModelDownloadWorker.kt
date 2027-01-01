package com.example.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.NegaritApplication
import com.example.R
import com.example.data.local.PersistedModelRecord
import com.example.engine.NegaritModelCatalog
import com.example.model.DownloadState
import kotlinx.coroutines.flow.Flow
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker executing large resumable model pack downloads (240–530 MB) so they
 * survive app backgrounding and process death while honoring Wi-Fi and storage constraints.
 */
class ModelDownloadWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val modelId = inputData.getString(KEY_MODEL_ID)?.takeIf { it.isNotBlank() }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Missing modelId"))
        val overrideUrl = inputData.getString(KEY_OVERRIDE_URL)
        val wifiOnly = inputData.getBoolean(KEY_WIFI_ONLY, true)
        val forceUpdate = inputData.getBoolean(KEY_FORCE_UPDATE, false)

        val app = applicationContext as? NegaritApplication
            ?: return Result.failure(workDataOf(KEY_ERROR to "Application context unavailable"))
        val container = app.container
        val entry = NegaritModelCatalog.entries.firstOrNull { it.id == modelId }
            ?: return Result.failure(workDataOf(KEY_ERROR to "Unknown modelId: $modelId"))

        ensureNotificationChannel()
        runCatching {
            setForeground(createForegroundInfo(entry.displayName, 0, indeterminate = true))
        }

        val finalState = container.downloader.download(
            entry = entry,
            overrideUrl = overrideUrl,
            wifiOnly = wifiOnly,
            isCancelled = { isStopped },
            isPaused = { isStopped },
            forceUpdate = forceUpdate,
            onState = { state ->
                when (state) {
                    is DownloadState.Downloading -> {
                        val pct = if (state.totalBytes > 0L) {
                            ((state.downloadedBytes * 100L) / state.totalBytes).toInt().coerceIn(0, 100)
                        } else 0
                        setProgressAsync(
                            workDataOf(
                                KEY_STATUS to STATUS_DOWNLOADING,
                                KEY_DOWNLOADED_BYTES to state.downloadedBytes,
                                KEY_TOTAL_BYTES to state.totalBytes,
                                KEY_SPEED_MBPS to state.speedMbps,
                                KEY_HTTP_STATUS to state.httpStatus,
                                KEY_RANGE_SUPPORTED to state.rangeSupported,
                                KEY_ETA_SECONDS to (state.etaSeconds ?: -1L)
                            )
                        )
                        runCatching {
                            setForegroundAsync(createForegroundInfo(entry.displayName, pct, indeterminate = false))
                        }
                    }
                    is DownloadState.Verifying -> {
                        setProgressAsync(
                            workDataOf(
                                KEY_STATUS to STATUS_VERIFYING,
                                KEY_TOTAL_BYTES to state.totalBytes
                            )
                        )
                        runCatching {
                            setForegroundAsync(createForegroundInfo("Verifying ${entry.displayName}", 100, indeterminate = true))
                        }
                    }
                    else -> Unit
                }
            }
        )

        val customUrl = overrideUrl.orEmpty()
        container.modelRegistryMigrator.recordState(modelId, finalState, customUrl)
        val record = when (finalState) {
            is DownloadState.Ready -> PersistedModelRecord(
                status = "ready",
                localPath = finalState.localPath,
                sha256Verified = finalState.sha256Verified,
                sha256Short = finalState.sha256Short,
                isSimulated = finalState.isSimulated,
                customUrl = customUrl
            )
            is DownloadState.Paused -> PersistedModelRecord(
                status = "paused",
                downloadedBytes = finalState.downloadedBytes,
                totalBytes = finalState.totalBytes,
                isSimulated = finalState.isSimulated,
                customUrl = customUrl
            )
            is DownloadState.Failed -> PersistedModelRecord(
                status = "failed",
                downloadedBytes = finalState.downloadedBytes,
                isSimulated = finalState.isSimulated,
                errorMessage = finalState.message,
                customUrl = customUrl
            )
            else -> PersistedModelRecord(status = "idle", customUrl = customUrl)
        }
        container.preferencesRepository.saveModelRecord(modelId, record)

        return when (finalState) {
            is DownloadState.Ready -> Result.success(
                workDataOf(
                    KEY_STATUS to STATUS_READY,
                    KEY_LOCAL_PATH to finalState.localPath,
                    KEY_SHA256_VERIFIED to finalState.sha256Verified,
                    KEY_SHA256_SHORT to finalState.sha256Short,
                    KEY_SHA256_FULL to finalState.fullSha256Hex,
                    KEY_TOTAL_BYTES to finalState.sizeBytes
                )
            )
            is DownloadState.Paused -> Result.retry()
            is DownloadState.Failed -> Result.failure(
                workDataOf(
                    KEY_STATUS to STATUS_FAILED,
                    KEY_ERROR to finalState.message,
                    KEY_DOWNLOADED_BYTES to finalState.downloadedBytes
                )
            )
            else -> Result.success()
        }
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Model Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Resumable background downloads for Negarit AI speech and SLM packs"
                setShowBadge(false)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun createForegroundInfo(title: String, percent: Int, indeterminate: Boolean): ForegroundInfo {
        val notification = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_negarit)
            .setContentTitle("Negarit AI — $title")
            .setContentText(if (indeterminate) "Checking integrity..." else "Downloading offline model ($percent%)")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(100, percent, indeterminate)
            .build()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(NOTIFICATION_ID_BASE + (title.hashCode() and 0xFF), notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(NOTIFICATION_ID_BASE + (title.hashCode() and 0xFF), notification)
        }
    }

    companion object {
        const val CHANNEL_ID = "negarit_model_downloads"
        const val NOTIFICATION_ID_BASE = 4200
        const val KEY_MODEL_ID = "model_id"
        const val KEY_OVERRIDE_URL = "override_url"
        const val KEY_WIFI_ONLY = "wifi_only"
        const val KEY_FORCE_UPDATE = "force_update"
        const val KEY_STATUS = "status"
        const val KEY_DOWNLOADED_BYTES = "downloaded_bytes"
        const val KEY_TOTAL_BYTES = "total_bytes"
        const val KEY_SPEED_MBPS = "speed_mbps"
        const val KEY_HTTP_STATUS = "http_status"
        const val KEY_RANGE_SUPPORTED = "range_supported"
        const val KEY_ETA_SECONDS = "eta_seconds"
        const val KEY_LOCAL_PATH = "local_path"
        const val KEY_SHA256_VERIFIED = "sha256_verified"
        const val KEY_SHA256_SHORT = "sha256_short"
        const val KEY_SHA256_FULL = "sha256_full"
        const val KEY_ERROR = "error"

        const val STATUS_DOWNLOADING = "downloading"
        const val STATUS_VERIFYING = "verifying"
        const val STATUS_READY = "ready"
        const val STATUS_FAILED = "failed"
    }
}

object ModelDownloadWorkScheduler {
    private fun uniqueName(modelId: String): String = "negarit_model_download_$modelId"

    fun enqueue(
        context: Context,
        modelId: String,
        overrideUrl: String?,
        wifiOnly: Boolean,
        forceUpdate: Boolean = false
    ) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED)
            .setRequiresStorageNotLow(true)
            .build()

        val request = OneTimeWorkRequestBuilder<ModelDownloadWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
            .setInputData(
                workDataOf(
                    ModelDownloadWorker.KEY_MODEL_ID to modelId,
                    ModelDownloadWorker.KEY_OVERRIDE_URL to overrideUrl.orEmpty(),
                    ModelDownloadWorker.KEY_WIFI_ONLY to wifiOnly,
                    ModelDownloadWorker.KEY_FORCE_UPDATE to forceUpdate
                )
            )
            .build()

        WorkManager.getInstance(context)
            .enqueueUniqueWork(uniqueName(modelId), ExistingWorkPolicy.REPLACE, request)
    }

    fun cancel(context: Context, modelId: String) {
        WorkManager.getInstance(context).cancelUniqueWork(uniqueName(modelId))
    }

    fun observe(context: Context, modelId: String): Flow<List<WorkInfo>> {
        return WorkManager.getInstance(context).getWorkInfosForUniqueWorkFlow(uniqueName(modelId))
    }
}
