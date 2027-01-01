package com.example

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.NegaritViewModel
import com.example.ui.components.NegaritBottomNavBar
import com.example.ui.components.NegaritTopHeader
import com.example.ui.components.Route
import com.example.ui.screens.CommandHistoryScreen
import com.example.ui.screens.ModelManagerScreen
import com.example.ui.screens.OnboardingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.VoiceHubScreen
import com.example.service.NegaritOverlayService
import com.example.ui.theme.NegaritTheme

class MainActivity : FragmentActivity() {
    private var pendingOverlayVoiceTrigger = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        pendingOverlayVoiceTrigger = intent?.getBooleanExtra(NegaritOverlayService.EXTRA_START_VOICE_CAPTURE, false) == true
        val appContainer = (application as NegaritApplication).container
        setContent {
            NegaritTheme {
                val vm: NegaritViewModel = viewModel(factory = NegaritViewModel.factory(appContainer))
                LaunchedEffect(pendingOverlayVoiceTrigger) {
                    if (pendingOverlayVoiceTrigger) {
                        pendingOverlayVoiceTrigger = false
                        vm.startVoiceCapture()
                    }
                }
                NegaritApp(viewModel = vm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(NegaritOverlayService.EXTRA_START_VOICE_CAPTURE, false)) {
            pendingOverlayVoiceTrigger = true
        }
    }
}

@Composable
fun NegaritApp(viewModel: NegaritViewModel) {
    val onboardingComplete by viewModel.onboardingCompleteResolved.collectAsStateWithLifecycle()
    val resolvedOnboarding = onboardingComplete
    if (resolvedOnboarding == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .testTag("app_startup_loader")
                .semantics { contentDescription = "Loading Negarit AI preferences" },
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        }
        return
    }

