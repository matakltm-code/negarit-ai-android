package com.example

import android.app.Activity
import android.app.Application
import android.content.ComponentCallbacks2
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import com.example.data.local.HistoryRepository
import com.example.data.local.NegaritDatabase
import com.example.data.local.NegaritPreferencesRepository
import com.example.engine.ActionExecutor
import com.example.engine.AsrController
import com.example.engine.AsrEngine
import com.example.engine.AudioCaptureManager
import com.example.engine.ContactLookupRepository
import com.example.engine.ExecutionOutcome
import com.example.engine.LocalRuleSlmPlanner
import com.example.engine.ModelReconciliationReport
import com.example.engine.ModelRegistryEntry
import com.example.engine.ModelRegistryMigrator
import com.example.engine.ModelStorageLayout
import com.example.engine.NegaritModelCatalog
import com.example.engine.ResumableModelDownloader
import com.example.engine.SimulatedTinyAsrEngine
import com.example.engine.SlmPlanner
import com.example.engine.TtsFeedbackManager
import com.example.service.NegaritOverlayService
import com.example.service.NegaritVoiceService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class AppContainer(private val application: Application) {
    val appContext: Application = application
    val database: NegaritDatabase = NegaritDatabase.getInstance(application)
    val historyRepository: HistoryRepository = HistoryRepository(
        commandDao = database.voiceCommandDao(),
        noteDao = database.localNoteDao()
    )
    val preferencesRepository: NegaritPreferencesRepository = NegaritPreferencesRepository(application)
    val modelLayout: ModelStorageLayout = ModelStorageLayout(application.filesDir)
    val modelRegistryMigrator: ModelRegistryMigrator = ModelRegistryMigrator(modelLayout)
    val downloader: ResumableModelDownloader = ResumableModelDownloader(
        context = application,
        layout = modelLayout,
        registryMigrator = modelRegistryMigrator
    )
    val audioCaptureManager: AudioCaptureManager = AudioCaptureManager(application)
    val asrEngine: AsrEngine = SimulatedTinyAsrEngine()
    val asrController: AsrController = AsrController(
        context = application,
        nativeEngine = asrEngine,
        pcmRecorder = audioCaptureManager
    )
    val slmPlanner: SlmPlanner = LocalRuleSlmPlanner()
    val contactLookupRepository: ContactLookupRepository = ContactLookupRepository(application)
    val ttsManager: TtsFeedbackManager = TtsFeedbackManager(application)
    val actionExecutor: ActionExecutor = ActionExecutor(application, ttsManager)

    val isVoiceServiceRunning: StateFlow<Boolean> = NegaritVoiceService.isRunning
    val isOverlayServiceRunning: StateFlow<Boolean> = NegaritOverlayService.isRunning

    private val _reconciliationReport = MutableStateFlow<ModelReconciliationReport?>(null)
    val reconciliationReport: StateFlow<ModelReconciliationReport?> = _reconciliationReport.asStateFlow()

    fun currentAppVersionCode(): Long {
        return runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                application.packageManager.getPackageInfo(
                    application.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                application.packageManager.getPackageInfo(application.packageName, 0)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else {
                @Suppress("DEPRECATION")
                info.versionCode.toLong()
            }
        }.getOrDefault(1L)
    }

    /**
     * Reconciles `filesDir/negarit_models/registry.json` against actual files on disk
     * without ever deleting or resetting downloaded models or paused `.part` downloads.
     */
    suspend fun reconcileModelRegistry(trigger: String): ModelReconciliationReport =
        withContext(Dispatchers.IO) {
            val simulatedDemo = runCatching { preferencesRepository.getSimulatedDemoModels() }.getOrDefault(true)
            val legacyDataStore = runCatching { preferencesRepository.loadModelRecords() }
                .getOrDefault(emptyMap())
                .mapValues { (id, rec) ->
                    ModelRegistryEntry(
                        modelId = id,
                        status = rec.status,
                        localPath = rec.localPath,
                        sha256Short = rec.sha256Short,
                        downloadedBytes = rec.downloadedBytes,
                        totalBytes = rec.totalBytes,
                        sha256Verified = rec.sha256Verified,
                        isSimulated = rec.isSimulated,
                        errorMessage = rec.errorMessage,
                        customUrl = rec.customUrl
                    )
                }
            val report = modelRegistryMigrator.reconcile(
                catalog = NegaritModelCatalog.entries,
                currentAppVersionCode = currentAppVersionCode(),
                trigger = trigger,
                simulatedDemoMode = simulatedDemo,
                fallbackLegacyRecords = legacyDataStore
            )
            _reconciliationReport.value = report
            report
        }

    fun startVoiceService(): Boolean = NegaritVoiceService.start(application)

    fun stopVoiceService() {
        NegaritVoiceService.stop(application)
    }

    fun canDrawOverlays(): Boolean = NegaritOverlayService.canDrawOverlays(application)
    fun startOverlayService(): Boolean = NegaritOverlayService.start(application)
    fun stopOverlayService() = NegaritOverlayService.stop(application)

    fun shareNote(content: String): ExecutionOutcome = actionExecutor.shareNote(content)
}

class NegaritApplication : Application(), Application.ActivityLifecycleCallbacks {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startedActivityCount = 0

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        registerActivityLifecycleCallbacks(this)
        // Reconcile existing models on disk non-destructively at startup.
        appScope.launch {
            container.reconcileModelRegistry(ModelRegistryMigrator.TRIGGER_STARTUP)
        }
    }

    override fun onActivityStarted(activity: Activity) {
        startedActivityCount++
        runCatching { container.ttsManager.ensureInitialized() }
    }

    override fun onActivityStopped(activity: Activity) {
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
        if (startedActivityCount == 0 && !container.isVoiceServiceRunning.value) {
            runCatching { container.ttsManager.releaseIfIdle() }
        }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN &&
            !container.isVoiceServiceRunning.value
        ) {
            runCatching { container.ttsManager.releaseIfIdle() }
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit

    override fun onTerminate() {
        unregisterActivityLifecycleCallbacks(this)
        container.stopVoiceService()
        container.asrController.release()
        container.audioCaptureManager.release()
        container.actionExecutor.shutdown()
        super.onTerminate()
    }
}
