package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

private val NegaritDarkColorScheme = darkColorScheme(
    primary = NegaritPrimary,
    onPrimary = NegaritOnPrimary,
    primaryContainer = NegaritPrimaryContainer,
    onPrimaryContainer = NegaritOnPrimaryContainer,
    secondary = NegaritSecondary,
    onSecondary = NegaritOnSecondary,
    secondaryContainer = NegaritSecondaryContainer,
    onSecondaryContainer = NegaritOnSecondaryContainer,
    tertiary = NegaritTertiary,
    onTertiary = NegaritOnTertiary,
    tertiaryContainer = NegaritTertiaryContainer,
    onTertiaryContainer = NegaritOnTertiaryContainer,
    error = NegaritError,
    onError = NegaritOnError,
    errorContainer = NegaritErrorContainer,
    onErrorContainer = NegaritOnErrorContainer,
    background = NegaritBackground,
    onBackground = NegaritOnBackground,
    surface = NegaritSurface,
    onSurface = NegaritOnSurface,
    surfaceVariant = NegaritSurfaceVariant,
    onSurfaceVariant = NegaritOnSurfaceVariant,
    outline = NegaritOutline,
    outlineVariant = NegaritOutlineVariant,
    inverseSurface = NegaritInverseSurface,
    inverseOnSurface = NegaritInverseOnSurface,
    inversePrimary = NegaritInversePrimary,
    scrim = NegaritScrim,
    surfaceDim = NegaritSurfaceDim,
    surfaceBright = NegaritSurfaceBright,
    surfaceContainerLowest = NegaritSurfaceContainerLowest,
    surfaceContainerLow = NegaritSurfaceContainerLow,
    surfaceContainer = NegaritSurfaceContainer,
    surfaceContainerHigh = NegaritSurfaceContainerHigh,
    surfaceContainerHighest = NegaritSurfaceContainerHighest
)

val NegaritShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

@Composable
fun NegaritTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = NegaritDarkColorScheme,
        typography = NegaritTypography,
        shapes = NegaritShapes,
        content = content
    )
}
