package com.gang.piano.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.gang.piano.domain.HandColorScheme

// ── 品牌色 ───────────────────────────────────────────────
val BrandRed = Color(0xFFA24E39)
val BrandRedAccent = Color(0xFFA9533D)
val BrandRedContainer = Color(0xFFF1E3D9)
val OnBrandRedContainer = Color(0xFF713B2A)

// ── 中性色 ───────────────────────────────────────────────
val PaperColor = Color(0xFFF5F2EA)
val InkColor = Color(0xFF30372F)
val MutedColor = Color(0xFF676D60)

// ── 语义色（图形档 ≥ 3:1，文字档 ≥ 4.5:1） ─────────────
val SuccessColor = Color(0xFF168542)
val SuccessTextColor = Color(0xFF0D6E31)
val WarningColor = Color(0xFFF59E0B)
val WarningTextColor = Color(0xFF92610A)
val ErrorColor = Color(0xFFDC2626)
val ErrorTextColor = Color(0xFFB91C1C)
val InfoColor = Color(0xFF2563EB)
val InfoTextColor = Color(0xFF1D4ED8)

// ── 手部配色（独立于品牌色，仅用于音符） ────────────────

/** 琴房配色：右手赭色，左手青色。 */
val RightHandColor = Color(0xFFAC7440)
val LeftHandColor = Color(0xFF4E8185)

/**
 * 同一个语义色拆成"图形"和"文字"两档。
 * 图形只需 3:1，文字要 4.5:1。
 */
val LeftHandText = Color(0xFF38686C)
val RightHandText = Color(0xFF855124)

data class HandColors(
    val right: Color,
    val left: Color,
)

/** domain 枚举 → UI 颜色值。when 穷举保证新增枚举值编译器直接报错。 */
val HandColorScheme.colors: HandColors
    get() =
        when (this) {
            HandColorScheme.BLUE_ORANGE -> HandColors(Color(0xFFAC7440), Color(0xFF4E8185))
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
        surface = Color(0xFFFCFAF5),
        outline = Color(0xFF929781),
        outlineVariant = Color(0xFFDEDED2),
        onSurface = InkColor,
        surfaceVariant = Color(0xFFEEECE3),
        onSurfaceVariant = MutedColor,
        error = ErrorColor,
        onError = Color.White,
    )

/** 暗色主题的 primary：比 BrandRedAccent 稍亮以满足 WCAG AA 4.5:1 对比度。 */
private val DarkPrimary = Color(0xFFE2AA8F)

internal val DarkScheme =
    darkColorScheme(
        primary = DarkPrimary,
        onPrimary = Color(0xFF1A0505),
        secondary = Color(0xFFDAB799),
        onSecondary = Color(0xFF340505),
        secondaryContainer = Color(0xFF53392D),
        onSecondaryContainer = Color(0xFFFFDADA),
        background = Color(0xFF1F2520),
        onBackground = Color(0xFFE8E8EA),
        surface = Color(0xFF282F28),
        onSurface = Color(0xFFE8E8EA),
        surfaceVariant = Color(0xFF343D33),
        onSurfaceVariant = Color(0xFFA8ADB8),
        error = Color(0xFFFF6B6B),
        onError = Color(0xFF340505),
    )
