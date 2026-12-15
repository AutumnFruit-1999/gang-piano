package com.gang.piano.data.audio

import kotlin.math.PI
import kotlin.math.sin

/**
 * 预渲染的节拍器 click PCM 数据。
 *
 * 启动时用代码生成两段 PCM（强拍 1200Hz + 弱拍 800Hz），
 * 各 30ms，带 5ms 淡入淡出避免爆音。存成 FloatArray，
 * 渲染线程按采样帧偏移混入 buffer，不走 ToneGenerator。
 */
object ClickPcm {
    private const val DURATION_MS = 30
    private const val FADE_MS = 5
    private const val STRONG_FREQ_HZ = 1200.0
    private const val WEAK_FREQ_HZ = 800.0
    private const val STRONG_AMPLITUDE = 0.7f
    private const val WEAK_AMPLITUDE = 0.5f
    private const val MS_PER_S = 1000

    /**
     * 为指定采样率生成强拍和弱拍 PCM。
     * 返回 Pair(strongPcm, weakPcm)，每个都是单声道 FloatArray。
     */
    fun generate(sampleRate: Int): Pair<FloatArray, FloatArray> {
        require(sampleRate > 0) { "采样率必须为正：$sampleRate" }
        return Pair(
            generateClick(sampleRate, STRONG_FREQ_HZ, STRONG_AMPLITUDE),
            generateClick(sampleRate, WEAK_FREQ_HZ, WEAK_AMPLITUDE),
        )
    }

    /** 生成指定采样率、频率、幅度的 PCM。 */
    internal fun generateClick(
        sampleRate: Int,
        freqHz: Double,
        amplitude: Float,
    ): FloatArray {
        val totalSamples = sampleRate * DURATION_MS / MS_PER_S
        val fadeSamples = sampleRate * FADE_MS / MS_PER_S
        val pcm = FloatArray(totalSamples)
        val twoPiF = 2.0 * PI * freqHz / sampleRate

        for (i in 0 until totalSamples) {
            var sample = sin(twoPiF * i).toFloat() * amplitude

            // 5ms 淡入
            if (i < fadeSamples) {
                sample *= i.toFloat() / fadeSamples
            }
            // 5ms 淡出
            val tail = totalSamples - 1 - i
            if (tail < fadeSamples) {
                sample *= tail.toFloat() / fadeSamples
            }

            pcm[i] = sample
        }
        return pcm
    }

    /** click PCM 的帧数（单声道）。 */
    fun frameLengthAt(sampleRate: Int): Int = sampleRate * DURATION_MS / MS_PER_S
}
