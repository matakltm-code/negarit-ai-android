package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.UserPreferences
import com.example.ui.PendingConfirmationState
import com.example.ui.VoiceHubUiState
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.NotoSansEthiopicFamily
import com.example.ui.theme.bilingualFontFamily
import kotlin.math.ceil

@Composable
fun VoiceHubScreen(
    uiState: VoiceHubUiState,
    preferences: UserPreferences,
    onMicOrbClick: () -> Unit,
    onQuickIntent: (String) -> Unit,
    onConfirmAction: () -> Unit,
    onCancelAction: () -> Unit,
    onDismissBanner: () -> Unit,
    onToggleOverlayPreview: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentAlignment = Alignment.TopCenter
    ) {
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
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontFamily = bilingualFontFamily(preferences.selectedLanguage.statusLabel)
                            ),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "TinyASR 35MB • Ready",
                        style = MonoSmallStyle,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            // Floating Overlay Preview Banner
            TonalCard(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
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
                                .background(MaterialTheme.colorScheme.primaryContainer)
                                .border(
                                    BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
                                    CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Mic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = "Floating Overlay Bubble",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Preview how Negarit floats over other apps",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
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
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                            } else {
                                MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
                            }
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable { onToggleOverlayPreview() }
                            .testTag("btn_toggle_float")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 14.dp)
                        ) {
                            Text(
                                text = if (uiState.showFloatingOverlayPreview) "Hide" else "Preview",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (uiState.showFloatingOverlayPreview) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.secondary
                                }
                            )
                        }
                    }
                }
            }

            // Centerpiece: Pulsating Voice Orb + Live Transcript Box
            TonalCard(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                cornerRadius = 24.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    PulsingVoiceOrb(
                        isListening = uiState.isListening,
                        onClick = onMicOrbClick
                    )

                    Text(
                        text = if (uiState.isListening) {
                            "እያዳመጠ ነው... / Listening..."
                        } else {
                            "ለመናገር ይጫኑ / Tap to Speak"
                        },
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = NotoSansEthiopicFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )

                    // Live Local Transcript Box
                    TonalCard(
                        containerColor = MaterialTheme.colorScheme.surfaceContainer,
                        cornerRadius = 12.dp
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Live Local Transcript",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = uiState.transcriptText,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    fontFamily = bilingualFontFamily(uiState.transcriptText)
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                thickness = 1.dp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiState.extractedIntentText,
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontFamily = bilingualFontFamily(uiState.extractedIntentText)
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = uiState.tierLatencyTag,
                                    style = MonoSmallStyle,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }
                    }
                }
            }

            // Active 5-Second Safety Confirmation Card
            AnimatedVisibility(
                visible = uiState.confirmation != null,
                enter = fadeIn(tween(200)) + slideInVertically { it / 4 },
                exit = fadeOut(tween(150))
            ) {
                uiState.confirmation?.let { confirm ->
                    SafetyConfirmationCard(
                        state = confirm,
                        onConfirm = onConfirmAction,
                        onCancel = onCancelAction
                    )
                }
            }

            // Execution Feedback Banner
            AnimatedVisibility(visible = uiState.executionBanner != null) {
                uiState.executionBanner?.let { bannerText ->
                    val isWarning = uiState.executionBannerIsWarning
                    TonalCard(
                        containerColor = if (isWarning) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.primaryContainer
                        },
                        borderColor = if (isWarning) {
                            MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)
                        } else {
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                        }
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
                                    imageVector = if (isWarning) Icons.Filled.Shield else Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = if (isWarning) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontFamily = bilingualFontFamily(bannerText)
                                    ),
                                    color = if (isWarning) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    }
                                )
                            }
                            IconButton(
                                onClick = onDismissBanner,
                                modifier = Modifier.testTag("btn_dismiss_banner")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Dismiss feedback",
                                    tint = if (isWarning) {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Quick Deterministic Action Shortcuts (2x3 Grid)
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "ፈጣን ትዕዛዞች / Quick Intents",
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = NotoSansEthiopicFamily),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap to simulate",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val tiles = listOf(
                    QuickIntentSpec(Icons.Filled.Call, MaterialTheme.colorScheme.primary, "ስልክ", "Call Contact", "ለአበበ ደውል", "ለአበበ ደውል", "tile_call"),
                    QuickIntentSpec(Icons.Filled.Sms, MaterialTheme.colorScheme.primary, "መልዕክት", "Send SMS", "ለኤልሳ ላክ", "መልዕክት ለኤልሳ ላክ፡ ሰላም ነው", "tile_sms"),
                    QuickIntentSpec(Icons.Filled.AccountBalanceWallet, MaterialTheme.colorScheme.secondary, "ቴሌብር", "Open Telebirr", "ቴሌብር ክፈት", "ቴሌብር ክፈት", "tile_telebirr"),
                    QuickIntentSpec(Icons.Filled.Alarm, MaterialTheme.colorScheme.primary, "ማንቂያ", "Set Alarm", "12፡30 አድርግ", "ማንቂያ ሰዓት 12፡30 አድርግ", "tile_alarm"),
                    QuickIntentSpec(Icons.Filled.FlashlightOn, MaterialTheme.colorScheme.tertiary, "ፍላሽ", "Flashlight", "ፍላሽ አብራ", "ፍላሽ አብራ", "tile_flash"),
                    QuickIntentSpec(Icons.Filled.EditNote, MaterialTheme.colorScheme.primary, "ማስታወሻ", "Take Note", "ማስታወሻ ያዝ", "ማስታወሻ ያዝ፡ ስብሰባ አለኝ", "tile_note")
                )

                tiles.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        pair.forEach { tile ->
                            QuickIntentTile(
                                spec = tile,
                                onClick = { onQuickIntent(tile.transcript) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }

        // Floating Overlay Simulator Bubble
        AnimatedVisibility(
            visible = uiState.showFloatingOverlayPreview,
            enter = fadeIn(tween(180)) + slideInVertically { it },
            exit = fadeOut(tween(150)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 16.dp, bottom = 16.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable { onMicOrbClick() }
                    .testTag("floating_overlay_bubble")
            ) {
                Row(
                    modifier = Modifier.padding(start = 8.dp, end = 14.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.GraphicEq,
                            contentDescription = "Overlay voice trigger",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "Negarit Overlay",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Tap anywhere to speak",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PulsingVoiceOrb(
    isListening: Boolean,
    onClick: () -> Unit
) {
    val infinite = rememberInfiniteTransition(label = "orbPulse")
    val ringScale by infinite.animateFloat(
        initialValue = 1f,
        targetValue = 1.42f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringScale"
    )
    val ringAlpha by infinite.animateFloat(
        initialValue = 0.55f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(1200, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "ringAlpha"
    )

    Box(
        modifier = Modifier.size(136.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isListening) {
            Box(
                modifier = Modifier
                    .size(112.dp)
                    .scale(ringScale)
                    .alpha(ringAlpha)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(
                2.dp,
                if (isListening) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.primary
            ),
            modifier = Modifier
                .size(112.dp)
                .clip(CircleShape)
                .clickable { onClick() }
                .testTag("btn_voice_orb")
        ) {
            Box(contentAlignment = Alignment.Center) {
                if (isListening) {
                    AnimatedWaveformBars()
                } else {
                    Icon(
                        imageVector = Icons.Filled.Mic,
                        contentDescription = "Tap to Speak",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AnimatedWaveformBars() {
    val infinite = rememberInfiniteTransition(label = "wave")
    val barHeights = listOf(0, 100, 220, 140, 280).mapIndexed { index, delayMs ->
        infinite.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 520, delayMillis = delayMs, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar$index"
        )
    }

    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.height(34.dp)
    ) {
        barHeights.forEachIndexed { i, anim ->
            val color = if (i % 2 == 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary
            Box(
                modifier = Modifier
                    .width(5.dp)
                    .height((28f * anim.value).dp.coerceAtLeast(6.dp))
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
private fun SafetyConfirmationCard(
    state: PendingConfirmationState,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    val fraction = (state.remainingSeconds / state.totalSeconds).coerceIn(0f, 1f)
    val secsLeft = ceil(state.remainingSeconds).toInt().coerceAtLeast(1)

    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        borderColor = if (state.isHardBlockedByPolicy) {
            MaterialTheme.colorScheme.error
        } else {
            MaterialTheme.colorScheme.secondary
        },
        borderWidth = 2.dp,
        cornerRadius = 20.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = "Safety confirmation",
                        tint = if (state.isHardBlockedByPolicy) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "እርምጃውን ያረጋግጡ / Confirm Action",
                            style = MaterialTheme.typography.titleMedium.copy(fontFamily = NotoSansEthiopicFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = state.plan.englishSummary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (state.isHardBlockedByPolicy) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                    }
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "${secsLeft}s",
                    style = MonoSmallStyle,
                    color = MaterialTheme.colorScheme.tertiary
                )
            }

            // Countdown Progress Track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(
                            if (state.isHardBlockedByPolicy) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.secondary
                            }
                        )
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCancel,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_cancel")
                ) {
                    Text(
                        text = "ሰርዝ / CANCEL",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = NotoSansEthiopicFamily),
                        maxLines = 1
                    )
                }
                Button(
                    onClick = onConfirm,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    contentPadding = PaddingValues(vertical = 12.dp, horizontal = 12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("btn_confirm_ok")
                ) {
                    Text(
                        text = "አረጋግጥ / CONFIRM",
                        style = MaterialTheme.typography.labelLarge.copy(fontFamily = NotoSansEthiopicFamily),
                        maxLines = 1
                    )
                }
            }
        }
    }
}

private data class QuickIntentSpec(
    val icon: ImageVector,
    val iconTint: Color,
    val badgeAm: String,
    val titleEn: String,
    val subtitleAm: String,
    val transcript: String,
    val testTag: String
)

@Composable
private fun QuickIntentTile(
    spec: QuickIntentSpec,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .heightIn(min = 92.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick() }
            .testTag(spec.testTag),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = spec.icon,
                    contentDescription = spec.titleEn,
                    tint = spec.iconTint,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = spec.badgeAm,
                    style = MaterialTheme.typography.labelSmall.copy(fontFamily = NotoSansEthiopicFamily),
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = spec.titleEn,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = spec.subtitleAm,
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = NotoSansEthiopicFamily),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
