package io.github.hackoilll000.trbflow.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.hackoilll000.trbflow.core.model.SessionState
import io.github.hackoilll000.trbflow.ui.FreefallViewModel
import io.github.hackoilll000.trbflow.ui.screens.AboutCreditsScreen
import io.github.hackoilll000.trbflow.ui.screens.AssistantScreen
import io.github.hackoilll000.trbflow.ui.screens.DiagnosticsScreen
import io.github.hackoilll000.trbflow.ui.screens.LiveSessionScreen
import io.github.hackoilll000.trbflow.ui.screens.ModelManagerScreen
import io.github.hackoilll000.trbflow.ui.screens.MoreScreen
import io.github.hackoilll000.trbflow.ui.screens.OnboardingScreen
import io.github.hackoilll000.trbflow.ui.screens.PermissionsScreen
import io.github.hackoilll000.trbflow.ui.screens.PrivacySecurityScreen
import io.github.hackoilll000.trbflow.ui.screens.RepoScannerScreen
import io.github.hackoilll000.trbflow.ui.screens.RoutinesScreen
import io.github.hackoilll000.trbflow.ui.screens.SettingsScreen
import io.github.hackoilll000.trbflow.ui.screens.TaskHistoryScreen
import io.github.hackoilll000.trbflow.ui.theme.TrbIcons

enum class TopRoute(val label: String) {
    ASSISTANT("Console"),
    MODELS("Models"),
    ROUTINES("Routines"),
    PERMISSIONS("Access"),
    MORE("More"),
}

