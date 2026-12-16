package com.gang.piano.domain.audio

import kotlin.math.roundToInt

// 速度的真实 BPM 换算。
//
// 谱面时间轴在解析时已按原曲 BPM 固化成毫秒，播放快慢靠倍率缩放，
// 因此实际演奏 BPM = 原曲 BPM × 倍率。对外一律用真实 BPM 表达，
// 倍率只作为调度器的内部驱动量。

/** 原曲 BPM 的整数值（非法输入按最小 1 处理）。 */
fun originalBpmInt(originalBpm: Double): Int = originalBpm.roundToInt().coerceAtLeast(1)

/** 当前实际演奏 BPM（四舍五入到整数，最小 1）。 */
fun effectiveBpm(
    originalBpm: Double,
    speed: Float,
): Int = (originalBpm * speed).roundToInt().coerceAtLeast(1)

/** 由目标实际 BPM 反推控制器倍率（夹在变速合法范围内）。 */
fun speedForBpm(
    originalBpm: Double,
    targetBpm: Int,
): Float {
    if (originalBpm <= 0.0) return 1.0f
    return (targetBpm / originalBpm)
        .toFloat()
        .coerceIn(SampleAccurateScheduler.MIN_SPEED, SampleAccurateScheduler.MAX_SPEED)
}
