package com.gang.piano.domain.musicxml

import org.junit.Assert.assertEquals
import org.junit.Test

class TempoMapTest {
    @Test
    fun `没有变化点时按默认 120 BPM 积分`() {
        val map = TempoMap(emptyList())

        assertEquals(120.0, map.bpmAt(0.0), 0.001)
        assertEquals(0L, map.msAt(0.0))
        assertEquals(500L, map.msAt(1.0))
        assertEquals(1000L, map.msAt(2.0))
    }

    @Test
    fun `零点之前一律归零`() {
        assertEquals(0L, TempoMap(emptyList()).msAt(-3.0))
    }

    @Test
    fun `第一个变化点就在零点时以它为准`() {
        val map = TempoMap(listOf(TempoChange(0.0, 60.0)))

        assertEquals(60.0, map.bpmAt(0.0), 0.001)
        assertEquals(1000L, map.msAt(1.0))
    }

    @Test
    fun `变化点之后分段积分`() {
        // 0..2 用 120（每拍 500ms），2 之后用 60（每拍 1000ms）
        val map = TempoMap(listOf(TempoChange(2.0, 60.0)))

        assertEquals(120.0, map.bpmAt(1.9), 0.001)
        assertEquals(60.0, map.bpmAt(2.0), 0.001)
        assertEquals(1000L, map.msAt(2.0))
        assertEquals(2000L, map.msAt(3.0))
    }

    @Test
    fun `变化点不按顺序传入也能正确积分`() {
        val map = TempoMap(listOf(TempoChange(4.0, 60.0), TempoChange(2.0, 120.0)))

        assertEquals(60.0, map.bpmAt(5.0), 0.001)
        assertEquals(2000L, map.msAt(4.0))
    }

    @Test
    fun `速度为零或负的变化点被忽略`() {
        val map = TempoMap(listOf(TempoChange(1.0, 0.0), TempoChange(2.0, -30.0)))

        assertEquals(120.0, map.bpmAt(5.0), 0.001)
        assertEquals(500L, map.msAt(1.0))
    }

    @Test
    fun `多个变化点之间靠二分定位`() {
        val map =
            TempoMap(
                listOf(
                    TempoChange(1.0, 120.0),
                    TempoChange(2.0, 120.0),
                    TempoChange(3.0, 120.0),
                    TempoChange(4.0, 120.0),
                ),
            )

        // 全程 120 BPM，每拍 500ms
        assertEquals(500L, map.msAt(1.0))
        assertEquals(1500L, map.msAt(3.0))
        assertEquals(2250L, map.msAt(4.5))
    }
}
