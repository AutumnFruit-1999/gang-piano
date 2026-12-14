package com.gang.piano.ui.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 实时钢琴合成器。
 *
 * 多谐波加法合成 + 指数衰减，支持 16 声复音。
 * 使用 PCM 16-bit（通用兼容）输出到 AudioTrack。
 */
class PianoSynth(private val scope: CoroutineScope) {

    companion object {
        private const val TAG = "PianoSynth"
        private const val SAMPLE_RATE = 22050   // 22kHz 足够，降低 CPU 占用
        private const val MAX_VOICES = 16
        private const val BUFFER_FRAMES = 512
    }

    /** 钢琴泛音相对强度 */
    private val HARMONICS = floatArrayOf(1.0f, 0.5f, 0.3f, 0.2f, 0.12f, 0.08f)

    private val voices = ConcurrentHashMap<Int, Voice>()
    private var audioTrack: AudioTrack? = null
    private var renderJob: Job? = null
    @Volatile private var active = false

    private inner class Voice(
        val midi: Int,
        val velocity: Float,
        val freq: Double
    ) {
        var phase = 0.0
        var released = false
        var releaseFrame = 0L
        var frameCount = 0L
        val createTime = System.nanoTime()

        val decayRate: Double = when {
            midi >= 84 -> 4.0
            midi >= 72 -> 2.5
            midi >= 60 -> 1.5
            midi >= 48 -> 1.0
            else -> 0.6
        }
        val releaseRate = 15.0

        fun render(outBuf: FloatArray, offset: Int, count: Int): Boolean {
            val twoPi = 2.0 * PI
            val phaseInc = twoPi * freq / SAMPLE_RATE
            for (i in 0 until count) {
                val t = frameCount.toDouble() / SAMPLE_RATE

                // Attack: 3ms ramp
                val attack = if (t < 0.003) (t / 0.003).toFloat() else 1.0f

                // Natural decay
                val decay = exp(-decayRate * t).toFloat()

                // Release envelope
                val release = if (released) {
                    val rt = (frameCount - releaseFrame).toDouble() / SAMPLE_RATE
                    exp(-releaseRate * rt).toFloat()
                } else 1.0f

                val envelope = attack * decay * release * velocity

                if (envelope < 0.0005f) return true // voice is dead

                // Additive synthesis with harmonics
                var sample = 0f
                for ((h, amp) in HARMONICS.withIndex()) {
                    val n = h + 1
                    val hFreq = freq * n
                    if (hFreq > SAMPLE_RATE / 2) break // Nyquist
                    val hDecay = exp(-decayRate * t * (1.0 + h * 0.4)).toFloat()
                    sample += (sin(phase * n) * amp * hDecay).toFloat()
                }

                outBuf[offset + i] += sample * envelope * 0.7f
                phase += phaseInc
                if (phase > twoPi * 6) phase -= twoPi * 6 // prevent precision loss
                frameCount++
            }
            return false
        }
    }

    fun start() {
        if (active) return
        active = true
        Log.i(TAG, "Starting synth")

        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            Log.e(TAG, "getMinBufferSize failed: $minBuf")
            active = false
            return
        }
        val bufSize = maxOf(minBuf, BUFFER_FRAMES * 2)

        try {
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
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack creation failed", e)
            active = false
            return
        }

        audioTrack?.play()
        Log.i(TAG, "AudioTrack playing, bufSize=$bufSize")

        renderJob = scope.launch(Dispatchers.Default) {
            val floatBuf = FloatArray(BUFFER_FRAMES)
            val pcmBuf = ShortArray(BUFFER_FRAMES)
            while (isActive && active) {
                floatBuf.fill(0f)

                val deadKeys = mutableListOf<Int>()
                for ((key, voice) in voices) {
                    val dead = voice.render(floatBuf, 0, BUFFER_FRAMES)
                    if (dead) deadKeys.add(key)
                }
                deadKeys.forEach { voices.remove(it) }

                // Float → PCM 16-bit with soft clipping
                for (i in floatBuf.indices) {
                    val x = floatBuf[i]
                    val clipped = when {
                        x > 0.95f -> 0.95f
                        x < -0.95f -> -0.95f
                        else -> x
                    }
                    pcmBuf[i] = (clipped * 32000f).roundToInt().toShort()
                }

                try {
                    audioTrack?.write(pcmBuf, 0, BUFFER_FRAMES)
                } catch (e: Exception) {
                    Log.e(TAG, "AudioTrack write failed", e)
                    break
                }
            }
        }
    }

    fun stop() {
        active = false
        renderJob?.cancel()
        renderJob = null
        voices.clear()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null
        Log.i(TAG, "Synth stopped")
    }

    fun noteOn(midi: Int, velocity: Int = 90) {
        if (!active) return
        if (voices.size >= MAX_VOICES) {
            val oldest = voices.entries.minByOrNull { it.value.createTime }
            oldest?.let { voices.remove(it.key) }
        }

        val freq = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
        val vel = (velocity / 127f).coerceIn(0.4f, 1.0f)
        voices[midi] = Voice(midi, vel, freq)
        Log.d(TAG, "noteOn: midi=$midi freq=${freq.roundToInt()}Hz voices=${voices.size}")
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
}
