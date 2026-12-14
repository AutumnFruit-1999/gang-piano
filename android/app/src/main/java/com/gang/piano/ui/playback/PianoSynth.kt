package com.gang.piano.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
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
 * 使用独立线程 + PCM 16-bit 输出。
 */
class PianoSynth(private val context: Context) {

    companion object {
        private const val TAG = "PianoSynth"
        private const val MAX_VOICES = 16
    }

    private val HARMONICS = floatArrayOf(1.0f, 0.5f, 0.3f, 0.2f, 0.12f)

    private val voices = ConcurrentHashMap<Int, Voice>()
    private var audioTrack: AudioTrack? = null
    private var renderThread: Thread? = null
    @Volatile private var active = false
    private var sampleRate = 44100
    private var bufferFrames = 1024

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

        fun render(outBuf: FloatArray, offset: Int, count: Int, sr: Int): Boolean {
            val twoPi = 2.0 * PI
            val phaseInc = twoPi * freq / sr
            for (i in 0 until count) {
                val t = frameCount.toDouble() / sr
                val attack = if (t < 0.003) (t / 0.003).toFloat() else 1.0f
                val decay = exp(-decayRate * t).toFloat()
                val release = if (released) {
                    val rt = (frameCount - releaseFrame).toDouble() / sr
                    exp(-15.0 * rt).toFloat()
                } else 1.0f

                val envelope = attack * decay * release * velocity
                if (envelope < 0.0005f) return true

                var sample = 0f
                for ((h, amp) in HARMONICS.withIndex()) {
                    val n = h + 1
                    if (freq * n > sr / 2) break
                    val hDecay = exp(-decayRate * t * (1.0 + h * 0.4)).toFloat()
                    sample += (sin(phase * n) * amp * hDecay).toFloat()
                }

                outBuf[offset + i] += sample * envelope * 0.8f
                phase += phaseInc
                if (phase > twoPi * 6) phase -= twoPi * 6
                frameCount++
            }
            return false
        }
    }

    fun start() {
        if (active) return
        active = true
        Log.i(TAG, "start() called")

        // 获取系统推荐的采样率
        val am = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val optRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        val optFrames = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        sampleRate = optRate?.toIntOrNull() ?: 44100
        bufferFrames = optFrames?.toIntOrNull() ?: 1024
        Log.i(TAG, "Device optimal: sampleRate=$sampleRate bufferFrames=$bufferFrames")

        // 至少 44100
        if (sampleRate < 44100) sampleRate = 44100
        // buffer 至少 512
        if (bufferFrames < 512) bufferFrames = 512

        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            Log.e(TAG, "getMinBufferSize error: $minBuf, trying stereo...")
            active = false
            return
        }
        // 使用至少 4 倍最小缓冲区
        val bufSize = maxOf(minBuf * 4, bufferFrames * 2)
        Log.i(TAG, "Using sampleRate=$sampleRate minBuf=$minBuf bufSize=$bufSize")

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
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            val track = audioTrack!!
            Log.i(TAG, "AudioTrack: state=${track.state} playState=${track.playState} " +
                    "sessionId=${track.audioSessionId} sampleRate=${track.sampleRate} " +
                    "channelCount=${track.channelCount}")

            // 设置媒体音量流
            track.play()
            Log.i(TAG, "AudioTrack playing: playState=${track.playState}")
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack creation/play failed", e)
            active = false
            return
        }

        renderThread = Thread({
            Log.i(TAG, "Render thread started (sampleRate=$sampleRate, bufferFrames=$bufferFrames)")
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)
            val floatBuf = FloatArray(bufferFrames)
            val pcmBuf = ShortArray(bufferFrames)
            var totalWritten = 0L
            while (active) {
                floatBuf.fill(0f)

                val deadKeys = mutableListOf<Int>()
                for ((key, voice) in voices) {
                    val dead = voice.render(floatBuf, 0, bufferFrames, sampleRate)
                    if (dead) deadKeys.add(key)
                }
                deadKeys.forEach { voices.remove(it) }

                for (i in floatBuf.indices) {
                    val x = floatBuf[i].coerceIn(-0.95f, 0.95f)
                    pcmBuf[i] = (x * 32000f).roundToInt().toShort()
                }

                try {
                    val written = audioTrack?.write(pcmBuf, 0, bufferFrames) ?: -1
                    if (written < 0) {
                        Log.e(TAG, "write error: $written after total=$totalWritten")
                        break
                    }
                    totalWritten += written
                } catch (e: Exception) {
                    Log.e(TAG, "write exception after total=$totalWritten", e)
                    break
                }
            }
            Log.i(TAG, "Render thread exiting, totalWritten=$totalWritten")
        }, "PianoSynth-Render")
        renderThread!!.priority = Thread.MAX_PRIORITY
        renderThread!!.start()
    }

    fun stop() {
        active = false
        renderThread?.join(500)
        renderThread = null
        voices.clear()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null
        Log.i(TAG, "stop() completed")
    }

    fun noteOn(midi: Int, velocity: Int = 90) {
        if (!active) {
            Log.w(TAG, "noteOn($midi) ignored: synth not active")
            return
        }
        if (voices.size >= MAX_VOICES) {
            val oldest = voices.entries.minByOrNull { it.value.createTime }
            oldest?.let { voices.remove(it.key) }
        }
        val freq = 440.0 * 2.0.pow((midi - 69.0) / 12.0)
        val vel = (velocity / 127f).coerceIn(0.4f, 1.0f)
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
}
