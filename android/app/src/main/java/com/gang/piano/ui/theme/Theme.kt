package com.gang.piano.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** 右手蓝、左手橙，是一对色弱友好的对比色。 */
val RightHandColor = Color(0xFF1D6FF2)
val LeftHandColor = Color(0xFFE8642B)

val PaperColor = Color(0xFFFDFBF7)
val InkColor = Color(0xFF1B1B1F)
val MutedColor = Color(0xFF6B6B72)

private val LightScheme = lightColorScheme(
    primary = Color(0xFF1D6FF2),
    onPrimary = Color.White,
    secondary = Color(0xFFE8642B),
    background = PaperColor,
    onBackground = InkColor,
    surface = Color.White,
    onSurface = InkColor,
    surfaceVariant = Color(0xFFF1EEE8),
    onSurfaceVariant = MutedColor
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF6FA8FF),
    onPrimary = Color(0xFF0B1B33),
    secondary = Color(0xFFFF9B6E),
    background = Color(0xFF14161A),
    onBackground = Color(0xFFE8E8EA),
    surface = Color(0xFF1C1F24),
    onSurface = Color(0xFFE8E8EA),
    surfaceVariant = Color(0xFF262A31),
    onSurfaceVariant = Color(0xFFA8ADB8)
)

// 谱架距离看，字号整体放大一档
private val AppTypography = Typography(
    displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium),
    titleMedium = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
    labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
)

@Composable
fun GangPianoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = AppTypography,
        content = content
    )
}
