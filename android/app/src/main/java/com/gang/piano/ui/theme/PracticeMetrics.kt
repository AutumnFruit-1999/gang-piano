package com.gang.piano.ui.theme

import androidx.compose.ui.unit.dp

/** 跟练页的关键尺寸，集中在这里避免各页面各写一套。 */
object PracticeMetrics {
    /** 谱面面板高度：默认折叠，需要时展开 */
    val ScorePanel = 160.dp
    val Keyboard = 116.dp

    /** 竖屏下键盘高度：压缩以腾出更多下落区空间 */
    val KeyboardPortrait = 96.dp

    /** 白键宽度上限，超出后键盘收窄居中，别把 16 个键拉满整屏 */
    val KeyMaxWidth = 56.dp

    /** 主操作按钮尺寸 */
    val PlayButton = 56.dp
    val ControlBar = 64.dp
}
