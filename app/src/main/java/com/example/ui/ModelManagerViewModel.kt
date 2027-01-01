package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.data.local.PersistedModelRecord
import com.example.engine.DeterministicPlanner
import com.example.engine.ManifestValidationResult
import com.example.engine.ModelManifestValidator
import com.example.engine.ModelReconciliationReport
import com.example.engine.ModelRegistryMigrator
import com.example.engine.NegaritModelCatalog
import com.example.model.DownloadState
import com.example.model.FeatureGateState
import com.example.model.ModelCatalogEntry
import com.example.model.UserPreferences
import com.example.service.ModelDownloadWorkScheduler
import com.example.service.ModelDownloadWorker
import androidx.work.WorkInfo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.Call
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

data class ModelManagerUiState(
    val catalog: List<ModelCatalogEntry> = NegaritModelCatalog.entries,
    val states: Map<String, DownloadState> = emptyMap(),
    val customUrls: Map<String, String> = emptyMap(),
    val simulatedDemoMode: Boolean = true,
    val asrTestStatus: String = "Simulated • ~38ms latency estimate",
    val isTestingAsr: Boolean = false,
    val modelFeedback: String? = null,
    val freeStorageLabel: String = "Checking...",
    val reusedModelBytes: Long = 0L,
    val lastReconcileSummary: String = "Reconciling...",
    val lastReconcileTrigger: String = "APP_STARTUP",
    val storageRootLabel: String = "filesDir/negarit_models/",
    val playgroundInput: String = "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው",
    val playgroundOutputJson: String = """{ "intent": "SEND_SMS", "contact": "Elsa", "body": "ሰላም ነው", "tier": 1 }"""
) {
    val totalFootprintMb: Int
        get() = catalog
            .filter { it.isAvailable && states[it.id] is DownloadState.Ready }
            .sumOf { (it.sizeBytes / (1024L * 1024L)).toInt() }

    val totalAvailableCatalogMb: Int
        get() = catalog
            .filter { it.isAvailable }
            .sumOf { (it.sizeBytes / (1024L * 1024L)).toInt() }
}

/**
 * Focused ViewModel managing per-model download state machines (Pause/Resume/Cancel/Retry/Delete),
 * update-safe registry reconciliation, SHA-256 verification, and Local Intent Playground.
 */
