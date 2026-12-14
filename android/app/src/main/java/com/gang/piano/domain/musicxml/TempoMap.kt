package com.gang.piano.domain.musicxml

import kotlin.math.roundToLong

/**
 * 速度变化点：第 [quarter] 个四分音符处速度变成 [bpm]。
 */
data class TempoChange(
    val quarter: Double,
    val bpm: Double,
)

/**
 * 分段积分的速度表：一个四分音符 = 60000 / bpm 毫秒。
 *
 * 构造时把每个变化点之前累积了多少毫秒先算好，之后 [msAt] 只需二分定位到所属区间，
 * 再补上区间内的一小段。原来的实现每次调用都从头积分一遍，而解析一个谱面要给
 * 每个音符调两次 [msAt]。
 */
internal class TempoMap(
    changes: List<TempoChange>,
) {
    private class Point(
        val quarter: Double,
        val bpm: Double,
        /** 到达这个变化点时已经累积的毫秒数。 */
        val msBefore: Double,
    )

    private val points: List<Point>

    init {
        val sorted = changes.filter { it.bpm > 0 }.sortedBy { it.quarter }
        val withOrigin =
            if (sorted.isEmpty() || sorted.first().quarter > 0.0) {
                listOf(TempoChange(0.0, DEFAULT_BPM)) + sorted
            } else {
                sorted
            }

        var ms = 0.0
        var prev = 0.0
        var bpm = withOrigin.first().bpm
        points =
            withOrigin.map { change ->
                if (change.quarter <= 0.0) {
                    bpm = change.bpm
                    Point(change.quarter, change.bpm, 0.0)
                } else {
                    ms += (change.quarter - prev) * MS_PER_MINUTE / bpm
                    prev = change.quarter
                    bpm = change.bpm
                    Point(change.quarter, change.bpm, ms)
                }
            }
    }

    /** 给定位置生效的速度。 */
    fun bpmAt(quarter: Double): Double {
        var current = points.first().bpm
        for (point in points) {
            if (point.quarter <= quarter) current = point.bpm else break
        }
        return current
    }

    /** 给定位置对应的毫秒数，四舍五入到整毫秒。 */
    fun msAt(quarter: Double): Long {
        if (quarter <= 0.0) return 0L
        val index = indexAt(quarter)
        val point = points[index]
        val ms = point.msBefore + (quarter - point.quarter) * MS_PER_MINUTE / point.bpm
        return ms.roundToLong()
    }

    /** 最后一个 `quarter <= 目标` 的变化点下标。 */
    private fun indexAt(quarter: Double): Int {
        var lo = 0
        var hi = points.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (points[mid].quarter <= quarter) lo = mid else hi = mid - 1
        }
        return lo
    }

    companion object {
        private const val DEFAULT_BPM = 120.0
        private const val MS_PER_MINUTE = 60_000.0
    }
}
