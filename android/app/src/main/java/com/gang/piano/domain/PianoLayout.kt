package com.gang.piano.domain

/**
 * 88 键的几何布局。键盘和下落区共用同一套坐标，
 * 保证"音符正对着它该落到的琴键"。
 *
 * [maxWhiteWidth] 给白键宽度封顶：曲目音域模式下键少，铺满整屏会把每个键拉到 80dp，
 * 音符块稀疏散落。封顶后键盘收窄并居中，两侧留白。
 *
 * 坐标查询只接受键盘范围内、且黑白属性正确的键。传错了直接失败，
 * 不返回"差不多对"的坐标——画歪的音符比崩溃难发现得多。
 */
class PianoLayout(
    val low: Int,
    val high: Int,
    val width: Float,
    maxWhiteWidth: Float = Float.MAX_VALUE,
) {
    val whiteKeys: List<Int> = (low..high).filter { isWhiteKey(it) }

    /** 白键 midi → 它在 [whiteKeys] 里的下标。构造期建一次，查询不再线性扫描。 */
    private val whiteIndex: Map<Int, Int> =
        whiteKeys.withIndex().associate { (index, midi) -> midi to index }

    init {
        require(whiteKeys.isNotEmpty()) {
            "PianoLayout 至少要有一个白键：low=$low high=$high"
        }
    }

    fun isWhite(midi: Int): Boolean = isWhiteKey(midi)

    val whiteWidth: Float = minOf(width / whiteKeys.size, maxWhiteWidth)

    /** 键盘实际占用的宽度，小于 [width] 时两侧对称留白 */
    val contentWidth: Float = whiteWidth * whiteKeys.size

    val originX: Float = ((width - contentWidth) / 2f).coerceAtLeast(0f)

    val blackWidth: Float = whiteWidth * BLACK_WIDTH_RATIO

    /** 黑键高度占比 */
    val blackHeightRatio: Float = BLACK_HEIGHT_RATIO

    fun whiteLeft(midi: Int): Float {
        val idx =
            requireNotNull(whiteIndex[midi]) {
                "$midi 不是键盘 $low..$high 里的白键"
            }
        return originX + idx * whiteWidth
    }

    fun blackLeft(midi: Int): Float {
        require(midi in low..high && !isWhiteKey(midi)) {
            "$midi 不是键盘 $low..$high 里的黑键"
        }
        // 起始音本身就是黑键时，它的基准白键（midi - 1）在键盘范围之外：
        // 画到左边界外，否则会在最左边贴出一个孤立的黑键。
        // 这是有意的版式决定（见 PianoLayoutTest），不是越界兜底。
        val idx = whiteIndex[midi - 1] ?: return -blackWidth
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
        private const val BLACK_WIDTH_RATIO = 0.62f
        private const val BLACK_HEIGHT_RATIO = 0.62f

        fun isWhiteKey(midi: Int): Boolean = ((midi % 12) + 12) % 12 in WHITE_SET
    }
}
