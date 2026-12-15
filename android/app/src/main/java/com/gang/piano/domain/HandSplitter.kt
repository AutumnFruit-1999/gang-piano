package com.gang.piano.domain

/** 一个待分手的音符：已量化到网格上的起点、时长与音高。 */
data class SplitNote(
    val start: Int,
    val dur: Int,
    val midi: Int,
)

sealed interface HandSplit {
    /** 低于 [threshold] 的音归左手（staff 2），其余归右手（staff 1）。 */
    data class Split(
        val threshold: Int,
    ) : HandSplit

    /** 整首只有一个声部，全部放进指定谱表（1 右手 / 2 左手）。 */
    data class Single(
        val staff: Int,
    ) : HandSplit
}

/**
 * 判断 MIDI 该按哪个音高切成左右手。
 *
 * 固定阈值（中央 C）对标准钢琴曲还行，但流行曲改编的右手经常下探到 A3/B3，
 * 会被整段错分到左手。这里改成看分布：
 *
 * 1. 先看**织体密度**——起音几乎从不重叠、平均同时响着的音也接近 1，就是单声部，
 *    硬拆只会把一条旋律劈成两行，不如整首给一只手（低音区给左手，否则给右手）。
 * 2. 有和弦时用 **Otsu 类间方差**找最能把音高分成两堆的切点，再校验两侧比例和
 *    音域间隙；不达标就退回中央 C，避免被一两个离群低音带跑。
 */
object HandSplitter {
    const val DEFAULT_THRESHOLD = 60
    private const val SINGLE_HAND_MEDIAN = 55

    /** 起音里有多大比例是"两三个音一起按下"，超过就算和弦织体。 */
    private const val CHORD_ONSET_RATIO = 0.25

    /** 平均同时响着几个音，达到 2 就算分声部（低音长音铺底时起音并不重叠）。 */
    private const val SOUNDING_DENSITY = 2.0

    private const val MIN_SIDE_RATIO = 0.15

    /** 两侧音域至少要隔开 3 个半音，否则说明切在了连续音阶中间。 */
    private const val MIN_GAP = 3

    fun decide(notes: List<SplitNote>): HandSplit {
        if (notes.isEmpty()) return HandSplit.Split(DEFAULT_THRESHOLD)
        val pitches = notes.map { it.midi }.sorted()

        if (!looksPolyphonic(notes)) {
            val median = pitches[pitches.size / 2]
            return HandSplit.Single(if (median < SINGLE_HAND_MEDIAN) 2 else 1)
        }

        val threshold = otsu(notes.map { it.midi })
        return HandSplit.Split(validate(threshold, pitches))
    }

    /**
     * 是不是双手织体。两条线索取或：
     *
     * - **起音重叠**：单旋律的每个起音只有一个音，比例接近 0；柱式和弦接近 1。
     * - **持续发声**：所有音时值之和 ÷ 覆盖时长，即平均同时响着几个音。
     *   左手长音铺底、右手在跑动时起音并不重叠，只能靠这条看出来。
     */
    private fun looksPolyphonic(notes: List<SplitNote>): Boolean {
        val byStart = notes.groupingBy { it.start }.eachCount()
        val chordOnsets = byStart.count { it.value >= 2 }
        if (chordOnsets.toDouble() / byStart.size >= CHORD_ONSET_RATIO) return true

        val from = notes.minOf { it.start }
        val to = notes.maxOf { it.start + it.dur.coerceAtLeast(1) }
        val span = (to - from).coerceAtLeast(1)
        val sounding = notes.sumOf { it.dur.coerceAtLeast(1) }
        return sounding.toDouble() / span >= SOUNDING_DENSITY
    }

    /** 最大类间方差，返回切分点 T：音高 < T 为一类。 */
    private fun otsu(pitches: List<Int>): Int {
        val counts = IntArray(128)
        for (p in pitches) counts[p.coerceIn(0, 127)]++
        val total = pitches.size.toDouble()

        var sumAll = 0.0
        for (i in 0..127) sumAll += i * counts[i].toDouble()

        var weightBelow = 0.0
        var sumBelow = 0.0
        var best = -1.0
        var bestThreshold = DEFAULT_THRESHOLD

        for (t in 1..127) {
            weightBelow += counts[t - 1]
            if (weightBelow == 0.0) continue
            sumBelow += (t - 1) * counts[t - 1].toDouble()
            val weightAbove = total - weightBelow
            if (weightAbove == 0.0) break
            val meanBelow = sumBelow / weightBelow
            val meanAbove = (sumAll - sumBelow) / weightAbove
            val between =
                weightBelow * weightAbove *
                    (meanBelow - meanAbove) * (meanBelow - meanAbove)
            if (between > best) {
                best = between
                bestThreshold = t
            }
        }
        return bestThreshold
    }

    /** 切点两侧都要有足够音符、且音域之间要留出空隙，否则退回默认阈值。 */
    private fun validate(
        threshold: Int,
        sortedPitches: List<Int>,
    ): Int {
        val below = sortedPitches.count { it < threshold }
        if (below == 0 || below == sortedPitches.size) return DEFAULT_THRESHOLD

        val ratio = below.toDouble() / sortedPitches.size
        if (ratio < MIN_SIDE_RATIO || ratio > 1 - MIN_SIDE_RATIO) return DEFAULT_THRESHOLD

        val highestBelow = sortedPitches[below - 1]
        val lowestAbove = sortedPitches[below]
        if (lowestAbove - highestBelow < MIN_GAP) return DEFAULT_THRESHOLD

        return threshold
    }
}
