package com.gang.piano.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.gang.piano.domain.HandColorScheme

// ── 品牌色 ───────────────────────────────────────────────
val BrandRed = Color(0xFFC20C0C)
val BrandRedAccent = Color(0xFFE03A3A)
val BrandRedContainer = Color(0xFFFFE5E5)
val OnBrandRedContainer = Color(0xFF7A0707)

// ── 中性色 ───────────────────────────────────────────────
val PaperColor = Color(0xFFFDFBF7)
val InkColor = Color(0xFF1B1B1F)
val MutedColor = Color(0xFF6B6B72)

// ── 语义色（图形档 ≥ 3:1，文字档 ≥ 4.5:1） ─────────────
val SuccessColor = Color(0xFF16A34A)
val SuccessTextColor = Color(0xFF0D6E31)
val WarningColor = Color(0xFFF59E0B)
val WarningTextColor = Color(0xFF92610A)
val ErrorColor = Color(0xFFDC2626)
val ErrorTextColor = Color(0xFFB91C1C)
val InfoColor = Color(0xFF2563EB)
val InfoTextColor = Color(0xFF1D4ED8)

// ── 手部配色（独立于品牌色，仅用于音符） ────────────────

/** 右手蓝、左手橙，是一对色弱友好的对比色（默认配色）。 */
val RightHandColor = Color(0xFF1D6FF2)
val LeftHandColor = Color(0xFFE8642B)

/**
 * 同一个语义色拆成"图形"和"文字"两档。
 * 图形只需 3:1，文字要 4.5:1。
 */
val LeftHandText = Color(0xFFC2410C)
val RightHandText = Color(0xFF1A63D8)

data class HandColors(
    val right: Color,
    val left: Color,
)

/** domain 枚举 → UI 颜色值。when 穷举保证新增枚举值编译器直接报错。 */
val HandColorScheme.colors: HandColors
    get() =
        when (this) {
            HandColorScheme.BLUE_ORANGE -> HandColors(Color(0xFF1D6FF2), Color(0xFFE8642B))
            HandColorScheme.GREEN_PURPLE -> HandColors(Color(0xFF16A34A), Color(0xFF9333EA))
            HandColorScheme.RED_TEAL -> HandColors(Color(0xFFDC2626), Color(0xFF0D9488))
        }

// ── 明暗 ColorScheme ────────────────────────────────────
internal val LightScheme =
    lightColorScheme(
        primary = BrandRed,
        onPrimary = Color.White,
        secondary = BrandRedAccent,
        onSecondary = Color.White,
        secondaryContainer = BrandRedContainer,
        onSecondaryContainer = OnBrandRedContainer,
        background = PaperColor,
        onBackground = InkColor,
        surface = Color.White,
        onSurface = InkColor,
        surfaceVariant = Color(0xFFF1EEE8),
        onSurfaceVariant = MutedColor,
        error = ErrorColor,
        onError = Color.White,
    )

/** 暗色主题的 primary：比 BrandRedAccent 稍亮以满足 WCAG AA 4.5:1 对比度。 */
private val DarkPrimary = Color(0xFFE54444)

internal val DarkScheme =
    darkColorScheme(
        primary = DarkPrimary,
        onPrimary = Color(0xFF1A0505),
        secondary = Color(0xFFFF8A8A),
        onSecondary = Color(0xFF340505),
        secondaryContainer = Color(0xFF5C1515),
        onSecondaryContainer = Color(0xFFFFDADA),
        background = Color(0xFF121212),
        onBackground = Color(0xFFE8E8EA),
        surface = Color(0xFF1E1E1E),
        onSurface = Color(0xFFE8E8EA),
        surfaceVariant = Color(0xFF2A2A2A),
        onSurfaceVariant = Color(0xFFA8ADB8),
        error = Color(0xFFFF6B6B),
        onError = Color(0xFF340505),
    )
