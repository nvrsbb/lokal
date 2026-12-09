package com.lokal.studio.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object StudioColors {
    val Canvas = Color(0xFF0B0D12)
    val Surface = Color(0xFF131722)
    val SurfaceElevated = Color(0xFF1B2130)
    val Border = Color(0xFF283145)
    val TextPrimary = Color(0xFFF1F5F9)
    val TextSecondary = Color(0xFF94A3B8)
    val Amber = Color(0xFFF59E0B)
    val AmberDim = Color(0xFF3A280A)
    val Cyan = Color(0xFF38BDF8)
    val CyanDim = Color(0xFF0D283A)
    val Emerald = Color(0xFF10B981)
    val EmeraldDim = Color(0xFF0A2E24)
    val Rose = Color(0xFFF43F5E)
    val RoseDim = Color(0xFF3A101B)
}

private val DarkroomColorScheme = darkColorScheme(
    primary = StudioColors.Amber,
    onPrimary = Color(0xFF140D02),
    primaryContainer = StudioColors.AmberDim,
    onPrimaryContainer = Color(0xFFFDE68A),
    secondary = StudioColors.Cyan,
    onSecondary = Color(0xFF041A26),
    secondaryContainer = StudioColors.CyanDim,
    onSecondaryContainer = Color(0xFFBAE6FD),
    tertiary = StudioColors.Emerald,
    onTertiary = Color(0xFF022016),
    background = StudioColors.Canvas,
    onBackground = StudioColors.TextPrimary,
    surface = StudioColors.Surface,
    onSurface = StudioColors.TextPrimary,
    surfaceVariant = StudioColors.SurfaceElevated,
    onSurfaceVariant = StudioColors.TextSecondary,
    outline = StudioColors.Border,
    error = StudioColors.Rose,
    onError = Color.White,
    errorContainer = StudioColors.RoseDim,
    onErrorContainer = Color(0xFFFECDD3),
)

val StudioTypography = Typography(
    titleLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 13.sp,
        lineHeight = 18.sp,
        letterSpacing = 0.2.sp,
    ),
    bodyMedium = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelMedium = TextStyle(
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Monospace,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

val MonoPromptStyle = TextStyle(
    fontFamily = FontFamily.Monospace,
    fontSize = 12.5.sp,
    lineHeight = 19.sp,
    color = StudioColors.TextPrimary,
)

@Composable
fun LokalStudioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkroomColorScheme,
        typography = StudioTypography,
        content = content,
    )
}
