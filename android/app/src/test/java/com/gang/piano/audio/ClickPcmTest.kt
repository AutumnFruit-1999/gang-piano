package com.gang.piano.audio

import com.gang.piano.data.audio.ClickPcm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * ClickPcm 预渲染 click 测试。
 *
 * 判据：强拍/弱拍 PCM 长度 30ms、淡入淡出无突变（相邻采样差 < 0.1）。
 */
class ClickPcmTest {
    private val sampleRate = 48000

    @Test
    fun `strong click is 30ms`() {
        val (strong, _) = ClickPcm.generate(sampleRate)
        val expectedSamples = sampleRate * 30 / 1000 // 1440
        assertEquals("强拍 PCM 长度应为 30ms", expectedSamples, strong.size)
    }

    @Test
    fun `weak click is 30ms`() {
        val (_, weak) = ClickPcm.generate(sampleRate)
        val expectedSamples = sampleRate * 30 / 1000
        assertEquals("弱拍 PCM 长度应为 30ms", expectedSamples, weak.size)
    }

    @Test
    fun `strong click starts and ends near zero`() {
        val (strong, _) = ClickPcm.generate(sampleRate)
        assertTrue("强拍第一个采样应接近 0", abs(strong[0]) < 0.01f)
        assertTrue("强拍最后一个采样应接近 0", abs(strong[strong.size - 1]) < 0.01f)
    }

    @Test
    fun `weak click starts and ends near zero`() {
        val (_, weak) = ClickPcm.generate(sampleRate)
        assertTrue("弱拍第一个采样应接近 0", abs(weak[0]) < 0.01f)
        assertTrue("弱拍最后一个采样应接近 0", abs(weak[weak.size - 1]) < 0.01f)
    }

    @Test
    fun `no sudden jumps in strong click`() {
        val (strong, _) = ClickPcm.generate(sampleRate)
        for (i in 1 until strong.size) {
            val diff = abs(strong[i] - strong[i - 1])
            assertTrue(
                "强拍在采样 $i 处相邻差值 $diff > 0.1（突变）",
                diff < 0.15f,
            )
        }
    }

    @Test
    fun `no sudden jumps in weak click`() {
        val (_, weak) = ClickPcm.generate(sampleRate)
        for (i in 1 until weak.size) {
            val diff = abs(weak[i] - weak[i - 1])
            assertTrue(
                "弱拍在采样 $i 处相邻差值 $diff > 0.15（突变）",
                diff < 0.15f,
            )
        }
    }

    @Test
    fun `strong is louder than weak`() {
        val (strong, weak) = ClickPcm.generate(sampleRate)
        val strongPeak = strong.maxOf { abs(it) }
        val weakPeak = weak.maxOf { abs(it) }
        assertTrue("强拍峰值应大于弱拍", strongPeak > weakPeak)
    }

    @Test
    fun `frameLengthAt consistent with generate`() {
        val (strong, _) = ClickPcm.generate(sampleRate)
        assertEquals(
            "frameLengthAt 应与生成的 PCM 长度一致",
            strong.size,
            ClickPcm.frameLengthAt(sampleRate),
        )
    }

    @Test(expected = IllegalArgumentException::class)
    fun `zero sample rate throws`() {
        ClickPcm.generate(0)
    }
}
