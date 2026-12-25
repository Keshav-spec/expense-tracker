package com.example.expenses

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape

val FinanceAlertAmber = Color(0xFFFFBA00)

private val Forest = Color(0xFF0C3B2E)
private val ForestDark = Color(0xFF00241A)
private val Sage = Color(0xFF6D9773)
private val Mint = Color(0xFFC0EEC5)
private val Ochre = Color(0xFF7F5623)
private val Canvas = Color(0xFFF9FAF7)
private val Ink = Color(0xFF1A1C1B)
private val Muted = Color(0xFF414945)
private val Border = Color(0xFFC0C8C3)
private val Error = Color(0xFFBA1A1A)

private val FinanceColors = lightColorScheme(
    primary = ForestDark, onPrimary = Color.White,
    primaryContainer = Forest, onPrimaryContainer = Color.White,
    secondary = Color(0xFF3F6747), onSecondary = Color.White,
    secondaryContainer = Mint, onSecondaryContainer = Color(0xFF0F381C),
    tertiary = Ochre, onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDEA6), onTertiaryContainer = Color(0xFF271900),
    background = Canvas, onBackground = Ink,
    surface = Color.White, onSurface = Ink,
    surfaceVariant = Color(0xFFF3F4F1), onSurfaceVariant = Muted,
    surfaceTint = Sage, outline = Color(0xFF717975), outlineVariant = Border,
    error = Error, onError = Color.White,
    errorContainer = Color(0xFFFFDAD5), onErrorContainer = Color(0xFF930009),
    inverseSurface = Color(0xFF2F312F), inverseOnSurface = Color(0xFFF0F1EE),
    inversePrimary = Color(0xFFA2D0BE), scrim = Color.Black.copy(alpha = 0.32f)
)

private val FinanceShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(8.dp),
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

private val FinanceTypography = Typography().run {
    copy(
        displayLarge = displayLarge.copy(fontFamily = FontFamily.SansSerif),
        headlineLarge = headlineLarge.copy(fontFamily = FontFamily.SansSerif),
        headlineMedium = headlineMedium.copy(fontFamily = FontFamily.SansSerif),
        titleLarge = titleLarge.copy(fontFamily = FontFamily.SansSerif),
        titleMedium = titleMedium.copy(fontFamily = FontFamily.SansSerif),
        bodyLarge = bodyLarge.copy(fontFamily = FontFamily.SansSerif),
        bodyMedium = bodyMedium.copy(fontFamily = FontFamily.SansSerif),
        bodySmall = bodySmall.copy(fontFamily = FontFamily.Monospace),
        labelLarge = labelLarge.copy(fontFamily = FontFamily.SansSerif),
        labelMedium = labelMedium.copy(fontFamily = FontFamily.SansSerif),
        labelSmall = labelSmall.copy(fontFamily = FontFamily.Monospace)
    )
}

@Composable
fun FinanceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = FinanceColors, typography = FinanceTypography, shapes = FinanceShapes, content = content)
}