class ModelManagerViewModel(
    private val container: AppContainer,
    private val preferencesProvider: () -> UserPreferences,
    private val featureGatesProvider: () -> FeatureGateState,
    private val onEmitSnackbar: (String) -> Unit,
    externalScope: CoroutineScope? = null
) : ViewModel() {

    private val scope: CoroutineScope = externalScope ?: viewModelScope

    private val _modelState = MutableStateFlow(ModelManagerUiState())
    val modelState: StateFlow<ModelManagerUiState> = _modelState.asStateFlow()

    private val downloadJobs = mutableMapOf<String, Job>()
    private val workObserverJobs = mutableMapOf<String, Job>()
    private val activeCalls = mutableMapOf<String, Call>()
    private val pauseFlags = mutableMapOf<String, AtomicBoolean>()
    private val cancelFlags = mutableMapOf<String, AtomicBoolean>()

    init {
        scope.launch { hydrateModelState() }
        scope.launch {
            container.reconciliationReport.collect { report ->
                if (report != null) {
                    applyReconciliationReport(report)
                }
            }
        }
    }

    private suspend fun hydrateModelState() {
        val simulatedMode = container.preferencesRepository.getSimulatedDemoModels()
        val report = container.reconciliationReport.value
            ?: container.reconcileModelRegistry(ModelRegistryMigrator.TRIGGER_STARTUP)
        _modelState.update { it.copy(simulatedDemoMode = simulatedMode) }
        applyReconciliationReport(report, simulatedModeOverride = simulatedMode)
    }

    private fun applyReconciliationReport(
        report: ModelReconciliationReport,
        simulatedModeOverride: Boolean? = null
    ) {
        val stalePlaceholderIds = mutableListOf<String>()
        _modelState.update { current ->
            val mergedStates = current.states.toMutableMap()
            report.statesByModelId.forEach { (id, state) ->
                val existing = mergedStates[id]
                if (existing !is DownloadState.Downloading && existing !is DownloadState.Verifying) {
                    if (state is DownloadState.Failed && NegaritModelCatalog.isStalePlaceholderError(state.message)) {
                        mergedStates[id] = DownloadState.Idle
                        stalePlaceholderIds.add(id)
                    } else {
                        mergedStates[id] = state
                    }
                }
            }
            current.copy(
                simulatedDemoMode = simulatedModeOverride ?: current.simulatedDemoMode,
                customUrls = current.customUrls + report.customUrls,
                states = mergedStates,
                reusedModelBytes = report.totalReusedBytes,
                lastReconcileSummary = report.summaryMessage,
                lastReconcileTrigger = report.trigger,
                freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes())
            )
        }
        if (stalePlaceholderIds.isNotEmpty()) {
            scope.launch {
                stalePlaceholderIds.forEach { modelId ->
                    val preservedUrl = report.customUrls[modelId]
                        ?: _modelState.value.customUrls[modelId].orEmpty()
                    container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
                    container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
                }
            }
        }
    }

    private fun formatFreeStorage(bytes: Long): String {
        if (bytes <= 0L) return "Unknown"
        val gb = bytes / (1024.0 * 1024.0 * 1024.0)
        return if (gb >= 1.0) {
            String.format(Locale.US, "%.1f GB Free", gb)
        } else {
            String.format(Locale.US, "%.0f MB Free", bytes / (1024.0 * 1024.0))
        }
    }

    fun setSimulatedDemoMode(enabled: Boolean) {
        scope.launch {
            container.preferencesRepository.setSimulatedDemoModels(enabled)
            val clearedIds = mutableListOf<String>()
            _modelState.update { current ->
                val updatedStates = if (enabled) {
                    current.states.mapValues { (id, st) ->
                        if (st is DownloadState.Failed && NegaritModelCatalog.isStalePlaceholderError(st.message)) {
                            clearedIds.add(id)
                            DownloadState.Idle
                        } else {
                            st
                        }
                    }
                } else {
                    current.states
                }
                val hasAnyLive = NegaritModelCatalog.hasConfiguredLiveBaseUrl() || current.customUrls.isNotEmpty()
                current.copy(
                    simulatedDemoMode = enabled,
                    states = updatedStates,
                    modelFeedback = when {
                        enabled -> "Simulated Demo enabled — downloads run offline without hitting remote URLs."
                        hasAnyLive -> "Live HTTPS mode enabled — uses OkHttp Range (206/200) and SHA-256 verification."
                        else -> "Live HTTPS mode enabled — tap Set HTTPS URL on a model card to configure a direct download link."
                    }
                )
            }
            if (clearedIds.isNotEmpty()) {
                clearedIds.forEach { modelId ->
                    val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
                    container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
                    container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
                }
            }
        }
    }

    fun dismissModelFeedback() {
        _modelState.update { it.copy(modelFeedback = null) }
    }

    fun updateCustomModelUrl(modelId: String, url: String, startDownloadAfterSave: Boolean = false) {
        val cleaned = url.trim()
        val validationError = NegaritModelCatalog.validateCustomHttpsUrl(cleaned)
        if (validationError != null) {
            _modelState.update { it.copy(modelFeedback = validationError) }
            return
        }
        scope.launch {
            container.modelRegistryMigrator.updateCustomUrl(modelId, cleaned)
            val existing = container.preferencesRepository.loadModelRecords()[modelId]
            val shouldResetFailure = existing?.status == "failed"
            val updatedRecord = (existing ?: PersistedModelRecord(status = "idle")).copy(
                status = if (shouldResetFailure) "idle" else (existing?.status ?: "idle"),
                errorMessage = if (shouldResetFailure) "" else (existing?.errorMessage ?: ""),
                customUrl = cleaned
            )
            container.preferencesRepository.saveModelRecord(modelId, updatedRecord)
            _modelState.update { state ->
                val updatedUrls = if (cleaned.isEmpty()) {
                    state.customUrls - modelId
                } else {
                    state.customUrls + (modelId to cleaned)
                }
                val updatedStates = if (state.states[modelId] is DownloadState.Failed) {
                    state.states + (modelId to DownloadState.Idle)
                } else {
                    state.states
                }
                state.copy(
                    customUrls = updatedUrls,
                    states = updatedStates,
                    modelFeedback = if (cleaned.isEmpty()) {
                        "Cleared custom URL. Add a live HTTPS endpoint or turn on Simulated Demo."
                    } else {
                        "Saved HTTPS endpoint for $modelId — ready to download."
                    }
                )
            }
            if (startDownloadAfterSave && cleaned.isNotEmpty()) {
                val entry = _modelState.value.catalog.firstOrNull { it.id == modelId }
                if (entry != null && entry.isAvailable) {
                    startRealDownload(entry, cleaned, preferencesProvider().wifiOnlyDownload)
                }
            }
        }
    }

    fun runAsrSelfTest() {
        if (_modelState.value.isTestingAsr) return
        _modelState.update { it.copy(isTestingAsr = true, asrTestStatus = "Running simulated TinyASR test...") }
        scope.launch {
            val result = container.asrEngine.runSelfTest()
            val pct = String.format(Locale.US, "%.1f", result.confidence * 100f)
            _modelState.update {
                it.copy(
                    isTestingAsr = false,
                    asrTestStatus = if (result.isSimulated) {
                        "Simulated: ${result.latencyMs}ms • \"${result.text}\" ($pct%)"
                    } else {
                        "Live ASR: ${result.latencyMs}ms • \"${result.text}\" ($pct%)"
                    }
                )
            }
        }
    }

    fun toggleModelDownload(modelId: String) {
        val current = _modelState.value.states[modelId] ?: DownloadState.Idle
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        if (!entry.isAvailable || current is DownloadState.Ready || current is DownloadState.Verifying) return

        if (current is DownloadState.Downloading) {
            pauseModelDownload(modelId, current)
            return
        }

        val wifiOnly = preferencesProvider().wifiOnlyDownload
        val isSimulated = _modelState.value.simulatedDemoMode
        val customUrl = _modelState.value.customUrls[modelId]

        if (!isSimulated) {
            startRealDownload(entry, customUrl, wifiOnly)
        } else {
            startSimulatedDownload(entry, current, wifiOnly)
        }
    }

    private fun pauseModelDownload(modelId: String, current: DownloadState.Downloading) {
        pauseFlags[modelId]?.set(true)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        workObserverJobs.remove(modelId)?.cancel()
        if (!current.isSimulated) {
            runCatching { ModelDownloadWorkScheduler.cancel(container.appContext, modelId) }
        }
        val diskBytes = if (current.isSimulated) {
            current.downloadedBytes
        } else {
            container.downloader.partFile(modelId).takeIf { it.exists() }?.length() ?: current.downloadedBytes
        }
        val paused = DownloadState.Paused(
            downloadedBytes = diskBytes.coerceIn(0L, current.totalBytes.coerceAtLeast(diskBytes)),
            totalBytes = current.totalBytes,
            isSimulated = current.isSimulated
        )
        _modelState.update { state ->
            state.copy(
                states = state.states + (modelId to paused),
                modelFeedback = "Paused $modelId — .part file preserved for Resume."
            )
        }
        scope.launch { persistModelState(modelId, paused) }
    }

    /** Aborts the active OkHttp call/WorkManager job and deletes only `.part`, preserving any verified `model.bin`. */
    fun cancelModelDownload(modelId: String) {
        cancelFlags[modelId]?.set(true)
        pauseFlags[modelId]?.set(false)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        workObserverJobs.remove(modelId)?.cancel()
        runCatching { ModelDownloadWorkScheduler.cancel(container.appContext, modelId) }
        scope.launch {
            container.downloader.cancelDownload(modelId)
            val existingBin = container.modelLayout.modelFile(modelId)
            if (existingBin.exists() && existingBin.length() > 0L) {
                val report = container.reconcileModelRegistry(ModelRegistryMigrator.TRIGGER_MANUAL)
                applyReconciliationReport(report)
                _modelState.update {
                    it.copy(modelFeedback = "Cancelled update download for $modelId — existing verified model preserved.")
                }
            } else {
                val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
                container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
                container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (modelId to DownloadState.Idle),
                        freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                        modelFeedback = "Cancelled $modelId — partial file deleted and reset to Idle."
                    )
                }
            }
        }
    }

    fun keepExistingModel(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        val current = _modelState.value.states[modelId] as? DownloadState.Ready ?: return
        scope.launch {
            container.modelRegistryMigrator.markKeepExisting(modelId, entry.sha256Hex)
            val updated = current.copy(updateAvailableForSha256 = null)
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to updated),
                    modelFeedback = "Keeping verified local ${entry.displayName} — no re-download needed."
                )
            }
        }
    }

    fun updateModelToLatest(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        if (_modelState.value.simulatedDemoMode) {
            onEmitSnackbar("Turn off Simulated Demo Mode to download the updated model pack.")
            return
        }
        startRealDownload(entry, _modelState.value.customUrls[modelId], preferencesProvider().wifiOnlyDownload, forceUpdate = true)
    }

    private fun startRealDownload(
        entry: ModelCatalogEntry,
        customUrl: String?,
        wifiOnly: Boolean,
        forceUpdate: Boolean = false
    ) {
        if (!NegaritModelCatalog.hasUsableDownloadUrl(entry, customUrl)) {
            _modelState.update {
                it.copy(
                    modelFeedback = "No live HTTPS URL configured for ${entry.displayName}. Tap Set HTTPS URL to enter a direct link, or enable Simulated Demo."
                )
            }
            return
        }

        val cancelFlag = AtomicBoolean(false)
        val pauseFlag = AtomicBoolean(false)
        cancelFlags[entry.id] = cancelFlag
        pauseFlags[entry.id] = pauseFlag
        activeCalls.remove(entry.id)?.cancel()
        downloadJobs.remove(entry.id)?.cancel()
        workObserverJobs.remove(entry.id)?.cancel()
        _modelState.update { it.copy(modelFeedback = null) }

        val scheduledWithWorkManager = runCatching {
            ModelDownloadWorkScheduler.enqueue(
                context = container.appContext,
                modelId = entry.id,
                overrideUrl = customUrl,
                wifiOnly = wifiOnly,
                forceUpdate = forceUpdate
            )
            true
        }.getOrDefault(false)

        if (scheduledWithWorkManager) {
            _modelState.update { state ->
                val prevBytes = (state.states[entry.id] as? DownloadState.Paused)?.downloadedBytes ?: 0L
                state.copy(
                    states = state.states + (
                        entry.id to DownloadState.Downloading(
                            downloadedBytes = prevBytes,
                            totalBytes = entry.sizeBytes,
                            speedMbps = 0.0,
                            rangeSupported = true,
                            httpStatus = 206,
                            isSimulated = false
                        )
                    ),
                    modelFeedback = "Scheduled background download for ${entry.displayName} (survives app backgrounding)."
                )
            }
            observeWorkManagerDownload(entry)
            return
        }

        downloadJobs[entry.id] = scope.launch {
            val result = container.downloader.download(
                entry = entry,
                overrideUrl = customUrl,
                wifiOnly = wifiOnly,
                isCancelled = { cancelFlag.get() },
                isPaused = { pauseFlag.get() },
                forceUpdate = forceUpdate,
                onCallCreated = { call -> activeCalls[entry.id] = call },
                onState = { newState ->
                    if (!cancelFlag.get()) {
                        _modelState.update { state -> state.copy(states = state.states + (entry.id to newState)) }
                    }
                }
            )
            activeCalls.remove(entry.id)
            if (cancelFlag.get() || result is DownloadState.Idle) {
                val preservedUrl = _modelState.value.customUrls[entry.id].orEmpty()
                container.preferencesRepository.removeModelRecord(entry.id, preserveCustomUrl = preservedUrl)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (entry.id to DownloadState.Idle),
                        freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes())
                    )
                }
                return@launch
            }
            persistModelState(entry.id, result)
            _modelState.update { state ->
                state.copy(
                    freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                    modelFeedback = when (result) {
                        is DownloadState.Failed -> formatFailureBanner(result.message)
                        is DownloadState.Ready -> "Validated & moved atomically (SHA-256: ${result.sha256Short})."
                        else -> state.modelFeedback
                    }
                )
            }
        }
    }

    private fun observeWorkManagerDownload(entry: ModelCatalogEntry) {
        workObserverJobs[entry.id]?.cancel()
        workObserverJobs[entry.id] = scope.launch {
            runCatching {
                ModelDownloadWorkScheduler.observe(container.appContext, entry.id).collect { infos ->
                    val info = infos.firstOrNull() ?: return@collect
                    when (info.state) {
                        WorkInfo.State.RUNNING -> {
                            val status = info.progress.getString(ModelDownloadWorker.KEY_STATUS)
                            val total = info.progress.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, entry.sizeBytes)
                            val nextState = if (status == ModelDownloadWorker.STATUS_VERIFYING) {
                                DownloadState.Verifying(totalBytes = total, isSimulated = false)
                            } else {
                                val downloaded = info.progress.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                                val speed = info.progress.getDouble(ModelDownloadWorker.KEY_SPEED_MBPS, 0.0)
                                val http = info.progress.getInt(ModelDownloadWorker.KEY_HTTP_STATUS, 206)
                                val range = info.progress.getBoolean(ModelDownloadWorker.KEY_RANGE_SUPPORTED, true)
                                val eta = info.progress.getLong(ModelDownloadWorker.KEY_ETA_SECONDS, -1L).takeIf { it > 0L }
                                DownloadState.Downloading(
                                    downloadedBytes = downloaded,
                                    totalBytes = total,
                                    speedMbps = speed,
                                    rangeSupported = range,
                                    httpStatus = http,
                                    isSimulated = false,
                                    etaSeconds = eta
                                )
                            }
                            _modelState.update { it.copy(states = it.states + (entry.id to nextState)) }
                        }
                        WorkInfo.State.SUCCEEDED -> {
                            val shaShort = info.outputData.getString(ModelDownloadWorker.KEY_SHA256_SHORT).orEmpty()
                            val shaFull = info.outputData.getString(ModelDownloadWorker.KEY_SHA256_FULL).orEmpty()
                            val verified = info.outputData.getBoolean(ModelDownloadWorker.KEY_SHA256_VERIFIED, false)
                            val path = info.outputData.getString(ModelDownloadWorker.KEY_LOCAL_PATH).orEmpty()
                            val total = info.outputData.getLong(ModelDownloadWorker.KEY_TOTAL_BYTES, entry.sizeBytes)
                            if (path.isNotBlank()) {
                                _modelState.update { state ->
                                    state.copy(
                                        states = state.states + (
                                            entry.id to DownloadState.Ready(
                                                localPath = path,
                                                sha256Verified = verified,
                                                isSimulated = false,
                                                sha256Short = shaShort,
                                                fullSha256Hex = shaFull,
                                                sizeBytes = total
                                            )
                                        ),
                                        freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                                        modelFeedback = "Validated & moved atomically (SHA-256: $shaShort)."
                                    )
                                }
                            }
                        }
                        WorkInfo.State.FAILED -> {
                            val errorMsg = info.outputData.getString(ModelDownloadWorker.KEY_ERROR) ?: "Download failed"
                            val bytes = info.outputData.getLong(ModelDownloadWorker.KEY_DOWNLOADED_BYTES, 0L)
                            _modelState.update { state ->
                                state.copy(
                                    states = state.states + (entry.id to DownloadState.Failed(errorMsg, bytes, isSimulated = false)),
                                    freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                                    modelFeedback = formatFailureBanner(errorMsg)
                                )
                            }
                        }
                        else -> Unit
                    }
                }
            }
        }
    }

    private fun startSimulatedDownload(entry: ModelCatalogEntry, current: DownloadState, wifiOnly: Boolean) {
        if (wifiOnly && !container.downloader.isOnWifi()) {
            val existing = (current as? DownloadState.Paused)?.downloadedBytes ?: 0L
            val failed = DownloadState.Failed("Connect to Wi-Fi or disable Wi-Fi only", existing, isSimulated = true)
            _modelState.update { state -> state.copy(states = state.states + (entry.id to failed)) }
            scope.launch { persistModelState(entry.id, failed) }
            return
        }

        val cancelFlag = AtomicBoolean(false)
        val pauseFlag = AtomicBoolean(false)
        cancelFlags[entry.id] = cancelFlag
        pauseFlags[entry.id] = pauseFlag

        val total = entry.sizeBytes
        var downloaded = when (current) {
            is DownloadState.Paused -> current.downloadedBytes
            is DownloadState.Failed -> current.downloadedBytes
            else -> 0L
        }
        container.downloader.touchDemoPartFile(entry.id)

        downloadJobs.remove(entry.id)?.cancel()
        downloadJobs[entry.id] = scope.launch {
            val stepBytes = (total * 7L) / 100L
            val simSpeedMbps = if (entry.id == "gemma_3_1b_it_litert") 8.4 else 5.2
            while (downloaded < total) {
                if (cancelFlag.get() || pauseFlag.get()) return@launch
                downloaded = (downloaded + stepBytes).coerceAtMost(total)
                val remainingMb = ((total - downloaded).coerceAtLeast(0L)) / (1024.0 * 1024.0)
                val etaSec = (remainingMb / simSpeedMbps).toLong().coerceAtLeast(if (downloaded < total) 1L else 0L)
                _modelState.update { state ->
                    state.copy(
                        states = state.states + (
                            entry.id to DownloadState.Downloading(
                                downloadedBytes = downloaded,
                                totalBytes = total,
                                speedMbps = simSpeedMbps,
                                rangeSupported = true,
                                httpStatus = 206,
                                isSimulated = true,
                                etaSeconds = etaSec
                            )
                        )
                    )
                }
                delay(200)
            }
            if (cancelFlag.get() || pauseFlag.get()) return@launch
            _modelState.update { state ->
                state.copy(states = state.states + (entry.id to DownloadState.Verifying(total, isSimulated = true)))
            }
            delay(400)
            if (cancelFlag.get() || pauseFlag.get()) return@launch
            val ready = DownloadState.Ready(
                localPath = "simulated/${entry.id}.bin",
                sha256Verified = false,
                latencyMs = if (entry.id == "gemma_3_1b_it_litert") 260 else 115,
                isSimulated = true,
                sha256Short = "simulated"
            )
            _modelState.update { state ->
                state.copy(
                    states = state.states + (entry.id to ready),
                    modelFeedback = "${entry.displayName} simulated ready. Switch off Simulated Demo to run real OkHttp download."
                )
            }
            persistModelState(entry.id, ready)
        }
    }

    fun testSlmModel(modelId: String) {
        val sample = if (modelId == "gemma_3_1b_it_litert") "ማንቂያ ሰዓት 12፡30 አድርግ" else "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው"
        applyPlaygroundSample(sample)
        onEmitSnackbar("Tested $modelId in Local Intent Playground.")
    }

    fun deleteModel(modelId: String) {
        cancelFlags[modelId]?.set(true)
        pauseFlags[modelId]?.set(false)
        activeCalls.remove(modelId)?.cancel()
        downloadJobs.remove(modelId)?.cancel()
        scope.launch {
            container.downloader.deleteModel(modelId)
            val preservedUrl = _modelState.value.customUrls[modelId].orEmpty()
            container.modelRegistryMigrator.removeEntry(modelId, preserveCustomUrl = preservedUrl)
            container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = preservedUrl)
            val report = container.reconcileModelRegistry(ModelRegistryMigrator.TRIGGER_MANUAL)
            _modelState.update { state ->
                state.copy(
                    states = state.states + (modelId to DownloadState.Idle),
                    reusedModelBytes = report.totalReusedBytes,
                    lastReconcileSummary = report.summaryMessage,
                    freeStorageLabel = formatFreeStorage(container.downloader.availableStorageBytes()),
                    modelFeedback = "Deleted local files for $modelId."
                )
            }
        }
    }

    fun reverifyModel(modelId: String) {
        val entry = _modelState.value.catalog.firstOrNull { it.id == modelId } ?: return
        val current = _modelState.value.states[modelId]
        scope.launch {
            val file = container.downloader.finalFile(modelId)
            if (current is DownloadState.Ready && current.isSimulated && !file.exists()) {
                _modelState.update {
                    it.copy(modelFeedback = "${entry.displayName} is a Simulated Demo pack — no .bin file on disk to hash.")
                }
                return@launch
            }
            _modelState.update { state ->
                state.copy(states = state.states + (modelId to DownloadState.Verifying(file.length(), isSimulated = false)))
            }
            val hasPinned = entry.sha256Hex.length == 64 && _modelState.value.customUrls[modelId].isNullOrBlank()
            val validation = ModelManifestValidator.validate(
                file = file,
                expectedSizeBytes = 0L,
                expectedSha256Hex = if (hasPinned) entry.sha256Hex else "",
                requirePinnedHash = false,
                ed25519SignatureBase64 = entry.ed25519SignatureBase64,
                ed25519PublicKeyBase64 = entry.ed25519PublicKeyBase64
            )
            when (validation) {
                is ManifestValidationResult.Valid, is ManifestValidationResult.UnpinnedValid -> {
                    val isPinnedOk = validation is ManifestValidationResult.Valid
                    val edOk = (validation as? ManifestValidationResult.Valid)?.ed25519Verified == true
                    val hash = if (validation is ManifestValidationResult.Valid) validation.sha256Hex else (validation as ManifestValidationResult.UnpinnedValid).sha256Hex
                    val ready = DownloadState.Ready(
                        localPath = file.absolutePath,
                        sha256Verified = isPinnedOk,
                        isSimulated = false,
                        sha256Short = hash.take(12),
                        fullSha256Hex = hash,
                        sizeBytes = file.length()
                    )
                    _modelState.update { state ->
                        state.copy(
                            states = state.states + (modelId to ready),
                            modelFeedback = when {
                                edOk -> "SHA-256 & Ed25519 signature verified ✓ (${hash.take(12)}...)"
                                isPinnedOk -> "SHA-256 verified ✓ (${hash.take(12)}...)"
                                else -> "Computed SHA-256: ${hash.take(12)}... (no pinned hash for custom URL)"
                            }
                        )
                    }
                    persistModelState(modelId, ready)
                }
                is ManifestValidationResult.HashMismatch -> {
                    val failed = DownloadState.Failed("SHA-256 mismatch (${validation.actualHex.take(8)})", file.length())
                    _modelState.update { it.copy(states = it.states + (modelId to failed), modelFeedback = "SHA-256 mismatch detected! Delete and re-download ${entry.displayName}.") }
                    persistModelState(modelId, failed)
                }
                is ManifestValidationResult.SignatureMismatch -> {
                    val failed = DownloadState.Failed("Signature invalid: ${validation.reason}", file.length())
                    _modelState.update { it.copy(states = it.states + (modelId to failed), modelFeedback = "Ed25519 signature verification failed for ${entry.displayName}.") }
                    persistModelState(modelId, failed)
                }
                is ManifestValidationResult.SizeMismatch -> {
                    val failed = DownloadState.Failed("Empty or corrupted file", file.length())
                    _modelState.update { it.copy(states = it.states + (modelId to failed), modelFeedback = "Model file appears corrupted or empty. Delete and retry.") }
                    persistModelState(modelId, failed)
                }
                is ManifestValidationResult.Missing -> {
                    _modelState.update { it.copy(states = it.states + (modelId to DownloadState.Idle), modelFeedback = "Weight file not found on disk. Resetting state to Idle.") }
                    container.preferencesRepository.removeModelRecord(modelId, preserveCustomUrl = _modelState.value.customUrls[modelId].orEmpty())
                }
            }
        }
    }

    private suspend fun persistModelState(modelId: String, state: DownloadState) {
        val customUrl = _modelState.value.customUrls[modelId].orEmpty()
        container.modelRegistryMigrator.recordState(modelId, state, customUrl)
        val record = when (state) {
            is DownloadState.Ready -> PersistedModelRecord("ready", localPath = state.localPath, sha256Verified = state.sha256Verified, sha256Short = state.sha256Short, isSimulated = state.isSimulated, customUrl = customUrl)
            is DownloadState.Paused -> PersistedModelRecord("paused", downloadedBytes = state.downloadedBytes, totalBytes = state.totalBytes, isSimulated = state.isSimulated, customUrl = customUrl)
            is DownloadState.Failed -> PersistedModelRecord("failed", downloadedBytes = state.downloadedBytes, isSimulated = state.isSimulated, errorMessage = state.message, customUrl = customUrl)
            else -> PersistedModelRecord("idle", customUrl = customUrl)
        }
        container.preferencesRepository.saveModelRecord(modelId, record)
    }

    fun updatePlaygroundInput(value: String) {
        _modelState.update { it.copy(playgroundInput = value) }
    }

    fun applyPlaygroundSample(prompt: String) {
        _modelState.update { it.copy(playgroundInput = prompt) }
        runIntentPlayground()
    }

    fun runIntentPlayground() {
        scope.launch {
            val text = _modelState.value.playgroundInput
            val tier1 = DeterministicPlanner.parseOrNull(text)
            val output = when {
                tier1 != null -> tier1.toJsonString()
                featureGatesProvider().isSlmReady -> container.slmPlanner.plan(text).toJsonString()
                else -> """{ "intent": "UNMATCHED", "tier": 2, "slmStatus": "LOCKED", "hint": "Download Gemma 3 270M or 1B-IT in Models" }"""
            }
            _modelState.update { it.copy(playgroundOutputJson = output) }
        }
    }

    private fun formatFailureBanner(message: String): String {
        val trimmed = message.trim()
        return if (trimmed.contains("Simulated Demo", ignoreCase = true) ||
            trimmed.contains("Set HTTPS URL", ignoreCase = true)
        ) {
            trimmed
        } else {
            "$trimmed. Verify the HTTPS URL or turn on Simulated Demo."
        }
    }

    fun release() {
        cancelFlags.values.forEach { it.set(true) }
        activeCalls.values.forEach { it.cancel() }
        downloadJobs.values.forEach { it.cancel() }
        workObserverJobs.values.forEach { it.cancel() }
    }

    override fun onCleared() {
        release()
        super.onCleared()
    }
}
