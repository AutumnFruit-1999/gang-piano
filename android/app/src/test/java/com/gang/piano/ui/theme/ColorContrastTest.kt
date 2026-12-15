package com.gang.piano.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * WCAG 2.1 对比度测试。
 *
 * - 文字色 + 底色 ≥ 4.5:1（AA 普通文字）
 * - 图形色 + 底色 ≥ 3:1（AA 大型文字/图形）
 *
 * 只断言 Color.kt 里的静态色对，不测运行时叠加。
 */
class ColorContrastTest {
    // ── 文字色对（≥ 4.5:1） ─────────────────────────────

    @Test
    fun `Light - primary text on background`() {
        assertTextContrast(BrandRed, PaperColor, "BrandRed on PaperColor")
    }

    @Test
    fun `Light - onSurface on surface`() {
        assertTextContrast(InkColor, Color.White, "InkColor on White")
    }

    @Test
    fun `Light - onSurfaceVariant on surface`() {
        assertTextContrast(MutedColor, Color.White, "MutedColor on White")
    }

    @Test
    fun `Light - onSecondaryContainer on secondaryContainer`() {
        assertTextContrast(OnBrandRedContainer, BrandRedContainer, "OnBrandRedContainer on BrandRedContainer")
    }

    @Test
    fun `Light - success text on background`() {
        assertTextContrast(SuccessTextColor, PaperColor, "SuccessText on PaperColor")
    }

    @Test
    fun `Light - warning text on background`() {
        assertTextContrast(WarningTextColor, PaperColor, "WarningText on PaperColor")
    }

    @Test
    fun `Light - error text on background`() {
        assertTextContrast(ErrorTextColor, PaperColor, "ErrorText on PaperColor")
    }

    @Test
    fun `Light - info text on background`() {
        assertTextContrast(InfoTextColor, PaperColor, "InfoText on PaperColor")
    }

    @Test
    fun `Dark - onSurface on surface`() {
        assertTextContrast(Color(0xFFE8E8EA), Color(0xFF1E1E1E), "Dark onSurface on surface")
    }

    @Test
    fun `Dark - onSurfaceVariant on surface`() {
        assertTextContrast(Color(0xFFA8ADB8), Color(0xFF1E1E1E), "Dark onSurfaceVariant on surface")
    }

    @Test
    fun `Dark - onBackground on background`() {
        assertTextContrast(Color(0xFFE8E8EA), Color(0xFF121212), "Dark onBackground on background")
    }

    @Test
    fun `Dark - primary on background`() {
        assertTextContrast(Color(0xFFE54444), Color(0xFF121212), "DarkPrimary on Dark background")
    }

    // ── 手部配色文字档 ──────────────────────────────────

    @Test
    fun `RightHandText on PaperColor`() {
        assertTextContrast(RightHandText, PaperColor, "RightHandText on PaperColor")
    }

    @Test
    fun `LeftHandText on PaperColor`() {
        assertTextContrast(LeftHandText, PaperColor, "LeftHandText on PaperColor")
    }

    // ── 图形色对（≥ 3:1） ───────────────────────────────

    @Test
    fun `Light - success graphic on background`() {
        assertGraphicContrast(SuccessColor, PaperColor, "SuccessColor on PaperColor")
    }

    @Test
    fun `Light - error graphic on background`() {
        assertGraphicContrast(ErrorColor, PaperColor, "ErrorColor on PaperColor")
    }

    @Test
    fun `Light - info graphic on background`() {
        assertGraphicContrast(InfoColor, PaperColor, "InfoColor on PaperColor")
    }

    @Test
    fun `Light - RightHand graphic on white`() {
        assertGraphicContrast(RightHandColor, Color.White, "RightHandColor on White")
    }

    @Test
    fun `Light - LeftHand graphic on white`() {
        assertGraphicContrast(LeftHandColor, Color.White, "LeftHandColor on White")
    }

    @Test
    fun `Light - BrandRed graphic on white`() {
        assertGraphicContrast(BrandRed, Color.White, "BrandRed on White")
    }

    // ── 工具方法 ────────────────────────────────────────

    private fun assertTextContrast(
        foreground: Color,
        background: Color,
        label: String,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            String.format(Locale.US, "%s 对比度 %.2f:1 < 4.5:1", label, ratio),
            ratio >= TEXT_CONTRAST_THRESHOLD,
        )
    }

    private fun assertGraphicContrast(
        foreground: Color,
        background: Color,
        label: String,
    ) {
        val ratio = contrastRatio(foreground, background)
        assertTrue(
            String.format(Locale.US, "%s 对比度 %.2f:1 < 3:1", label, ratio),
            ratio >= GRAPHIC_CONTRAST_THRESHOLD,
        )
    }

    companion object {
        private const val TEXT_CONTRAST_THRESHOLD = 4.5
        private const val GRAPHIC_CONTRAST_THRESHOLD = 3.0

        /** WCAG 2.1 相对亮度公式。 */
        fun relativeLuminance(color: Color): Double {
            val argb = color.toArgb()
            val r = linearize((argb shr 16 and 0xFF) / 255.0)
            val g = linearize((argb shr 8 and 0xFF) / 255.0)
            val b = linearize((argb and 0xFF) / 255.0)
            return 0.2126 * r + 0.7152 * g + 0.0722 * b
        }

        private fun linearize(channel: Double): Double =
            if (channel <= 0.04045) {
                channel / 12.92
            } else {
                Math.pow((channel + 0.055) / 1.055, 2.4)
            }

        fun contrastRatio(
            fg: Color,
            bg: Color,
        ): Double {
            val l1 = relativeLuminance(fg)
            val l2 = relativeLuminance(bg)
            val lighter = max(l1, l2)
            val darker = min(l1, l2)
            return (lighter + 0.05) / (darker + 0.05)
        }
    }
}
