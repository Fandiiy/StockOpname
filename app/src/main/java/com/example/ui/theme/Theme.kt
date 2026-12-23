package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

private val LightColorScheme = lightColorScheme(
    primary = BrandTeal,
    onPrimary = Color.White,
    primaryContainer = BrandTealLight,
    onPrimaryContainer = BrandTealDark,
    secondary = BrandNavy,
    onSecondary = Color.White,
    secondaryContainer = BrandSurfaceVariantLight,
    onSecondaryContainer = BrandNavy,
    tertiary = StatusWarning,
    onTertiary = Color.White,
    tertiaryContainer = StatusWarningContainer,
    onTertiaryContainer = Color(0xFF92400E),
    background = BrandSurfaceLight,
    onBackground = BrandNavy,
    surface = BrandCardLight,
    onSurface = BrandNavy,
    surfaceVariant = BrandSurfaceVariantLight,
    onSurfaceVariant = BrandSlateMuted,
    outline = BrandOutlineLight,
    outlineVariant = BrandOutlineSoftLight,
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorContainer,
    onErrorContainer = Color(0xFF991B1B)
)

private val DarkColorScheme = darkColorScheme(
    primary = BrandTealDarkTheme,
    onPrimary = Color(0xFF042F2E),
    primaryContainer = BrandTealContainerDark,
    onPrimaryContainer = BrandTealLight,
    secondary = BrandOnDark,
    onSecondary = BrandNavy,
    secondaryContainer = BrandSurfaceVariantDark,
    onSecondaryContainer = BrandOnDark,
    tertiary = Color(0xFFFBBF24),
    onTertiary = Color(0xFF451A03),
    tertiaryContainer = StatusWarningDarkContainer,
    onTertiaryContainer = Color(0xFFFDE68A),
    background = BrandBackgroundDark,
    onBackground = BrandOnDark,
    surface = BrandSurfaceDark,
    onSurface = BrandOnDark,
    surfaceVariant = BrandSurfaceVariantDark,
    onSurfaceVariant = BrandOnDarkMuted,
    outline = BrandOutlineDark,
    outlineVariant = Color(0xFF243045),
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = StatusErrorDarkContainer,
    onErrorContainer = Color(0xFFFECACA)
)

@Immutable
data class SemanticColors(
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val info: Color,
    val infoContainer: Color
)

val LocalSemanticColors = staticCompositionLocalOf {
    SemanticColors(
        success = StatusSuccess,
        successContainer = StatusSuccessContainer,
        warning = StatusWarning,
        warningContainer = StatusWarningContainer,
        info = StatusInfo,
        infoContainer = StatusInfoContainer
    )
}

private val AppShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun StokOpnameTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme
    val semanticColors = if (darkTheme) {
        SemanticColors(
            success = Color(0xFF34D399),
            successContainer = StatusSuccessDarkContainer,
            warning = Color(0xFFFBBF24),
            warningContainer = StatusWarningDarkContainer,
            info = Color(0xFF38BDF8),
            infoContainer = Color(0xFF0C4A6E)
        )
    } else {
        SemanticColors(
            success = StatusSuccess,
            successContainer = StatusSuccessContainer,
            warning = StatusWarning,
            warningContainer = StatusWarningContainer,
            info = StatusInfo,
            infoContainer = StatusInfoContainer
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        LocalSemanticColors provides semanticColors
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AppShapes,
            content = content
        )
    }
}
