package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.Sms
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.ui.theme.forBilingualText

@Composable
fun QuickIntentGrid(
    onQuickIntent: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "ፈጣን ትዕዛዞች / Quick Intents",
                style = MaterialTheme.typography.titleMedium.forBilingualText("ፈጣን"),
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
            .heightIn(min = 98.dp)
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
                    style = MaterialTheme.typography.labelSmall.forBilingualText(spec.badgeAm),
                    color = MaterialTheme.colorScheme.secondary
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = spec.titleEn,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = spec.subtitleAm,
                    style = MaterialTheme.typography.bodySmall.forBilingualText(spec.subtitleAm),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2
                )
            }
        }
    }
}
