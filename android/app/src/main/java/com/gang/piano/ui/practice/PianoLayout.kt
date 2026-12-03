package com.gang.piano.ui.practice

/**
 * 88 键的几何布局。键盘和下落区共用同一套坐标，
 * 保证"音符正对着它该落到的琴键"。
 */
class PianoLayout(val low: Int, val high: Int, val width: Float) {

    private val whiteSet = setOf(0, 2, 4, 5, 7, 9, 11)

    fun isWhite(midi: Int): Boolean = ((midi % 12) + 12) % 12 in whiteSet

    val whiteKeys: List<Int> = (low..high).filter { isWhite(it) }

    val whiteWidth: Float = if (whiteKeys.isEmpty()) width else width / whiteKeys.size

    val blackWidth: Float = whiteWidth * 0.62f

    /** 黑键高度占比 */
    val blackHeightRatio: Float = 0.62f

    fun whiteLeft(midi: Int): Float {
        val idx = whiteKeys.indexOf(midi)
        return if (idx < 0) 0f else idx * whiteWidth
    }

    fun blackLeft(midi: Int): Float {
        // 黑键落在它下方白键的右边界上
        val below = midi - 1
        val idx = whiteKeys.indexOf(below)
        if (idx < 0) return 0f
        val boundary = (idx + 1) * whiteWidth
        return boundary - blackWidth / 2f
    }

    /** 音符中心 x，下落区用它对齐 */
    fun centerX(midi: Int): Float =
        if (isWhite(midi)) whiteLeft(midi) + whiteWidth / 2f
        else blackLeft(midi) + blackWidth / 2f

    fun contains(midi: Int): Boolean = midi in low..high
}
