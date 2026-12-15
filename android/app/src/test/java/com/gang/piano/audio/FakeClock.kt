package com.gang.piano.audio

/**
 * 可精确控制的时钟，用于调度器测试。
 *
 * 真实 Oboe 回调通过采样帧计数驱动时间推进；这里模拟同样的行为，
 * 让 [SampleAccurateScheduler] 能在 JVM 上单测。
 */
class FakeClock(
    var nanoTime: Long = 0L,
) {
    fun advanceMs(ms: Long) {
        require(ms >= 0) { "时间不能倒退：ms=$ms" }
        nanoTime += ms * 1_000_000L
    }

    fun advanceFrames(
        frames: Int,
        sampleRate: Int,
    ) {
        require(frames >= 0) { "帧数不能为负：frames=$frames" }
        require(sampleRate > 0) { "采样率必须为正：sampleRate=$sampleRate" }
        nanoTime += frames.toLong() * 1_000_000_000L / sampleRate
    }

    val elapsedMs: Long get() = nanoTime / 1_000_000L
}
