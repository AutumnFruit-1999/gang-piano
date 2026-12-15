package com.gang.piano.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 模态合成物理模型验证。
 *
 * 验证 C++ ModalSynth 使用的物理公式。
 * 这些测试验证纯数学，不需要 native 代码。
 * C++ 实现必须镜像这些公式。
 */
class ModalSynthPhysicsTest {
    companion object {
        /** 钢琴非谐性系数（中音区） */
        const val B_MID = 0.0004f
        const val B_LOW = 0.001f
        const val B_HIGH = 0.0002f

        const val MAX_PARTIALS = 12
        const val SAMPLE_RATE = 48000

        fun midiToFreq(midi: Int): Double = 440.0 * 2.0.pow((midi - 69.0) / 12.0)

        /**
         * 非谐性泛音频率: fₙ = n · f₀ · √(1 + B·n²)
         */
        fun inharmonicFreq(
            f0: Double,
            n: Int,
            b: Float,
        ): Double = n * f0 * sqrt(1.0 + b * n.toDouble() * n.toDouble())
    }

    @Test
    fun `C4 second partial has inharmonic shift`() {
        val f0 = midiToFreq(60) // C4 ≈ 261.63 Hz
        val f2Harmonic = 2 * f0 // 完全谐波: 523.25 Hz
        val f2Inharmonic = inharmonicFreq(f0, 2, B_MID)

        // 非谐性第2泛音应该比完全谐波略高
        assertTrue("非谐性泛音应高于谐波", f2Inharmonic > f2Harmonic)

        // fₙ = n·f₀·√(1 + B·n²) = 2·261.63·√(1 + 0.0004·4) = 523.25·√(1.0016) ≈ 523.67
        val expectedShift = f2Harmonic * (sqrt(1.0 + B_MID * 4.0) - 1.0)
        val actualShift = f2Inharmonic - f2Harmonic
        assertEquals(
            "第2泛音偏移应匹配公式",
            expectedShift,
            actualShift,
            0.01,
        )
    }

    @Test
    fun `higher partials have larger inharmonic shift`() {
        val f0 = midiToFreq(60)
        val shifts =
            (1..MAX_PARTIALS).map { n ->
                inharmonicFreq(f0, n, B_MID) - n * f0
            }

        // 偏移量应随泛音阶数增长（n² 因子）
        for (i in 1 until shifts.size) {
            assertTrue(
                "泛音 ${i + 1} 的偏移应大于泛音 $i",
                shifts[i] > shifts[i - 1],
            )
        }
    }

    @Test
    fun `low notes have larger inharmonicity`() {
        val midiLow = 36 // C2
        val midiMid = 60 // C4

        // B 值: 低音 > 中音 > 高音
        assertTrue("低音 B 应大于中音", B_LOW > B_MID)
        assertTrue("中音 B 应大于高音", B_MID > B_HIGH)

        // 低音第2泛音偏移更大
        val f0Low = midiToFreq(midiLow)
        val f0Mid = midiToFreq(midiMid)
        val shiftLow = inharmonicFreq(f0Low, 2, B_LOW) - 2 * f0Low
        val shiftMid = inharmonicFreq(f0Mid, 2, B_MID) - 2 * f0Mid

        // 低音的绝对偏移更大（尽管 f0 更小，但 B 大得多）
        assertTrue("低音第2泛音偏移更显著", shiftLow / f0Low > shiftMid / f0Mid)
    }

    @Test
    fun `per-partial decay rates increase with partial number`() {
        val tau0 = 3.5f // 中音区基音衰减时间（秒）
        val alpha = 0.35f // 衰减递增因子

        val taus =
            (1..MAX_PARTIALS).map { n ->
                tau0 / (1.0f + alpha * (n - 1))
            }

        // 高次泛音衰减更快（τ 更小）
        for (i in 1 until taus.size) {
            assertTrue(
                "泛音 ${i + 1} 衰减时间应小于泛音 $i",
                taus[i] < taus[i - 1],
            )
        }

        // 第12泛音的衰减时间应该是基音的一小部分
        val ratio = taus.last() / taus.first()
        assertTrue("第12泛音衰减应明显快于基音", ratio < 0.3f)
    }

    @Test
    fun `velocity affects high partials more than low`() {
        val spectralTiltFactor = 0.15f

        // 力度映射: amplitude = baseAmp * velocity^(1 + (n-1) * tilt)
        val loudVelocity = 1.0f
        val softVelocity = 0.4f

        val loudPartials =
            (1..MAX_PARTIALS).map { n ->
                loudVelocity.toDouble().pow((1.0 + (n - 1) * spectralTiltFactor).toDouble()).toFloat()
            }
        val softPartials =
            (1..MAX_PARTIALS).map { n ->
                softVelocity.toDouble().pow((1.0 + (n - 1) * spectralTiltFactor).toDouble()).toFloat()
            }

        // 轻弹时高频比例更低（声音更暗）
        val loudRatio12to1 = loudPartials.last() / loudPartials.first()
        val softRatio12to1 = softPartials.last() / softPartials.first()

        assertTrue(
            "轻弹时高频占比更低",
            softRatio12to1 < loudRatio12to1,
        )
    }

    @Test
    fun `all partials below Nyquist for middle C`() {
        val f0 = midiToFreq(60)
        val nyquist = SAMPLE_RATE / 2.0

        for (n in 1..MAX_PARTIALS) {
            val fn = inharmonicFreq(f0, n, B_MID)
            assertTrue(
                "C4 的第 $n 泛音 (${fn.toInt()} Hz) 应低于 Nyquist ($nyquist Hz)",
                fn < nyquist,
            )
        }
    }

    @Test
    fun `high notes have fewer partials below Nyquist`() {
        val nyquist = SAMPLE_RATE / 2.0

        val midiC4 = 60
        val midiC7 = 96

        val partialsC4 =
            (1..MAX_PARTIALS).count { n ->
                inharmonicFreq(midiToFreq(midiC4), n, B_MID) < nyquist
            }
        val partialsC7 =
            (1..MAX_PARTIALS).count { n ->
                inharmonicFreq(midiToFreq(midiC7), n, B_HIGH) < nyquist
            }

        assertTrue("C7 应有更少泛音低于 Nyquist", partialsC7 < partialsC4)
        assertTrue("C4 应有所有12个泛音", partialsC4 == MAX_PARTIALS)
    }

    @Test
    fun `hammer noise duration is 10ms in samples`() {
        val durationMs = 10
        val samples = (durationMs * 0.001f * SAMPLE_RATE).toInt()
        assertEquals("10ms @ 48kHz = 480 samples", 480, samples)
    }
}
