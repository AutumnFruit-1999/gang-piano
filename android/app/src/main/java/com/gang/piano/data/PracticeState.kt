package com.gang.piano.data

/**
 * 一首曲子的练习记录与设置（UI 侧模型）。
 *
 * 需求 6.4.6：退出或暂停时保存，下次进入 Ready 时应用。
 * `updatedAt == 0` 表示从没练过，用来区分"默认值"和"用户选过的值"。
 */
data class PracticeState(
    val lastMeasure: Int = 0,
    val playheadMs: Long = 0L,
    val practicedMs: Long = 0L,
    val speed: Float = 0.9f,
    val handKey: String = "both",
    val audioSourceKey: String = "demo",
    val metronome: Boolean = false,
    // 默认整架 88 键：键位与真琴一致，换曲子不用重建空间记忆
    val keyboardRangeKey: String = "full",
    val fingering: Boolean = true,
    val pedal: Boolean = false,
    val loopStart: Int = -1,
    val loopEnd: Int = -1,
    val updatedAt: Long = 0L,
) {
    /** 有没有存过设置（详情页改过预设也算）。 */
    val hasRecord: Boolean get() = updatedAt > 0L

    /** 有没有真的练过。只改预设不算，避免"最近练习"里冒出没练过的曲子。 */
    val hasPracticed: Boolean get() = practicedMs > 0L || lastMeasure > 0

    val hasLoop: Boolean get() = loopStart >= 0 && loopEnd > loopStart
}