enum class SubRoute(val title: String) {
    SETTINGS("Settings & A2A Server"),
    LIVE("3D Cursor Stage"),
    HISTORY("Task History"),
    SCANNER("Repo Scanner"),
    DIAGNOSTICS("Device Diagnostics"),
    PRIVACY("Privacy & Guardrails"),
    ONBOARDING("Setup Guide"),
    ABOUT("About JARVIS Phone OS"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FreefallNavHost(viewModel: FreefallViewModel) {
    var topRoute by rememberSaveable { mutableStateOf(TopRoute.ASSISTANT) }
    var activeSubRoute by rememberSaveable { mutableStateOf<SubRoute?>(null) }

    val artemis by viewModel.artemisState.collectAsStateWithLifecycle()
    val a2a by viewModel.a2aServerState.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()

    val isBusy = artemis.sessionState in setOf(
        SessionState.OBSERVING,
        SessionState.THINKING,
        SessionState.EXECUTING,
        SessionState.AWAITING_CONFIRMATION,
        SessionState.PAUSED,
    )

    val navItems = listOf(
        TopRoute.ASSISTANT to TrbIcons.Bolt,
        TopRoute.MODELS to TrbIcons.Download,
        TopRoute.ROUTINES to TrbIcons.AutoFixHigh,
        TopRoute.PERMISSIONS to TrbIcons.Security,
        TopRoute.MORE to TrbIcons.GridView,
    )

    if (activeSubRoute != null) {
        BackHandler { activeSubRoute = null }
    } else if (topRoute != TopRoute.ASSISTANT) {
        BackHandler { topRoute = TopRoute.ASSISTANT }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 700.dp

        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                Column {
                    if (activeSubRoute != null) {
                        TopAppBar(
                            title = { Text(activeSubRoute!!.title, fontWeight = FontWeight.SemiBold) },
                            navigationIcon = {
                                IconButton(onClick = { activeSubRoute = null }) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                            ),
                        )
                    } else {
                        TopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "JARVIS OS",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.Bold,
                                    )
                                    Surface(
                                        shape = MaterialTheme.shapes.extraSmall,
                                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    ) {
                                        Text(
                                            text = settings.artemisMode.shortLabel,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                    if (a2a.isRunning) {
                                        Surface(
                                            shape = MaterialTheme.shapes.extraSmall,
                                            color = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.18f),
                                        ) {
                                            Text(
                                                text = "A2A :${a2a.port}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.tertiary,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                            )
                                        }
                                    }
                                }
                            },
                            actions = {
                                if (isBusy) {
                                    IconButton(
                                        onClick = viewModel::emergencyStop,
                                        modifier = Modifier.testTag("topbar_emergency_stop"),
                                    ) {
                                        Icon(
                                            imageVector = TrbIcons.Stop,
                                            contentDescription = "Emergency Kill Switch",
                                            tint = MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(24.dp),
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(2.dp))
                                }
                                IconButton(
                                    onClick = { activeSubRoute = SubRoute.SETTINGS },
                                    modifier = Modifier.testTag("topbar_settings_button"),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Settings,
                                        contentDescription = "Open Settings",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = MaterialTheme.colorScheme.background,
                            ),
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                }
            },
            bottomBar = {
                if (activeSubRoute == null && !useRail) {
                    Column {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.background,
                            tonalElevation = 0.dp,
                        ) {
                            navItems.forEach { (route, icon) ->
                                NavigationBarItem(
                                    selected = topRoute == route,
                                    onClick = { topRoute = route },
                                    icon = { Icon(icon, contentDescription = route.label) },
                                    label = { Text(route.label, maxLines = 1) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (activeSubRoute == null && useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.background,
                    ) {
                        Spacer(modifier = Modifier.weight(0.1f))
                        navItems.forEach { (route, icon) ->
                            NavigationRailItem(
                                selected = topRoute == route,
                                onClick = { topRoute = route },
                                icon = { Icon(icon, contentDescription = route.label) },
                                label = { Text(route.label, maxLines = 1) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f),
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                ),
                            )
                        }
                        Spacer(modifier = Modifier.weight(1f))
                    }
                    VerticalDivider(
                        modifier = Modifier.fillMaxHeight(),
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    )
                }

                Box(modifier = Modifier.weight(1f).fillMaxSize()) {
                    Box(
                        modifier = Modifier
                            .widthIn(max = 920.dp)
                            .fillMaxSize()
                            .align(Alignment.TopCenter),
                    ) {
                        when (activeSubRoute) {
                        SubRoute.SETTINGS -> SettingsScreen(viewModel)
                        SubRoute.LIVE -> LiveSessionScreen(viewModel)
                        SubRoute.HISTORY -> TaskHistoryScreen(viewModel)
                        SubRoute.SCANNER -> RepoScannerScreen(viewModel)
                        SubRoute.DIAGNOSTICS -> DiagnosticsScreen(viewModel)
                        SubRoute.PRIVACY -> PrivacySecurityScreen()
                        SubRoute.ONBOARDING -> OnboardingScreen(onDone = {
                            viewModel.completeOnboarding()
                            activeSubRoute = null
                            topRoute = TopRoute.ASSISTANT
                        })
                        SubRoute.ABOUT -> AboutCreditsScreen(viewModel)
                        null -> when (topRoute) {
                            TopRoute.ASSISTANT -> AssistantScreen(
                                viewModel = viewModel,
                                onOpenPermissions = { topRoute = TopRoute.PERMISSIONS },
                                onOpenModels = { topRoute = TopRoute.MODELS },
                            )
                            TopRoute.MODELS -> ModelManagerScreen(viewModel)
                            TopRoute.ROUTINES -> RoutinesScreen(
                                viewModel = viewModel,
                                onNavigateConsole = { topRoute = TopRoute.ASSISTANT },
                            )
                            TopRoute.PERMISSIONS -> PermissionsScreen(viewModel)
                            TopRoute.MORE -> MoreScreen(
                                onOpenLive = { activeSubRoute = SubRoute.LIVE },
                                onOpenHistory = { activeSubRoute = SubRoute.HISTORY },
                                onOpenScanner = { activeSubRoute = SubRoute.SCANNER },
                                onOpenDiagnostics = { activeSubRoute = SubRoute.DIAGNOSTICS },
                                onOpenPrivacy = { activeSubRoute = SubRoute.PRIVACY },
                                onOpenOnboarding = { activeSubRoute = SubRoute.ONBOARDING },
                                onOpenAbout = { activeSubRoute = SubRoute.ABOUT },
                            )
                        }
                    }
                }
            }
        }
    }
}
}
