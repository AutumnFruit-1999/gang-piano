package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class PracticeOptionsTest {
    @Test
    fun `每个枚举的 key 都等于常量名的小写`() {
        // 存量数据库里存的就是 name.lowercase()。key 单独声明是为了以后改名不破存量，
        // 这条测试保证两者现在还对得上。
        AudioSource.entries.forEach { assertEquals(it.name.lowercase(), it.key) }
        HandMode.entries.forEach { assertEquals(it.name.lowercase(), it.key) }
        KeyboardRange.entries.forEach { assertEquals(it.name.lowercase(), it.key) }
    }

    @Test
    fun `ofKey 能取回全部枚举`() {
        AudioSource.entries.forEach { assertEquals(it, AudioSource.ofKey(it.key)) }
        HandMode.entries.forEach { assertEquals(it, HandMode.ofKey(it.key)) }
        KeyboardRange.entries.forEach { assertEquals(it, KeyboardRange.ofKey(it.key)) }
    }

    @Test(expected = IllegalArgumentException::class)
    fun `未知音源 key 直接失败`() {
        AudioSource.ofKey("surround")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `未知分手方式 key 直接失败`() {
        HandMode.ofKey("three-hands")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `未知键盘范围 key 直接失败`() {
        KeyboardRange.ofKey("half")
    }

    @Test(expected = IllegalArgumentException::class)
    fun `key 大小写不对也失败`() {
        // 库里存的是小写，"BOTH" 不该被悄悄接受
        HandMode.ofKey("BOTH")
    }

    @Test
    fun `练习状态的默认值`() {
        val state = PracticeState()

        assertEquals(HandMode.BOTH, state.handMode)
        assertEquals(AudioSource.SYNTH, state.audioSource)
        assertEquals(KeyboardRange.FULL, state.keyboardRange)
        assertEquals(false, state.hasRecord)
        assertEquals(false, state.hasPracticed)
        assertEquals(false, state.hasLoop)
    }

    @Test
    fun `练过之后才有记录`() {
        val state = PracticeState(practicedMs = 1L, updatedAt = 1L)

        assertEquals(true, state.hasRecord)
        assertEquals(true, state.hasPracticed)
    }

    @Test
    fun `只改预设不算练过`() {
        val state = PracticeState(handMode = HandMode.LEFT, updatedAt = 1L)

        assertEquals(true, state.hasRecord)
        assertEquals(false, state.hasPracticed)
    }

    @Test
    fun `循环区间包含端点并允许单小节`() {
        assertEquals(true, PracticeState(loopStart = 2, loopEnd = 4).hasLoop)
        assertEquals(true, PracticeState(loopStart = 4, loopEnd = 4).hasLoop)
        assertEquals(false, PracticeState(loopStart = 4, loopEnd = 3).hasLoop)
        assertEquals(false, PracticeState(loopStart = -1, loopEnd = 4).hasLoop)
    }

    @Test
    fun `只走小节也算练过`() {
        assertEquals(true, PracticeState(lastMeasure = 2).hasPracticed)
    }

    @Test
    fun `练习状态的每个字段都读得到`() {
        val state =
            PracticeState(
                lastMeasure = 3,
                playheadMs = 1200L,
                practicedMs = 5000L,
                speed = 0.75f,
                handMode = HandMode.LEFT,
                audioSource = AudioSource.SYNTH,
                metronome = true,
                keyboardRange = KeyboardRange.CUSTOM,
                fingering = false,
                pedal = true,
                loopStart = 1,
                loopEnd = 4,
                updatedAt = 99L,
            )

        assertEquals(3, state.lastMeasure)
        assertEquals(1200L, state.playheadMs)
        assertEquals(5000L, state.practicedMs)
        assertEquals(0.75f, state.speed, 0.001f)
        assertEquals(HandMode.LEFT, state.handMode)
        assertEquals(AudioSource.SYNTH, state.audioSource)
        assertEquals(true, state.metronome)
        assertEquals(KeyboardRange.CUSTOM, state.keyboardRange)
        assertEquals(false, state.fingering)
        assertEquals(true, state.pedal)
        assertEquals(1, state.loopStart)
        assertEquals(4, state.loopEnd)
        assertEquals(99L, state.updatedAt)
    }
}
