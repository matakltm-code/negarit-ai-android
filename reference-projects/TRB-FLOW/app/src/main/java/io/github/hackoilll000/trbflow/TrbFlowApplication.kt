package io.github.hackoilll000.trbflow

import android.app.Application
import io.github.hackoilll000.trbflow.core.a2a.A2aJsonRpcRouter
import io.github.hackoilll000.trbflow.core.a2a.A2aLocalServer
import io.github.hackoilll000.trbflow.core.automation.ArtemisExecutionEngine
import io.github.hackoilll000.trbflow.core.automation.ArtemisExecutionMode
import io.github.hackoilll000.trbflow.core.automation.DynamicFirstLocator
import io.github.hackoilll000.trbflow.core.automation.JarvisAccessibilityService
import io.github.hackoilll000.trbflow.core.database.FreefallDatabase
import io.github.hackoilll000.trbflow.core.diagnostics.DeviceDiagnostics
import io.github.hackoilll000.trbflow.core.llm.EmbeddedLlamaCppProvider
import io.github.hackoilll000.trbflow.core.llm.LocalOpenAiBridgeProvider
import io.github.hackoilll000.trbflow.core.security.AppIntegrityGuard
import io.github.hackoilll000.trbflow.core.security.IntegrityReport
import io.github.hackoilll000.trbflow.core.security.KeystoreSecretStore
import io.github.hackoilll000.trbflow.data.history.AuditLogRepository
import io.github.hackoilll000.trbflow.data.history.TaskRepository
import io.github.hackoilll000.trbflow.data.model_registry.LocalModelRepository
import io.github.hackoilll000.trbflow.data.preferences.AppSettings
import io.github.hackoilll000.trbflow.data.preferences.SettingsRepository
import io.github.hackoilll000.trbflow.domain.agent.AgentOrchestrator
import io.github.hackoilll000.trbflow.domain.download.ParallelRangeDownloader
import io.github.hackoilll000.trbflow.domain.huggingface.HuggingFaceApiClient
import io.github.hackoilll000.trbflow.domain.huggingface.ModelDownloadManager
import io.github.hackoilll000.trbflow.domain.providers.LocalGgufRuntime
import io.github.hackoilll000.trbflow.domain.providers.ProviderRegistry
import io.github.hackoilll000.trbflow.domain.remote.GitHubUpdateChecker
import io.github.hackoilll000.trbflow.domain.remote.RemoteControlManager
import io.github.hackoilll000.trbflow.domain.scanner.UniversalRepoScanner
import io.github.hackoilll000.trbflow.domain.voice.OfflineVoiceModelManager
import io.github.hackoilll000.trbflow.platform.accessibility.NativeAndroidInteractionEngine
import io.github.hackoilll000.trbflow.platform.applications.InstalledAppsHelper
import io.github.hackoilll000.trbflow.platform.audio.VoiceController
import io.github.hackoilll000.trbflow.platform.files.MobileFileCreator
import io.github.hackoilll000.trbflow.platform.media.MobileMediaAndWebHelper
import io.github.hackoilll000.trbflow.platform.overlay.AgentCursorOverlay
import io.github.hackoilll000.trbflow.platform.overlay.CursorShowcaseRunner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class TrbFlowApplication : Application() {

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @Volatile
    var latestSettings: AppSettings = AppSettings()

    lateinit var integrityStatus: IntegrityReport
        private set

    val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val database: FreefallDatabase by lazy { FreefallDatabase.getInstance(this) }
    val settingsRepository: SettingsRepository by lazy { SettingsRepository(this) }
    val taskRepository: TaskRepository by lazy { TaskRepository(database.taskDao()) }
    val auditLogRepository: AuditLogRepository by lazy { AuditLogRepository(database.auditLogDao()) }
    val localModelRepository: LocalModelRepository by lazy { LocalModelRepository(database.downloadedModelDao()) }
    val secretStore: KeystoreSecretStore by lazy { KeystoreSecretStore(this) }

    val cursorOverlay: AgentCursorOverlay by lazy { AgentCursorOverlay(this) }
    val fileCreator: MobileFileCreator by lazy { MobileFileCreator(this) }
    val mediaHelper: MobileMediaAndWebHelper by lazy { MobileMediaAndWebHelper(this, httpClient, fileCreator) }
    val appsHelper: InstalledAppsHelper by lazy { InstalledAppsHelper(this) }
    val interactionEngine: NativeAndroidInteractionEngine by lazy {
        NativeAndroidInteractionEngine(this, cursorOverlay, fileCreator, mediaHelper, appsHelper)
    }

    val localGgufRuntime: LocalGgufRuntime by lazy { LocalGgufRuntime(this) }
    val dynamicFirstLocator: DynamicFirstLocator by lazy { DynamicFirstLocator() }

    val embeddedLlamaProvider: EmbeddedLlamaCppProvider by lazy {
        EmbeddedLlamaCppProvider(this, localGgufRuntime, localModelRepository)
    }

    val localBridgeProvider: LocalOpenAiBridgeProvider by lazy {
        LocalOpenAiBridgeProvider(
            context = this,
            httpClient = httpClient,
            endpointProvider = { latestSettings.localBridgeUrl },
            defaultModelProvider = { latestSettings.localBridgeModel },
        )
    }

    val a2aRouter: A2aJsonRpcRouter by lazy {
        A2aJsonRpcRouter { taskId, goal, mode ->
            val execMode = ArtemisExecutionMode.fromWire(mode)
            appScope.launch {
                artemisEngine.submitGoal(
                    goal = goal,
                    settings = latestSettings,
                    a2aTaskId = taskId,
                    modeOverride = execMode,
                )
            }
        }
    }

    val a2aLocalServer: A2aLocalServer by lazy { A2aLocalServer(a2aRouter) }

    val artemisEngine: ArtemisExecutionEngine by lazy {
        ArtemisExecutionEngine(
            context = this,
            embeddedProvider = embeddedLlamaProvider,
            bridgeProvider = localBridgeProvider,
            locator = dynamicFirstLocator,
            interactionEngine = interactionEngine,
            cursorOverlay = cursorOverlay,
            appsHelper = appsHelper,
            fileCreator = fileCreator,
            auditLogRepository = auditLogRepository,
            taskRepository = taskRepository,
            a2aRouter = a2aRouter,
        )
    }

    val providerRegistry: ProviderRegistry by lazy {
        ProviderRegistry(
            secretStore = secretStore,
            httpClient = httpClient,
            localGgufRuntime = localGgufRuntime,
            ensureLocalModelLoaded = { ensureDefaultLocalModelLoaded() },
        )
    }

    val orchestrator: AgentOrchestrator by lazy {
        AgentOrchestrator(interactionEngine, providerRegistry, taskRepository)
    }

    val parallelDownloader: ParallelRangeDownloader by lazy { ParallelRangeDownloader(httpClient) }
    val hfApiClient: HuggingFaceApiClient by lazy { HuggingFaceApiClient(httpClient) }
    val modelDownloadManager: ModelDownloadManager by lazy {
        ModelDownloadManager(this, localModelRepository, parallelDownloader)
    }
    val voiceModelManager: OfflineVoiceModelManager by lazy {
        OfflineVoiceModelManager(this, parallelDownloader)
    }
    val voiceController: VoiceController by lazy { VoiceController(this, voiceModelManager) }
    val repoScanner: UniversalRepoScanner by lazy { UniversalRepoScanner(httpClient) }
    val gitHubUpdateChecker: GitHubUpdateChecker by lazy { GitHubUpdateChecker(httpClient, BuildConfig.VERSION_NAME) }
    val remoteControlManager: RemoteControlManager by lazy { RemoteControlManager(httpClient, BuildConfig.VERSION_CODE) }
    val cursorShowcaseRunner: CursorShowcaseRunner by lazy { CursorShowcaseRunner(this, cursorOverlay) }

    override fun onCreate() {
        super.onCreate()
        integrityStatus = AppIntegrityGuard.verify(this)
        JarvisAccessibilityService.emergencyKillCallback = {
            emergencyStopAll()
        }
    }

    fun emergencyStopAll() {
        artemisEngine.emergencyStop()
        orchestrator.emergencyStop()
    }

    private suspend fun ensureDefaultLocalModelLoaded(): Result<String> {
        val currentLoaded = localGgufRuntime.state.value.loadedModelId
        if (!currentLoaded.isNullOrBlank()) return Result.success("Loaded $currentLoaded")

        val models = localModelRepository.models.first()
        val settings = settingsRepository.settings.first()
        val candidate = models.firstOrNull { it.id == settings.lastLoadedModelId }
            ?: models.firstOrNull { it.isLoaded }
            ?: models.firstOrNull()
            ?: return Result.failure(IllegalStateException("No offline GGUF downloaded yet"))

        val hw = DeviceDiagnostics.captureSnapshot(this)
        return localGgufRuntime.loadModel(candidate, hw, settings.localContextLength).onSuccess {
            localModelRepository.setLoadedModel(candidate.id)
        }
    }
}
