package com.gang.piano.ui.practice

/**
 * 88 键的几何布局。键盘和下落区共用同一套坐标，
 * 保证"音符正对着它该落到的琴键"。
 *
 * [maxWhiteWidth] 给白键宽度封顶：曲目音域模式下键少，铺满整屏会把每个键拉到 80dp，
 * 音符块稀疏散落。封顶后键盘收窄并居中，两侧留白。
 */
class PianoLayout(
    val low: Int,
    val high: Int,
    val width: Float,
    maxWhiteWidth: Float = Float.MAX_VALUE,
) {
    fun isWhite(midi: Int): Boolean = isWhiteKey(midi)

    val whiteKeys: List<Int> = (low..high).filter { isWhite(it) }

    val whiteWidth: Float =
        if (whiteKeys.isEmpty()) {
            width
        } else {
            minOf(width / whiteKeys.size, maxWhiteWidth)
        }

    /** 键盘实际占用的宽度，小于 [width] 时两侧对称留白 */
    val contentWidth: Float = whiteWidth * whiteKeys.size

    val originX: Float = ((width - contentWidth) / 2f).coerceAtLeast(0f)

    val blackWidth: Float = whiteWidth * 0.62f

    /** 黑键高度占比 */
    val blackHeightRatio: Float = 0.62f

    fun whiteLeft(midi: Int): Float {
        val idx = whiteKeys.indexOf(midi)
        return if (idx < 0) originX else originX + idx * whiteWidth
    }

    fun blackLeft(midi: Int): Float {
        // 黑键落在它下方白键的右边界上
        val below = midi - 1
        val idx = whiteKeys.indexOf(below)
        // 起始音本身就是黑键时，它的基准白键在键盘范围之外：
        // 画到左边界外，否则会在最左边贴出一个孤立的黑键
        if (idx < 0) return -blackWidth
        val boundary = originX + (idx + 1) * whiteWidth
        return boundary - blackWidth / 2f
    }

    /** 音符中心 x，下落区用它对齐 */
    fun centerX(midi: Int): Float =
        if (isWhite(midi)) {
            whiteLeft(midi) + whiteWidth / 2f
        } else {
            blackLeft(midi) + blackWidth / 2f
        }

    fun contains(midi: Int): Boolean = midi in low..high

    companion object {
        private val WHITE_SET = setOf(0, 2, 4, 5, 7, 9, 11)

        fun isWhiteKey(midi: Int): Boolean = ((midi % 12) + 12) % 12 in WHITE_SET
    }
}