    val startDestination = remember {
        if (resolvedOnboarding) Route.DASHBOARD else Route.ONBOARDING
    }
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: startDestination

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val featureGates by viewModel.featureGates.collectAsStateWithLifecycle()
    val historyRecords by viewModel.commandHistory.collectAsStateWithLifecycle()
    val offlineNotes by viewModel.offlineNotes.collectAsStateWithLifecycle()
    val isVoiceServiceRunning by viewModel.isVoiceServiceRunning.collectAsStateWithLifecycle()
    val audioDb by viewModel.audioDb.collectAsStateWithLifecycle()
    val isVadOpen by viewModel.isVadOpen.collectAsStateWithLifecycle()

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshRuntimePermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) {
        viewModel.snackbarEvents.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navigateToTab: (String) -> Unit = { targetRoute ->
        if (targetRoute != currentRoute) {
            navController.navigate(targetRoute) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val isMainShell = currentRoute != Route.ONBOARDING
    val topSubtitle = when (currentRoute) {
        Route.DASHBOARD -> "Negarit Voice Hub"
        Route.MODEL_MANAGER -> "Offline Model Manager"
        Route.COMMAND_HISTORY -> "Command History & Notes"
        Route.SETTINGS -> "Settings & Localization"
        else -> "Negarit Voice Assistant"
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (isMainShell) {
                NegaritTopHeader(subtitle = topSubtitle)
            }
        },
        bottomBar = {
            if (isMainShell) {
                NegaritBottomNavBar(
                    currentRoute = currentRoute,
                    onNavigate = navigateToTab
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                enterTransition = { fadeIn(tween(180)) },
                exitTransition = { fadeOut(tween(140)) }
            ) {
                composable(Route.ONBOARDING) {
                    OnboardingScreen(
                        accessibilityMode = preferences.accessibilityMode,
                        onSelectAccessibilityMode = viewModel::setAccessibilityMode,
                        onGetStarted = {
                            viewModel.completeOnboarding()
                            navController.navigate(Route.DASHBOARD) {
                                popUpTo(Route.ONBOARDING) { inclusive = true }
                                launchSingleTop = true
                            }
                        },
                        onPermissionsChanged = viewModel::refreshRuntimePermissions,
                        onStatusMessage = viewModel::emitSnackbar
                    )
                }

                composable(Route.DASHBOARD) {
                    VoiceHubScreen(
                        uiState = voiceState,
                        preferences = preferences,
                        featureGates = featureGates,
                        isVoiceServiceRunning = isVoiceServiceRunning,
                        audioDb = audioDb,
                        isVadOpen = isVadOpen,
                        onMicOrbClick = viewModel::startVoiceCapture,
                        onToggleVoiceService = viewModel::toggleSystemVoiceService,
                        onKillPipeline = viewModel::killVoicePipeline,
                        onQuickIntent = viewModel::triggerQuickIntent,
                        onSelectDisambiguatedContact = viewModel::selectDisambiguatedContact,
                        onDismissContactDisambiguation = viewModel::dismissContactDisambiguation,
                        onConfirmAction = { viewModel.confirmPendingAction(allowManualLaunch = false) },
                        onManualLaunchAction = { viewModel.confirmPendingAction(allowManualLaunch = true) },
                        onCancelAction = viewModel::cancelPendingAction,
                        onDismissBanner = viewModel::dismissExecutionBanner,
                        onToggleOverlayPreview = viewModel::toggleFloatingOverlayPreview,
                        onHideOverlayPreview = viewModel::hideFloatingOverlayPreview,
                        onNavigateToModels = { navigateToTab(Route.MODEL_MANAGER) },
                        onPermissionsChanged = viewModel::refreshRuntimePermissions,
                        onStatusMessage = viewModel::emitSnackbar
                    )
                }

                composable(Route.MODEL_MANAGER) {
                    ModelManagerScreen(
                        uiState = modelState,
                        featureGates = featureGates,
                        wifiOnly = preferences.wifiOnlyDownload,
                        onToggleWifiOnly = viewModel::setWifiOnlyDownload,
                        onToggleSimulatedDemo = viewModel::setSimulatedDemoMode,
                        onRunAsrTest = viewModel::runAsrSelfTest,
                        onTestSlm = viewModel::testSlmModel,
                        onToggleModelDownload = viewModel::toggleModelDownload,
                        onCancelModelDownload = viewModel::cancelModelDownload,
                        onKeepExistingModel = viewModel::keepExistingModel,
                        onUpdateModelToLatest = viewModel::updateModelToLatest,
                        onDeleteModel = viewModel::deleteModel,
                        onReverifyModel = viewModel::reverifyModel,
                        onSaveCustomUrl = { id, url -> viewModel.updateCustomModelUrl(id, url) },
                        onSaveCustomUrlAndDownload = { id, url ->
                            viewModel.updateCustomModelUrl(id, url, startDownloadAfterSave = true)
                        },
                        onDismissFeedback = viewModel::dismissModelFeedback,
                        onPlaygroundInputChange = viewModel::updatePlaygroundInput,
                        onApplyPlaygroundSample = viewModel::applyPlaygroundSample,
                        onRunPlayground = viewModel::runIntentPlayground
                    )
                }

                composable(Route.COMMAND_HISTORY) {
                    CommandHistoryScreen(
                        records = historyRecords,
                        notes = offlineNotes,
                        onEditAndRerun = viewModel::editAndRerunCommand,
                        onRetryCommand = viewModel::retryHistoryCommand,
                        onAddNote = viewModel::addOfflineNote,
                        onUpdateNote = viewModel::updateOfflineNote,
                        onDeleteNote = viewModel::deleteOfflineNote,
                        onShareNote = viewModel::shareOfflineNote,
                        onCopiedNote = { viewModel.emitSnackbar("ተቀድቷል / Note copied to clipboard") }
                    )
                }

                composable(Route.SETTINGS) {
                    SettingsScreen(
                        preferences = preferences,
                        featureGates = featureGates,
                        reusedModelBytes = modelState.reusedModelBytes,
                        lastReconcileSummary = modelState.lastReconcileSummary,
                        lastReconcileTrigger = modelState.lastReconcileTrigger,
                        onSelectLanguage = viewModel::setLanguage,
                        onSelectAccessibilityMode = viewModel::setAccessibilityMode,
                        onVadChanged = viewModel::setVadSensitivityDb,
                        onVoiceConfirmChanged = viewModel::setVoiceConfirmationEnabled,
                        onAlwaysAskChanged = viewModel::setAlwaysAskEnabled,
                        onBlockBankingChanged = viewModel::setBlockBankingAppsEnabled,
                        onDirectCallChanged = viewModel::setDirectCallEnabled,
                        onClearHistory = viewModel::clearLocalHistory,
                        onStatusMessage = viewModel::emitSnackbar
                    )
                }
            }
        }
    }
}

