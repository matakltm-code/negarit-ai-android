package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.model.AccessibilityMode
import com.example.ui.PermissionSettingsHelper
import com.example.ui.components.OfflineStatusBadge
import com.example.ui.components.RestrictedSettingsHelperCard
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.NotoSansEthiopicFamily

@Composable
fun OnboardingScreen(
    accessibilityMode: AccessibilityMode,
    onSelectAccessibilityMode: (AccessibilityMode) -> Unit,
    onGetStarted: () -> Unit,
    modifier: Modifier = Modifier,
    onPermissionsChanged: () -> Unit = {},
    onStatusMessage: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var micGranted by remember {
        mutableStateOf(
            PermissionSettingsHelper.isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)
        )
    }
    var overlayGranted by remember {
        mutableStateOf(PermissionSettingsHelper.canDrawOverlaysSafe(context))
    }
    var micPermanentlyDenied by remember { mutableStateOf(false) }
    var permissionFeedback by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }
    var showOpenAppInfoAction by remember { mutableStateOf(false) }

    fun syncPermissions() {
        val wasMic = micGranted
        val wasOverlay = overlayGranted
        val mic = PermissionSettingsHelper.isPermissionGranted(context, Manifest.permission.RECORD_AUDIO)
        val overlay = PermissionSettingsHelper.canDrawOverlaysSafe(context)
        micGranted = mic
        overlayGranted = overlay
        if (mic) {
            micPermanentlyDenied = false
        }
        if (mic && overlay) {
            permissionFeedback = null
            feedbackIsError = false
            showOpenAppInfoAction = false
        } else if (mic && !wasMic && feedbackIsError) {
            permissionFeedback = null
            feedbackIsError = false
            showOpenAppInfoAction = false
        } else if (overlay && !wasOverlay && !feedbackIsError) {
            permissionFeedback = null
            showOpenAppInfoAction = false
        }
        onPermissionsChanged()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                syncPermissions()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        micGranted = granted || PermissionSettingsHelper.isPermissionGranted(
            context,
            Manifest.permission.RECORD_AUDIO
        )
        if (micGranted) {
            micPermanentlyDenied = false
            permissionFeedback = null
            feedbackIsError = false
            showOpenAppInfoAction = false
        } else {
            val permanentlyDenied = PermissionSettingsHelper.isPermanentlyDenied(
                context = context,
                permission = Manifest.permission.RECORD_AUDIO,
                hasPrompted = true
            )
            micPermanentlyDenied = permanentlyDenied
            val msg = if (permanentlyDenied) {
                "የማይክሮፎን መጠየቂያው ተዘግቷል — እባክዎ App Info → Permissions → Microphone ሄደው ይፍቀዱ። / Mic prompt blocked — tap Open App Info → Permissions → Microphone."
            } else {
                "Microphone permission is required for voice commands."
            }
            permissionFeedback = msg
            feedbackIsError = true
            showOpenAppInfoAction = true
            onStatusMessage?.invoke(msg)
        }
        onPermissionsChanged()
    }

    val addressedCount = (if (micGranted) 1 else 0) + (if (overlayGranted) 1 else 0) + 1

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.statusBars)
            .windowInsetsPadding(WindowInsets.navigationBars),
        contentAlignment = Alignment.TopCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 520.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            // Branding Header
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .border(
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f)),
                                    RoundedCornerShape(16.dp)
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.GraphicEq,
                                contentDescription = "Negarit AI Icon",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "ነጋሪት ድምፅ ረዳት",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = NotoSansEthiopicFamily,
                                    fontWeight = FontWeight.Bold
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Negarit Voice Assistant",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                        }
                    }

                    OfflineStatusBadge(
                        text = "100% Offline",
                        icon = Icons.Filled.CloudOff
                    )
                }

                // Offline Promise Card
                TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "100% ኔትወርክ ሳይኖር የሚሰራ",
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontFamily = NotoSansEthiopicFamily,
                                fontWeight = FontWeight.Bold
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Works 100% Offline — No Internet Required. Your voice stays on your phone. Grant the permissions below to enable local speech control.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Permissions Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "ፈቃዶች / Required Permissions",
                    style = MaterialTheme.typography.labelLarge.copy(fontFamily = NotoSansEthiopicFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$addressedCount / 3 Addressed",
                    style = MonoSmallStyle,
                    color = MaterialTheme.colorScheme.secondary
                )
            }

            // 1. Microphone Permission
            PermissionActionCard(
                icon = Icons.Filled.Mic,
                iconBg = MaterialTheme.colorScheme.primaryContainer,
                iconTint = MaterialTheme.colorScheme.primary,
                title = "Microphone (ድምፅ ለመቅረጽ)",
                description = "Required for local TinyASR speech processing. Essential.",
                footerHint = "Audio never leaves device",
                granted = micGranted,
                badgeText = if (micGranted) "Granted" else "Required",
                badgeContainer = if (micGranted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.errorContainer,
                badgeContent = if (micGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                badgeBorder = if (micGranted) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.error.copy(alpha = 0.35f),
                buttonTag = "btn_mic_perm",
                onActionClick = {
                    if (!micGranted) {
                        if (micPermanentlyDenied) {
                            PermissionSettingsHelper.openAppInfoSettings(
                                context = context,
                                onError = { err ->
                                    permissionFeedback = err
                                    feedbackIsError = true
                                    showOpenAppInfoAction = true
                                    onStatusMessage?.invoke(err)
                                }
                            )
                        } else {
                            PermissionSettingsHelper.safeLaunchPermission(
                                launcher = micLauncher,
                                permission = Manifest.permission.RECORD_AUDIO,
                                onError = { err ->
                                    permissionFeedback = err
                                    feedbackIsError = true
                                    showOpenAppInfoAction = true
                                    onStatusMessage?.invoke(err)
                                }
                            )
                        }
                    } else {
                        syncPermissions()
                    }
                }
            )

            // 2. Overlay Permission
            PermissionActionCard(
                icon = Icons.Filled.PictureInPictureAlt,
                iconBg = MaterialTheme.colorScheme.secondaryContainer,
                iconTint = MaterialTheme.colorScheme.secondary,
                title = "Display Over Other Apps (በሌሎች አፖች ላይ)",
                description = "Optional — opens Android Settings. Find Negarit AI and turn ON 'Display over other apps', then return.",
                footerHint = "Optional • Opens Settings",
                granted = overlayGranted,
                badgeText = if (overlayGranted) "Granted" else "Not Granted",
                badgeContainer = if (overlayGranted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.secondaryContainer,
                badgeContent = if (overlayGranted) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSecondaryContainer,
                badgeBorder = if (overlayGranted) MaterialTheme.colorScheme.primary.copy(alpha = 0.35f) else MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
                buttonTag = "btn_overlay_perm",
                onActionClick = {
                    if (!overlayGranted) {
                        val opened = PermissionSettingsHelper.openOverlaySettings(
                            context = context,
                            onError = { err ->
                                permissionFeedback = err
                                feedbackIsError = true
                                showOpenAppInfoAction = true
                                onStatusMessage?.invoke(err)
                            }
                        )
                        if (opened && !PermissionSettingsHelper.canDrawOverlaysSafe(context)) {
                            permissionFeedback = "በተከፈተው Settings ውስጥ 'Negarit AI' ን መርጠው 'Display over other apps' ያብሩ፣ ከዚያ ይመለሱ። ከታገደ App Info → ⋮ → Allow restricted settings ይጠቀሙ።"
                            feedbackIsError = false
                            showOpenAppInfoAction = true
                        }
                    } else {
                        syncPermissions()
                    }
                }
            )

            permissionFeedback?.let { feedback ->
                TonalCard(
                    containerColor = if (feedbackIsError) {
                        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.7f)
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    },
                    borderColor = if (feedbackIsError) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
                    } else {
                        MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                    },
                    cornerRadius = 12.dp
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = feedback,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (feedbackIsError) {
                                MaterialTheme.colorScheme.onErrorContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.testTag("onboarding_permission_feedback")
                        )
                        if (showOpenAppInfoAction) {
                            OutlinedButton(
                                onClick = {
                                    PermissionSettingsHelper.openAppInfoSettings(
                                        context = context,
                                        onError = { err ->
                                            permissionFeedback = err
                                            feedbackIsError = true
                                            onStatusMessage?.invoke(err)
                                        }
                                    )
                                },
                                shape = CircleShape,
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("btn_feedback_open_app_info")
                            ) {
                                Text(
                                    text = "Open App Info / የአፕ መረጃ ክፈት",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = NotoSansEthiopicFamily
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 3. Accessibility Guidance Card
            AccessibilityModeSelector(
                accessibilityMode = accessibilityMode,
                onSelectAccessibilityMode = onSelectAccessibilityMode
            )

            RestrictedSettingsHelperCard(
                highlighted = accessibilityMode == AccessibilityMode.ADVANCED_SCREEN_CONTROL,
                onOpenSettingsError = { err ->
                    permissionFeedback = err
                    feedbackIsError = true
                    showOpenAppInfoAction = true
                    onStatusMessage?.invoke(err)
                }
            )

            Spacer(modifier = Modifier.height(4.dp))

            // Primary CTA (gated by micGranted — or allow user to grant inside card)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onGetStarted,
                    enabled = micGranted,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                        disabledContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.32f),
                        disabledContentColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.55f)
                    ),
                    contentPadding = PaddingValues(vertical = 14.dp, horizontal = 24.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .testTag("btn_get_started")
                ) {
                    Text(
                        text = "ጀምር / Get Started",
                        style = MaterialTheme.typography.labelLarge.copy(
                            fontFamily = NotoSansEthiopicFamily,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = if (micGranted) {
                        "Amharic TinyASR (35 MB) pre-loaded & ready"
                    } else {
                        "Grant Microphone permission above to continue"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
