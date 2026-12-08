package com.alpharail.seekerpulse.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.alpharail.seekerpulse.model.RiskLevel

object SeekerColors {
    val ObsidianBg = Color(0xFF07090F)
    val CardSurface = Color(0xFF0F1420)
    val ElevatedSurface = Color(0xFF161D2F)
    val BorderStroke = Color(0xFF232D45)

    val SolanaMint = Color(0xFF14F195)
    val SolanaPurple = Color(0xFF9945FF)
    val SeekerCyan = Color(0xFF00D4FF)

    val TextPrimary = Color(0xFFF3F6FC)
    val TextSecondary = Color(0xFF94A3B8)
    val TextMuted = Color(0xFF64748B)

    val RiskLow = Color(0xFF14F195)
    val RiskMedium = Color(0xFFFFB020)
    val RiskHigh = Color(0xFFFF6B35)
    val RiskCritical = Color(0xFFFF3B5C)
}

fun riskColor(level: RiskLevel): Color = when (level) {
    RiskLevel.LOW -> SeekerColors.RiskLow
    RiskLevel.MEDIUM -> SeekerColors.RiskMedium
    RiskLevel.HIGH -> SeekerColors.RiskHigh
    RiskLevel.CRITICAL -> SeekerColors.RiskCritical
}

private val DarkScheme = darkColorScheme(
    primary = SeekerColors.SolanaMint,
    onPrimary = Color(0xFF03140C),
    secondary = SeekerColors.SolanaPurple,
    onSecondary = Color.White,
    tertiary = SeekerColors.SeekerCyan,
    background = SeekerColors.ObsidianBg,
    onBackground = SeekerColors.TextPrimary,
    surface = SeekerColors.CardSurface,
    onSurface = SeekerColors.TextPrimary,
    surfaceVariant = SeekerColors.ElevatedSurface,
    onSurfaceVariant = SeekerColors.TextSecondary,
    outline = SeekerColors.BorderStroke,
    error = SeekerColors.RiskCritical
)

private val AppTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp
    )
)

@Composable
fun SeekerPulseTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkScheme,
        typography = AppTypography,
        content = content
    )
}
