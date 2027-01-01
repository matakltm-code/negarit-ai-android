package com.example.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.engine.MatchedContact
import com.example.engine.SttSource
import com.example.model.FeatureGateState
import com.example.model.UserPreferences
import com.example.ui.PermissionSettingsHelper
import com.example.ui.VoiceHubUiState
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText

@Composable
fun VoiceHubScreen(
    uiState: VoiceHubUiState,
    preferences: UserPreferences,
    featureGates: FeatureGateState,
    isVoiceServiceRunning: Boolean,
    audioDb: Float = -60f,
    isVadOpen: Boolean = false,
    onMicOrbClick: () -> Unit,
    onToggleVoiceService: () -> Unit,
    onKillPipeline: () -> Unit,
    onQuickIntent: (String) -> Unit,
    onSelectDisambiguatedContact: (MatchedContact) -> Unit,
    onDismissContactDisambiguation: () -> Unit,
    onConfirmAction: () -> Unit,
    onManualLaunchAction: () -> Unit,
    onCancelAction: () -> Unit,
    onDismissBanner: () -> Unit,
    onToggleOverlayPreview: () -> Unit,
    onHideOverlayPreview: () -> Unit,
    onNavigateToModels: () -> Unit,
    onPermissionsChanged: () -> Unit,
    modifier: Modifier = Modifier,
    onStatusMessage: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    var pendingStartListener by remember { mutableStateOf(false) }
    var micPermanentlyDenied by remember { mutableStateOf(false) }
    var contactsPermanentlyDenied by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || PermissionSettingsHelper.isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)) {
            micPermanentlyDenied = false
        } else {
            val permanentlyDenied = PermissionSettingsHelper.isPermanentlyDenied(
                context = context,
                permission = Manifest.permission.RECORD_AUDIO,
                hasPrompted = true
            )
            micPermanentlyDenied = permanentlyDenied
            if (permanentlyDenied) {
                onStatusMessage("Mic prompt blocked — opening App Info → Permissions → Microphone.")
                PermissionSettingsHelper.openAppInfoSettings(context = context, onError = onStatusMessage)
            } else {
                onStatusMessage("Microphone permission is required for voice commands.")
            }
        }
        onPermissionsChanged()
    }
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            onStatusMessage("Notification permission denied — listener status may be hidden.")
        }
        // Defer FGS start until the Activity is fully RESUMED to avoid ForegroundServiceStartNotAllowedException.
        pendingStartListener = true
    }
    val contactsPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted || PermissionSettingsHelper.isPermissionGranted(context, Manifest.permission.READ_CONTACTS)) {
            contactsPermanentlyDenied = false
        } else {
            val permanentlyDenied = PermissionSettingsHelper.isPermanentlyDenied(
                context = context,
                permission = Manifest.permission.READ_CONTACTS,
                hasPrompted = true
            )
            contactsPermanentlyDenied = permanentlyDenied
            if (permanentlyDenied) {
                onStatusMessage("Contacts prompt blocked — opening App Info → Permissions → Contacts.")
                PermissionSettingsHelper.openAppInfoSettings(context = context, onError = onStatusMessage)
            } else {
                onStatusMessage("Contacts permission denied — manual phone lookup still works.")
            }
        }
        onPermissionsChanged()
    }

    LaunchedEffect(pendingStartListener, lifecycleState) {
        if (pendingStartListener && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)) {
            pendingStartListener = false
            onToggleVoiceService()
        }
    }

    val hasMicPermission = PermissionSettingsHelper.isPermissionGranted(
        context,
        Manifest.permission.RECORD_AUDIO
    )
    if (hasMicPermission && micPermanentlyDenied) {
        micPermanentlyDenied = false
    }
    val hasContactsPermission = PermissionSettingsHelper.isPermissionGranted(
        context,
        Manifest.permission.READ_CONTACTS
    )
    if (hasContactsPermission && contactsPermanentlyDenied) {
        contactsPermanentlyDenied = false
    }

    val requestMicOrAppInfo: () -> Unit = {
        if (micPermanentlyDenied) {
            onStatusMessage("Opening App Info → Permissions → Microphone.")
            PermissionSettingsHelper.openAppInfoSettings(context = context, onError = onStatusMessage)
        } else {
            PermissionSettingsHelper.safeLaunchPermission(
                launcher = micPermissionLauncher,
                permission = Manifest.permission.RECORD_AUDIO,
                onError = onStatusMessage
            )
        }
    }

    val startOrStopVoiceService: () -> Unit = {
        if (isVoiceServiceRunning) {
            onToggleVoiceService()
        } else if (!hasMicPermission) {
            onStatusMessage("Grant Microphone permission first to start listener.")
            requestMicOrAppInfo()
        } else if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            !PermissionSettingsHelper.isPermissionGranted(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            )
        ) {
            val launched = PermissionSettingsHelper.safeLaunchPermission(
                launcher = notificationPermissionLauncher,
                permission = Manifest.permission.POST_NOTIFICATIONS,
                onError = onStatusMessage
            )
            if (!launched) {
                onToggleVoiceService()
            }
        } else {
            onToggleVoiceService()
        }
    }
    val openOverlaySettings: () -> Unit = {
        val opened = PermissionSettingsHelper.openOverlaySettings(
            context = context,
            onError = onStatusMessage
        )
        if (opened) {
            onStatusMessage("Settings ውስጥ 'Negarit AI' ን መርጠው 'Display over other apps' ያብሩ፣ ከዚያ ይመለሱ።")
        }
    }
    val extraScrollBottomPadding = when {
        uiState.confirmation != null -> 240.dp
        uiState.executionBanner != null && uiState.showFloatingOverlayPreview -> 168.dp
        uiState.executionBanner != null -> 96.dp
        uiState.showFloatingOverlayPreview -> 96.dp
        else -> 24.dp
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
        val density = LocalDensity.current
        val containerWidthPx = with(density) { maxWidth.toPx() }
        val containerHeightPx = with(density) { maxHeight.toPx() }
        val edgeMarginPx = with(density) { 12.dp.toPx() }
        val dockedReservePx = with(density) {
            when {
                uiState.confirmation != null -> 198.dp.toPx()
                uiState.executionBanner != null -> 88.dp.toPx()
                else -> 16.dp.toPx()
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Language & Model Status Strip
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                cornerRadius = 12.dp
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Translate,
                            contentDescription = "Active language",
                            tint = MaterialTheme.colorScheme.secondary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = preferences.selectedLanguage.statusLabel,
                            style = MaterialTheme.typography.labelLarge.forBilingualText(
                                preferences.selectedLanguage.statusLabel
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    val stripStatusText = when {
                        featureGates.languageWarning != null && !featureGates.isMicEnabled -> "Model Required"
                        featureGates.activeSttSource == SttSource.NATIVE_TINY_ASR -> "TinyASR • Ready"
                        featureGates.activeSttSource == SttSource.SYSTEM_STT -> "System STT • Live"
                        else -> "Simulated • Demo"
                    }
                    val stripStatusColor = when {
                        !featureGates.isMicEnabled -> MaterialTheme.colorScheme.error
                        featureGates.activeSttSource == SttSource.NATIVE_TINY_ASR -> MaterialTheme.colorScheme.primary
                        featureGates.activeSttSource == SttSource.SYSTEM_STT -> MaterialTheme.colorScheme.tertiary
                        else -> MaterialTheme.colorScheme.secondary
                    }
                    Text(
                        text = stripStatusText,
                        style = MonoSmallStyle,
                        color = stripStatusColor
                    )
                }
            }

            // Floating Overlay Preview Banner (Gated by SYSTEM_ALERT_WINDOW)
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (featureGates.canStartOverlay) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerHighest
                                        }
                                    )
                                    .border(
                                        BorderStroke(
                                            1.dp,
                                            if (featureGates.canStartOverlay) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        ),
                                        CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Mic,
                                    contentDescription = "Floating overlay status",
                                    tint = if (featureGates.canStartOverlay) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = "Floating Overlay Bubble",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = if (featureGates.canStartOverlay) {
                                        "Drag to move, snaps to screen edge"
                                    } else {
                                        "Overlay permission required"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        if (!featureGates.canStartOverlay && !uiState.showFloatingOverlayPreview) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(
                                    1.dp,
                                    MaterialTheme.colorScheme.secondary.copy(alpha = 0.6f)
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable { openOverlaySettings() }
                                    .testTag("btn_grant_overlay")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = "Grant Overlay",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        maxLines = 1
                                    )
                                }
                            }
                        } else {
                            Surface(
                                shape = CircleShape,
                                color = if (uiState.showFloatingOverlayPreview) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerHigh
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (uiState.showFloatingOverlayPreview) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.6f)
                                    } else {
                                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f)
                                    }
                                ),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable(enabled = featureGates.canStartOverlay || uiState.showFloatingOverlayPreview) {
                                        onToggleOverlayPreview()
                                    }
                                    .testTag("btn_toggle_float")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 14.dp)
                                ) {
                                    Text(
                                        text = if (uiState.showFloatingOverlayPreview) "Hide" else "Preview",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = if (uiState.showFloatingOverlayPreview) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.secondary
                                        }
                                    )
                                }
                            }
                        }
                    }

                    if (!featureGates.canStartOverlay && featureGates.overlayGateReason != null) {
                        Text(
                            text = featureGates.overlayGateReason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Background Listener & Optional Contacts Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isVoiceServiceRunning) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (isVoiceServiceRunning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable { startOrStopVoiceService() }
                        .testTag("btn_toggle_voice_service")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (isVoiceServiceRunning) "Listener ON" else "Start Listener",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isVoiceServiceRunning) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 2
                        )
                    }
                }
                Surface(
                    shape = CircleShape,
                    color = if (hasContactsPermission) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        1.dp,
                        if (hasContactsPermission) MaterialTheme.colorScheme.primary.copy(alpha = 0.5f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !hasContactsPermission) {
                            if (contactsPermanentlyDenied) {
                                onStatusMessage("Opening App Info → Permissions → Contacts.")
                                PermissionSettingsHelper.openAppInfoSettings(
                                    context = context,
                                    onError = onStatusMessage
                                )
                            } else {
                                PermissionSettingsHelper.safeLaunchPermission(
                                    launcher = contactsPermissionLauncher,
                                    permission = Manifest.permission.READ_CONTACTS,
                                    onError = onStatusMessage
                                )
                            }
                        }
                        .testTag("btn_grant_contacts")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = if (hasContactsPermission) "Contacts Ready" else "Match Contacts",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (hasContactsPermission) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 2
                        )
                    }
                }
            }

            VoiceOrbSection(
                uiState = uiState,
                featureGates = featureGates,
                isVoiceServiceRunning = isVoiceServiceRunning,
                audioDb = audioDb,
                isVadOpen = isVadOpen,
                vadThresholdDb = preferences.vadSensitivityDb,
                onMicOrbClick = onMicOrbClick,
                onKillPipeline = onKillPipeline,
                onGrantMicPermission = requestMicOrAppInfo,
                onNavigateToModels = onNavigateToModels
            )

            QuickIntentGrid(onQuickIntent = onQuickIntent)

            Spacer(modifier = Modifier.height(extraScrollBottomPadding))
        }

        // Docked Bottom Area: 5s Safety Confirmation Card or Execution Banner
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .widthIn(max = 520.dp)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            AnimatedVisibility(
                visible = uiState.confirmation != null,
                enter = fadeIn(tween(180)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(140)) + slideOutVertically { it / 2 }
            ) {
                uiState.confirmation?.let { confirm ->
                    SafetyConfirmationCard(
                        state = confirm,
                        onConfirm = onConfirmAction,
                        onManualLaunch = onManualLaunchAction,
                        onCancel = onCancelAction
                    )
                }
            }

            AnimatedVisibility(
                visible = uiState.confirmation == null && uiState.executionBanner != null,
                enter = fadeIn(tween(160)) + slideInVertically { it / 2 },
                exit = fadeOut(tween(130)) + slideOutVertically { it / 2 }
            ) {
                uiState.executionBanner?.let { bannerText ->
                    val isError = uiState.executionBannerIsError
                    val isWarning = uiState.executionBannerIsWarning
                    val container = when {
                        isError -> MaterialTheme.colorScheme.errorContainer
                        isWarning -> MaterialTheme.colorScheme.secondaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    }
                    val content = when {
                        isError -> MaterialTheme.colorScheme.onErrorContainer
                        isWarning -> MaterialTheme.colorScheme.onSecondaryContainer
                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                    }
                    val border = when {
                        isError -> MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                        isWarning -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
                        else -> MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    }
                    val icon = when {
                        isError -> Icons.Filled.ErrorOutline
                        isWarning -> Icons.Filled.Shield
                        else -> Icons.Filled.CheckCircle
                    }
                    TonalCard(
                        containerColor = container,
                        borderColor = border,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    tint = content,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.labelLarge.forBilingualText(bannerText),
                                    color = content
                                )
                            }
                            IconButton(
                                onClick = onDismissBanner,
                                modifier = Modifier.testTag("btn_dismiss_banner")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss feedback",
                                    tint = content,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = uiState.showFloatingOverlayPreview,
            enter = fadeIn(tween(180)),
            exit = fadeOut(tween(150)),
            modifier = Modifier.fillMaxSize()
        ) {
            DraggableOverlayBubble(
                containerWidthPx = containerWidthPx,
                containerHeightPx = containerHeightPx,
                edgeMarginPx = edgeMarginPx,
                bottomReservePx = dockedReservePx,
                isMicEnabled = featureGates.isMicEnabled,
                onTapToSpeak = onMicOrbClick,
                onDismiss = onHideOverlayPreview
            )
        }

        uiState.contactDisambiguation?.let { pending ->
            ContactDisambiguationSheet(
                query = pending.query,
                matches = pending.matches,
                onSelect = onSelectDisambiguatedContact,
                onDismiss = onDismissContactDisambiguation
            )
        }
    }
}
