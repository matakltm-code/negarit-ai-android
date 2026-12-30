package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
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
import com.example.ui.theme.NegaritTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        val appContainer = (application as NegaritApplication).container
        setContent {
            NegaritTheme {
                val vm: NegaritViewModel = viewModel(factory = NegaritViewModel.factory(appContainer))
                NegaritApp(viewModel = vm)
            }
        }
    }
}

@Composable
fun NegaritApp(viewModel: NegaritViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: Route.ONBOARDING

    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val voiceState by viewModel.voiceState.collectAsStateWithLifecycle()
    val modelState by viewModel.modelState.collectAsStateWithLifecycle()
    val historyRecords by viewModel.commandHistory.collectAsStateWithLifecycle()

    val isMainShell = currentRoute != Route.ONBOARDING
    val topSubtitle = when (currentRoute) {
        Route.DASHBOARD -> "Negarit Voice Hub"
        Route.MODEL_MANAGER -> "Offline Model Manager"
        Route.COMMAND_HISTORY -> "Command History"
        Route.SETTINGS -> "Settings & Localization"
        else -> "Negarit Voice Assistant"
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            if (isMainShell) {
                NegaritTopHeader(subtitle = topSubtitle)
            }
        },
        bottomBar = {
            if (isMainShell) {
                NegaritBottomNavBar(
                    currentRoute = currentRoute,
                    onNavigate = { targetRoute ->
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
                startDestination = Route.ONBOARDING,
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
                        }
                    )
                }

                composable(Route.DASHBOARD) {
                    VoiceHubScreen(
                        uiState = voiceState,
                        preferences = preferences,
                        onMicOrbClick = viewModel::startVoiceCapture,
                        onQuickIntent = viewModel::triggerQuickIntent,
                        onConfirmAction = viewModel::confirmPendingAction,
                        onCancelAction = viewModel::cancelPendingAction,
                        onDismissBanner = viewModel::dismissExecutionBanner,
                        onToggleOverlayPreview = viewModel::toggleFloatingOverlayPreview
                    )
                }

                composable(Route.MODEL_MANAGER) {
                    ModelManagerScreen(
                        uiState = modelState,
                        wifiOnly = preferences.wifiOnlyDownload,
                        onToggleWifiOnly = viewModel::setWifiOnlyDownload,
                        onRunAsrTest = viewModel::runAsrSelfTest,
                        onToggleSlmDownload = viewModel::toggleSlmDownload,
                        onPlaygroundInputChange = viewModel::updatePlaygroundInput,
                        onRunPlayground = viewModel::runIntentPlayground
                    )
                }

                composable(Route.COMMAND_HISTORY) {
                    CommandHistoryScreen(
                        records = historyRecords,
                        onEditAndRerun = viewModel::editAndRerunCommand,
                        onRetryCommand = viewModel::retryHistoryCommand
                    )
                }

                composable(Route.SETTINGS) {
                    SettingsScreen(
                        preferences = preferences,
                        onSelectLanguage = viewModel::setLanguage,
                        onVadChanged = viewModel::setVadSensitivityDb,
                        onVoiceConfirmChanged = viewModel::setVoiceConfirmationEnabled,
                        onAlwaysAskChanged = viewModel::setAlwaysAskEnabled,
                        onBlockBankingChanged = viewModel::setBlockBankingAppsEnabled,
                        onClearHistory = viewModel::clearLocalHistory
                    )
                }
            }
        }
    }
}
