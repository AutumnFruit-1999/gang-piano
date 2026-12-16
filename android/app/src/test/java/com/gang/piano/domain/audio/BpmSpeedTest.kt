package com.gang.piano.domain.audio

import org.junit.Assert.assertEquals
import org.junit.Test

/** 真实 BPM 与内部倍率的换算。 */
class BpmSpeedTest {
    @Test
    fun `原速时实际 BPM 等于原曲 BPM`() {
        assertEquals(120, effectiveBpm(120.0, 1.0f))
        assertEquals(135, effectiveBpm(135.0, 1.0f))
    }

    @Test
    fun `半速时实际 BPM 减半`() {
        assertEquals(60, effectiveBpm(120.0, 0.5f))
        assertEquals(50, effectiveBpm(100.0, 0.5f))
    }

    @Test
    fun `由 BPM 反推倍率`() {
        assertEquals(0.8f, speedForBpm(100.0, 80), 0.001f)
        assertEquals(1.0f, speedForBpm(100.0, 100), 0.001f)
        assertEquals(0.6f, speedForBpm(120.0, 72), 0.001f)
    }

    @Test
    fun `反推倍率夹在合法范围内`() {
        // 目标 BPM 超过原速 1.5 倍 → 夹到上限
        assertEquals(SampleAccurateScheduler.MAX_SPEED, speedForBpm(100.0, 200), 0.001f)
        // 目标 BPM 低于原速 0.25 倍 → 夹到下限
        assertEquals(SampleAccurateScheduler.MIN_SPEED, speedForBpm(100.0, 10), 0.001f)
    }

    @Test
    fun `原曲 BPM 非法时倍率回 1 倍`() {
        assertEquals(1.0f, speedForBpm(0.0, 80), 0.001f)
        assertEquals(1.0f, speedForBpm(-5.0, 80), 0.001f)
    }

    @Test
    fun `原曲 BPM 取整且不小于 1`() {
        assertEquals(120, originalBpmInt(119.6))
        assertEquals(1, originalBpmInt(0.0))
    }
}
