package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.example.ui.components.TonalCard
import com.example.ui.theme.MonoSmallStyle
import com.example.ui.theme.forBilingualText

@Composable
fun StorageOverviewCard(
    freeStorageLabel: String,
    totalFootprintMb: Int,
    totalAvailableCatalogMb: Int,
    modifier: Modifier = Modifier
) {
    TonalCard(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "የመሳሪያ ማከማቻ / Device Storage",
                    style = MaterialTheme.typography.titleMedium.forBilingualText("የመሳሪያ"),
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = freeStorageLabel,
                    style = MonoSmallStyle,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            val fillFraction = if (totalAvailableCatalogMb > 0) {
                (totalFootprintMb.toFloat() / totalAvailableCatalogMb).coerceIn(0f, 1f)
            } else 0f
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fillFraction.coerceAtLeast(if (totalFootprintMb > 0) 0.06f else 0f))
                        .height(10.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Active Model Footprint",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "$totalFootprintMb MB / $totalAvailableCatalogMb MB",
                    style = MonoSmallStyle,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}
