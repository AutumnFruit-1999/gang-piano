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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** 右手蓝、左手橙，是一对色弱友好的对比色（默认配色）。 */
val RightHandColor = Color(0xFF1D6FF2)
val LeftHandColor = Color(0xFFE8642B)

/** 配色方案：每种方案的 (右手, 左手) 都是色弱友好的对比色对。 */
data class HandColors(
    val right: Color,
    val left: Color,
)

val HandColorSchemes =
    mapOf(
        "blue_orange" to HandColors(Color(0xFF1D6FF2), Color(0xFFE8642B)),
        "green_purple" to HandColors(Color(0xFF16A34A), Color(0xFF9333EA)),
        "red_teal" to HandColors(Color(0xFFDC2626), Color(0xFF0D9488)),
    )

fun handColorsOf(scheme: String): HandColors = HandColorSchemes[scheme] ?: HandColorSchemes["blue_orange"]!!

/**
 * 同一个语义色拆成"图形"和"文字"两档。
 * 图形只需 3:1，文字要 4.5:1 —— 混用一定会在某一端掉下去：
 * 橙底白字只有 3.34:1，所以按钮底和强调文字用深一档的橙。
 */
val LeftHandText = Color(0xFFC2410C)
val RightHandText = Color(0xFF1A63D8)

val PaperColor = Color(0xFFFDFBF7)
val InkColor = Color(0xFF1B1B1F)
val MutedColor = Color(0xFF6B6B72)

/** M3 推荐的 WindowSizeClass 分档阈值。 */
object WindowSize {
    val CompactMax = 600.dp // ≤600 Compact（手机竖屏、小平板竖屏）
    val MediumMax = 840.dp // 601-840 Medium（平板竖屏、折叠屏展开）
    // >840 Expanded（平板横屏、桌面）
}

/** 间距只保留 4 的倍数六档，别再出现 6/10/14/18 这种野生值。 */
object Space {
    val xs = 4.dp
    val sm = 8.dp
    val md = 12.dp
    val lg = 16.dp
    val xl = 24.dp
    val xxl = 32.dp
}

/** 跟练页的关键尺寸，集中在这里避免各页面各写一套。 */
object PracticeMetrics {
    /** 谱面面板高度：默认折叠，需要时展开 */
    val ScorePanel = 160.dp
    val Keyboard = 116.dp

    /** 白键宽度上限，超出后键盘收窄居中，别把 16 个键拉满整屏 */
    val KeyMaxWidth = 56.dp

    /** 主操作按钮尺寸 */
    val PlayButton = 56.dp
    val ControlBar = 64.dp
}

private val LightScheme =
    lightColorScheme(
        primary = Color(0xFF1D6FF2),
        onPrimary = Color.White,
        secondary = Color(0xFFE8642B),
        onSecondary = Color.White,
        // 选中态（FilterChip / 分段控件）也走品牌蓝，别用 M3 默认的浅紫
        secondaryContainer = Color(0xFFDCE8FF),
        onSecondaryContainer = Color(0xFF0B3A8F),
        background = PaperColor,
        onBackground = InkColor,
        surface = Color.White,
        onSurface = InkColor,
        surfaceVariant = Color(0xFFF1EEE8),
        onSurfaceVariant = MutedColor,
    )

private val DarkScheme =
    darkColorScheme(
        primary = Color(0xFF6FA8FF),
        onPrimary = Color(0xFF0B1B33),
        secondary = Color(0xFFFF9B6E),
        onSecondary = Color(0xFF34130A),
        secondaryContainer = Color(0xFF1E3A63),
        onSecondaryContainer = Color(0xFFCFE0FF),
        background = Color(0xFF14161A),
        onBackground = Color(0xFFE8E8EA),
        surface = Color(0xFF1C1F24),
        onSurface = Color(0xFFE8E8EA),
        surfaceVariant = Color(0xFF262A31),
        onSurfaceVariant = Color(0xFFA8ADB8),
    )

// 谱架距离看，字号整体放大一档
private val AppTypography =
    Typography(
        displaySmall = TextStyle(fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.SemiBold),
        headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 34.sp, fontWeight = FontWeight.SemiBold),
        titleLarge = TextStyle(fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Medium),
        titleMedium = TextStyle(fontSize = 19.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium),
        bodyLarge = TextStyle(fontSize = 17.sp, lineHeight = 26.sp),
        bodyMedium = TextStyle(fontSize = 15.sp, lineHeight = 22.sp),
        // 卡片里的次级信息：作曲、说明文字。和标题拉开 6sp，层级才立得起来
        bodySmall = TextStyle(fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
        // 元信息：BPM、时长、进度、标签
        labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Medium),
        labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium),
    )

@Composable
fun GangPianoTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkScheme else LightScheme,
        typography = AppTypography,
        content = content,
    )
}
