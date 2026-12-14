package com.gang.piano.ui.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * 实时钢琴合成器。
 *
 * 多谐波加法合成 + 指数衰减，支持 16 声复音。
 * 音色并非采样级真实，但对跟练听辨足够，且无需额外资源文件。
 */
class PianoSynth(private val scope: CoroutineScope) {

    companion object {
        private const val SAMPLE_RATE = 44100
        private const val MAX_VOICES = 16
        private const val BUFFER_FRAMES = 1024
    }

    // 钢琴泛音相对强度（基频、二次、三次…八次谐波）
    private val HARMONICS = floatArrayOf(1.0f, 0.65f, 0.42f, 0.28f, 0.18f, 0.12f, 0.08f, 0.05f)

    private val voices = ConcurrentHashMap<Int, Voice>()
    private var audioTrack: AudioTrack? = null
    private var renderJob: Job? = null
    @Volatile private var active = false
    @Volatile private var masterGain = 0.6f

    private inner class Voice(
        val midi: Int,
        val velocity: Float,
        val freq: Double
    ) {
        var phase = 0.0
        var startFrame = 0L
        var released = false
        var releaseFrame = 0L
        var frameCount = 0L

        // 衰减速率随音高变化：高音衰减更快（真实钢琴特性）
        val decayRate: Double = when {
            midi >= 84 -> 4.5   // C6+：极短衰减
            midi >= 72 -> 3.0   // C5-B5：短衰减
            midi >= 60 -> 2.0   // C4-B4：中等衰减
            midi >= 48 -> 1.2   // C3-B3：较长衰减
            else -> 0.8         // 低音：长衰减
        }

        // 释放衰减（松键后快速消音）
        val releaseRate = 12.0

        fun render(buffer: FloatArray, offset: Int, count: Int) {
            val twoPi = 2.0 * PI
            for (i in 0 until count) {
                val t = frameCount.toDouble() / SAMPLE_RATE

                // 音头冲击（attack）：前 5ms 快速上升
                val attack = if (t < 0.005) (t / 0.005).toFloat() else 1.0f

                // 自然衰减
                val decay = exp(-decayRate * t).toFloat()

                // 释放衰减
                val release = if (released) {
                    val rt = (frameCount - releaseFrame).toDouble() / SAMPLE_RATE
                    exp(-releaseRate * rt).toFloat()
                } else 1.0f

                val envelope = attack * decay * release * velocity

                // 如果包络极小，标记为可清理
                if (envelope < 0.001f) {
                    released = true
                    break
                }

                // 多谐波合成
                var sample = 0.0f
                for ((h, amp) in HARMONICS.withIndex()) {
                    val harmFreq = freq * (h + 1)
                    // 高次谐波衰减更快（模拟钢琴泛音消散）
                    val harmDecay = exp(-decayRate * t * (1.0 + h * 0.5)).toFloat()
                    sample += (sin(phase * (h + 1)) * amp * harmDecay).toFloat()
                }

                buffer[offset + i] += sample * envelope * masterGain
                phase += twoPi * freq / SAMPLE_RATE
                if (phase > twoPi) phase -= twoPi
                frameCount++
            }
        }

        val isDead: Boolean
            get() {
                if (!released) return false
                val rt = (frameCount - releaseFrame).toDouble() / SAMPLE_RATE
                return exp(-releaseRate * rt) < 0.001
            }
    }

    fun start() {
        if (active) return
        active = true

        val bufSize = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_FLOAT
        ).coerceAtLeast(BUFFER_FRAMES * 4)

        audioTrack = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .build()
            )
            .setBufferSizeInBytes(bufSize)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        audioTrack?.play()

        renderJob = scope.launch(Dispatchers.Default) {
            val buffer = FloatArray(BUFFER_FRAMES)
            while (isActive && active) {
                buffer.fill(0f)

                val deadKeys = mutableListOf<Int>()
                for ((key, voice) in voices) {
                    voice.render(buffer, 0, BUFFER_FRAMES)
                    if (voice.isDead) deadKeys.add(key)
                }
                deadKeys.forEach { voices.remove(it) }

                // 软限幅
                for (i in buffer.indices) {
                    buffer[i] = softClip(buffer[i])
                }

                audioTrack?.write(buffer, 0, BUFFER_FRAMES, AudioTrack.WRITE_BLOCKING)
            }
        }
    }

    fun stop() {
        active = false
        renderJob?.cancel()
        renderJob = null
        voices.clear()
        runCatching {
            audioTrack?.stop()
            audioTrack?.release()
        }
        audioTrack = null
    }

    fun noteOn(midi: Int, velocity: Int = 90) {
        if (!active) return
        // 如果达到最大声部数，移除最旧的
        if (voices.size >= MAX_VOICES) {
            val oldest = voices.entries.minByOrNull { it.value.startFrame }
            oldest?.let { voices.remove(it.key) }
        }

        val freq = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
        val vel = (velocity / 127.0f).coerceIn(0.3f, 1.0f)
        voices[midi] = Voice(midi, vel, freq)
    }

    fun noteOff(midi: Int) {
        voices[midi]?.let {
            if (!it.released) {
                it.released = true
                it.releaseFrame = it.frameCount
            }
        }
    }

    fun allNotesOff() {
        for ((_, voice) in voices) {
            if (!voice.released) {
                voice.released = true
                voice.releaseFrame = voice.frameCount
            }
        }
    }

    private fun softClip(x: Float): Float = when {
        x > 1.0f -> 1.0f
        x < -1.0f -> -1.0f
        else -> x - x * x * x / 3.0f
    }
}
