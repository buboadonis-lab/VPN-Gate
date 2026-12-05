package com.vpngate.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

private val DarkColorScheme = darkColorScheme(
    primary = CobaltDarkPrimary,
    onPrimary = CobaltDarkOnPrimary,
    primaryContainer = CobaltDarkContainer,
    onPrimaryContainer = CobaltContainer,
    secondary = SageDarkSecondary,
    onSecondary = SageDarkOnSecondary,
    secondaryContainer = SageDarkContainer,
    onSecondaryContainer = SageContainer,
    tertiary = TerracottaDark,
    onTertiary = ObsidianBackground,
    background = ObsidianBackground,
    onBackground = CloudDancer,
    surface = CarbonSurface,
    onSurface = CloudDancer,
    surfaceVariant = BasaltSurfaceContainer,
    onSurfaceVariant = DarkMutedInk,
    surfaceContainerLowest = ObsidianBackground,
    surfaceContainerLow = BasaltSurfaceLow,
    surfaceContainer = BasaltSurfaceContainer,
    surfaceContainerHigh = BasaltSurfaceHigh,
    surfaceContainerHighest = BasaltSurfaceHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = M3ErrorDark,
    onError = M3OnErrorDark,
    errorContainer = M3ErrorContainerDark
)

private val LightColorScheme = lightColorScheme(
    primary = CobaltPrimary,
    onPrimary = PureWhite,
    primaryContainer = CobaltContainer,
    onPrimaryContainer = CobaltOnContainer,
    secondary = SageSecondary,
    onSecondary = PureWhite,
    secondaryContainer = SageContainer,
    onSecondaryContainer = SageOnContainer,
    tertiary = TerracottaTertiary,
    onTertiary = PureWhite,
    background = CloudDancer,
    onBackground = InkCharcoal,
    surface = WarmPaper,
    onSurface = InkCharcoal,
    surfaceVariant = AlabasterContainer,
    onSurfaceVariant = InkGraphite,
    surfaceContainerLowest = PureWhite,
    surfaceContainerLow = WarmPaper,
    surfaceContainer = AlabasterContainer,
    surfaceContainerHigh = LimestoneHigh,
    surfaceContainerHighest = LimestoneHighest,
    outline = WarmOutline,
    outlineVariant = WarmOutlineVariant,
    error = M3ErrorLight,
    onError = PureWhite,
    errorContainer = M3ErrorContainerLight
)

object SemanticColors {
    val success: androidx.compose.ui.graphics.Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) StatusSuccessDark else StatusSuccessLight

    val warning: androidx.compose.ui.graphics.Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) StatusWarningDark else StatusWarningLight

    val danger: androidx.compose.ui.graphics.Color
        @Composable
        @ReadOnlyComposable
        get() = if (isSystemInDarkTheme()) StatusDangerDark else StatusDangerLight
}

@Composable
fun VPNGateTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    MaterialTheme(
        colorScheme = colorScheme,
        typography = AppTypography,
        content = content
    )
}
