package com.gang.piano.ui.theme

import androidx.compose.ui.unit.dp

/** M3 推荐的 WindowSizeClass 分档阈值。 */
object WindowSize {
    val CompactMax = 600.dp // ≤600 Compact（手机竖屏、小平板竖屏）
    val MediumMax = 840.dp // 601-840 Medium（平板竖屏、折叠屏展开）
    // >840 Expanded（平板横屏、桌面）
}
