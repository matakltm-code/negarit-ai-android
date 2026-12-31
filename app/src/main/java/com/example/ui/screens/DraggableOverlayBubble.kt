package com.example.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
fun DraggableOverlayBubble(
    containerWidthPx: Float,
    containerHeightPx: Float,
    edgeMarginPx: Float,
    bottomReservePx: Float,
    isMicEnabled: Boolean,
    onTapToSpeak: () -> Unit,
    onDismiss: () -> Unit
) {
    var bubbleSize by remember { mutableStateOf(IntSize.Zero) }
    var isDragging by remember { mutableStateOf(false) }
    var snappedRight by remember { mutableStateOf(true) }
    var rawX by remember { mutableFloatStateOf(-1f) }
    var rawY by remember { mutableFloatStateOf(-1f) }

    val minX = edgeMarginPx
    val maxX = (containerWidthPx - bubbleSize.width - edgeMarginPx).coerceAtLeast(minX)
    val minY = edgeMarginPx
    val maxY = (containerHeightPx - bubbleSize.height - bottomReservePx).coerceAtLeast(minY)

    val restX = if (snappedRight) maxX else minX
    val restY = if (rawY < 0f) maxY else rawY.coerceIn(minY, maxY)

    val targetOffset = if (isDragging && rawX >= 0f && rawY >= 0f) {
        IntOffset(rawX.coerceIn(minX, maxX).roundToInt(), rawY.coerceIn(minY, maxY).roundToInt())
    } else {
        IntOffset(restX.roundToInt(), restY.roundToInt())
    }

    val animatedOffset by animateIntOffsetAsState(
        targetValue = targetOffset,
        animationSpec = if (isDragging) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMediumLow)
        },
        label = "overlaySnap"
    )

    Box(modifier = Modifier.fillMaxSize()) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer,
            border = BorderStroke(2.dp, MaterialTheme.colorScheme.secondary),
            modifier = Modifier
                .offset { animatedOffset }
                .onSizeChanged { bubbleSize = it }
                .pointerInput(containerWidthPx, containerHeightPx, bottomReservePx, bubbleSize) {
                    detectDragGestures(
                        onDragStart = {
                            isDragging = true
                            rawX = if (rawX < 0f) restX else rawX.coerceIn(minX, maxX)
                            rawY = if (rawY < 0f) restY else rawY.coerceIn(minY, maxY)
                        },
                        onDrag = { change, dragAmount ->
                            change.consume()
                            rawX = (rawX + dragAmount.x).coerceIn(minX, maxX)
                            rawY = (rawY + dragAmount.y).coerceIn(minY, maxY)
                        },
                        onDragEnd = {
                            isDragging = false
                            val centerX = rawX + bubbleSize.width / 2f
                            snappedRight = centerX >= containerWidthPx / 2f
                            rawX = if (snappedRight) maxX else minX
                            rawY = rawY.coerceIn(minY, maxY)
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                }
                .testTag("floating_overlay_bubble")
        ) {
            Row(
                modifier = Modifier.padding(start = 8.dp, end = 2.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .alpha(if (isMicEnabled) 1f else 0.55f)
                        .clickable(enabled = isMicEnabled) { onTapToSpeak() }
                        .padding(vertical = 4.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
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
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            text = "Tap • Drag to snap",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("btn_close_overlay_bubble")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Hide floating overlay preview",
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
