package com.example

import android.app.Application
import com.example.data.local.HistoryRepository
import com.example.data.local.NegaritDatabase
import com.example.data.local.NegaritPreferencesRepository
import com.example.engine.ActionExecutor
import com.example.engine.AsrController
import com.example.engine.AsrEngine
import com.example.engine.AudioCaptureManager
import com.example.engine.ExecutionOutcome
import com.example.engine.LocalRuleSlmPlanner
import com.example.engine.ResumableModelDownloader
import com.example.engine.SimulatedTinyAsrEngine
import com.example.engine.SlmPlanner
import com.example.engine.TtsFeedbackManager
import com.example.service.NegaritOverlayService
import com.example.service.NegaritVoiceService
import kotlinx.coroutines.flow.StateFlow

class AppContainer(private val application: Application) {
    val appContext: Application = application
    val database: NegaritDatabase = NegaritDatabase.getInstance(application)
    val historyRepository: HistoryRepository = HistoryRepository(
        commandDao = database.voiceCommandDao(),
        noteDao = database.localNoteDao()
    )
    val preferencesRepository: NegaritPreferencesRepository = NegaritPreferencesRepository(application)
    val downloader: ResumableModelDownloader = ResumableModelDownloader(application)
    val audioCaptureManager: AudioCaptureManager = AudioCaptureManager(application)
    val asrEngine: AsrEngine = SimulatedTinyAsrEngine()
    val asrController: AsrController = AsrController(
        context = application,
        nativeEngine = asrEngine,
        pcmRecorder = audioCaptureManager
    )
    val slmPlanner: SlmPlanner = LocalRuleSlmPlanner()
    val ttsManager: TtsFeedbackManager = TtsFeedbackManager(application)
    val actionExecutor: ActionExecutor = ActionExecutor(application, ttsManager)

    val isVoiceServiceRunning: StateFlow<Boolean> = NegaritVoiceService.isRunning

    fun startVoiceService(): Boolean = NegaritVoiceService.start(application)

    fun stopVoiceService() {
        NegaritVoiceService.stop(application)
    }

    fun canDrawOverlays(): Boolean = NegaritOverlayService.canDrawOverlays(application)

    fun shareNote(content: String): ExecutionOutcome = actionExecutor.shareNote(content)
}

class NegaritApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    override fun onTerminate() {
        container.stopVoiceService()
        container.asrController.release()
        container.audioCaptureManager.release()
        container.actionExecutor.shutdown()
        super.onTerminate()
    }
}

