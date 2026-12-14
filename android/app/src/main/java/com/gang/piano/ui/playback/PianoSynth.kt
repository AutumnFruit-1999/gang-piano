package com.gang.piano.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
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
 * 使用独立线程 + PCM 16-bit 立体声输出。
 *
 * 兼容措施：
 * - 请求音频焦点（华为 EMUI 等 ROM 需要）
 * - 立体声输出（部分设备不支持单声道 AudioTrack）
 * - 启动时播放测试音验证音频通路
 * - 自动检测设备最佳采样率
 */
class PianoSynth(
    private val context: Context,
) : SynthEngine {
    companion object {
        private const val TAG = "PianoSynth"
        private const val MAX_VOICES = 16
        private val HARMONICS = floatArrayOf(1.0f, 0.5f, 0.3f, 0.2f, 0.12f)
    }

    private val voices = ConcurrentHashMap<Int, Voice>()
    private var audioTrack: AudioTrack? = null
    private var renderThread: Thread? = null

    @Volatile private var active = false
    private var sampleRate = 44100
    private var bufferFrames = 1024
    private var audioManager: AudioManager? = null

    @Suppress("deprecation")
    private var focusChangeListener: AudioManager.OnAudioFocusChangeListener? = null

    private inner class Voice(
        val midi: Int,
        val velocity: Float,
        val freq: Double,
    ) {
        var phase = 0.0
        var released = false
        var releaseFrame = 0L
        var frameCount = 0L
        val createTime = System.nanoTime()

        val decayRate: Double =
            when {
                midi >= 84 -> 4.0
                midi >= 72 -> 2.5
                midi >= 60 -> 1.5
                midi >= 48 -> 1.0
                else -> 0.6
            }

        fun render(
            outBuf: FloatArray,
            offset: Int,
            count: Int,
            sr: Int,
            stereo: Boolean,
        ): Boolean {
            val twoPi = 2.0 * PI
            val phaseInc = twoPi * freq / sr
            val step = if (stereo) 2 else 1
            for (i in 0 until count) {
                val t = frameCount.toDouble() / sr
                val attack = if (t < 0.003) (t / 0.003).toFloat() else 1.0f
                val decay = exp(-decayRate * t).toFloat()
                val release =
                    if (released) {
                        val rt = (frameCount - releaseFrame).toDouble() / sr
                        exp(-15.0 * rt).toFloat()
                    } else {
                        1.0f
                    }

                val envelope = attack * decay * release * velocity
                // 至少存活 10ms 才允许自然衰减死亡，避免第 0 帧 attack=0 导致立即被杀
                if (envelope < 0.0005f && t > 0.01) return true

                var sample = 0f
                for ((h, amp) in HARMONICS.withIndex()) {
                    val n = h + 1
                    if (freq * n > sr / 2) break
                    val hDecay = exp(-decayRate * t * (1.0 + h * 0.4)).toFloat()
                    sample += (sin(phase * n) * amp * hDecay).toFloat()
                }

                val out = sample * envelope * 0.9f
                if (stereo) {
                    outBuf[offset + i * 2] += out
                    outBuf[offset + i * 2 + 1] += out
                } else {
                    outBuf[offset + i] += out
                }
                phase += phaseInc
                if (phase > twoPi * 6) phase -= twoPi * 6
                frameCount++
            }
            return false
        }
    }

    override fun start() {
        if (active) return
        active = true
        Log.i(TAG, "start() called")

        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val am = audioManager!!

        // ---- 请求音频焦点（华为等 ROM 需要） ----
        requestAudioFocus(am)

        // ---- 获取系统推荐的采样率 ----
        val optRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        val optFrames = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        sampleRate = optRate?.toIntOrNull() ?: 44100
        bufferFrames = optFrames?.toIntOrNull() ?: 1024
        Log.i(TAG, "Device optimal: sampleRate=$sampleRate bufferFrames=$bufferFrames")

        if (sampleRate < 44100) sampleRate = 44100
        if (bufferFrames < 256) bufferFrames = 256

        // ---- 检查当前媒体音量 ----
        val vol = am.getStreamVolume(AudioManager.STREAM_MUSIC)
        val maxVol = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        Log.i(TAG, "Media volume: $vol / $maxVol")

        // ---- 尝试立体声（更好兼容性），失败则回退单声道 ----
        val track = createAudioTrack(stereo = true) ?: createAudioTrack(stereo = false)
        if (track == null) {
            Log.e(TAG, "FATAL: cannot create AudioTrack in either stereo or mono!")
            active = false
            return
        }
        audioTrack = track
        val isStereo = track.channelCount == 2

        Log.i(
            TAG,
            "AudioTrack created: state=${track.state} channels=${track.channelCount} " +
                "sampleRate=${track.sampleRate} sessionId=${track.audioSessionId} " +
                "encoding=${track.audioFormat} bufferCapacity=${track.bufferCapacityInFrames}",
        )

        try {
            track.play()
            Log.i(TAG, "AudioTrack.play(): playState=${track.playState}")
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack.play() failed", e)
            active = false
            releaseAudioFocus()
            return
        }

        // ---- 播放启动测试音 (440Hz, 50ms) 验证音频通路 ----
        playTestTone(track, isStereo)

        // ---- 启动渲染线程 ----
        val samplesPerFrame = if (isStereo) 2 else 1
        renderThread =
            Thread({
                Log.i(
                    TAG,
                    "Render thread started (sampleRate=$sampleRate, stereo=$isStereo, " +
                        "bufferFrames=$bufferFrames)",
                )
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)

                val floatBuf = FloatArray(bufferFrames * samplesPerFrame)
                val pcmBuf = ShortArray(bufferFrames * samplesPerFrame)
                var totalWritten = 0L
                var logCounter = 0

                while (active) {
                    floatBuf.fill(0f)

                    val deadKeys = mutableListOf<Int>()
                    for ((key, voice) in voices) {
                        val dead = voice.render(floatBuf, 0, bufferFrames, sampleRate, isStereo)
                        if (dead) deadKeys.add(key)
                    }
                    deadKeys.forEach { voices.remove(it) }

                    val totalSamples = bufferFrames * samplesPerFrame
                    for (i in 0 until totalSamples) {
                        val x = floatBuf[i].coerceIn(-0.95f, 0.95f)
                        pcmBuf[i] = (x * 32000f).roundToInt().toShort()
                    }

                    // 每秒日志一次
                    if (logCounter++ % (sampleRate / bufferFrames) == 0) {
                        val hasSignal = pcmBuf.any { it.toInt() != 0 }
                        val peak = pcmBuf.maxOf { kotlin.math.abs(it.toInt()) }
                        Log.d(
                            TAG,
                            "Render: voices=${voices.size} hasSignal=$hasSignal peak=$peak " +
                                "totalWritten=$totalWritten playState=${track.playState}",
                        )
                    }

                    try {
                        val written = track.write(pcmBuf, 0, totalSamples)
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

    private fun createAudioTrack(stereo: Boolean): AudioTrack? {
        val channelMask = if (stereo) AudioFormat.CHANNEL_OUT_STEREO else AudioFormat.CHANNEL_OUT_MONO
        val channelLabel = if (stereo) "stereo" else "mono"

        val minBuf =
            AudioTrack.getMinBufferSize(
                sampleRate,
                channelMask,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuf <= 0) {
            Log.w(TAG, "getMinBufferSize($channelLabel) error: $minBuf")
            return null
        }

        val bufSize = maxOf(minBuf * 4, bufferFrames * (if (stereo) 4 else 2))
        Log.i(TAG, "Creating $channelLabel AudioTrack: sampleRate=$sampleRate minBuf=$minBuf bufSize=$bufSize")

        return try {
            val track =
                AudioTrack
                    .Builder()
                    .setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    ).setAudioFormat(
                        AudioFormat
                            .Builder()
                            .setSampleRate(sampleRate)
                            .setChannelMask(channelMask)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    ).setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                Log.w(TAG, "$channelLabel AudioTrack not initialized: state=${track.state}")
                track.release()
                null
            } else {
                Log.i(TAG, "$channelLabel AudioTrack initialized successfully")
                track
            }
        } catch (e: Exception) {
            Log.w(TAG, "$channelLabel AudioTrack creation failed: ${e.message}")
            null
        }
    }

    /** 播放一个短促的 440Hz 测试音（50ms），确认音频硬件路径通畅。 */
    private fun playTestTone(
        track: AudioTrack,
        stereo: Boolean,
    ) {
        val toneFrames = (sampleRate * 0.05).toInt() // 50ms
        val samplesPerFrame = if (stereo) 2 else 1
        val totalSamples = toneFrames * samplesPerFrame
        val pcm = ShortArray(totalSamples)

        for (i in 0 until toneFrames) {
            val t = i.toDouble() / sampleRate
            val envelope =
                if (t < 0.005) {
                    (t / 0.005)
                } else if (t > 0.04) {
                    ((0.05 - t) / 0.01)
                } else {
                    1.0
                }
            val sample = (sin(2.0 * PI * 440.0 * t) * envelope * 24000).roundToInt().toShort()
            if (stereo) {
                pcm[i * 2] = sample
                pcm[i * 2 + 1] = sample
            } else {
                pcm[i] = sample
            }
        }

        val written = track.write(pcm, 0, totalSamples)
        Log.i(TAG, "Test tone: wrote $written/$totalSamples samples (${toneFrames}frames @ 440Hz)")
    }

    @Suppress("deprecation")
    private fun requestAudioFocus(am: AudioManager) {
        focusChangeListener =
            AudioManager.OnAudioFocusChangeListener { change ->
                Log.i(TAG, "Audio focus changed: $change")
            }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req =
                android.media.AudioFocusRequest
                    .Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(
                        AudioAttributes
                            .Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build(),
                    ).setOnAudioFocusChangeListener(focusChangeListener!!)
                    .build()
            val result = am.requestAudioFocus(req)
            Log.i(
                TAG,
                "requestAudioFocus (API26+): result=$result " +
                    "(${if (result == AudioManager.AUDIOFOCUS_REQUEST_GRANTED) "GRANTED" else "DENIED"})",
            )
        } else {
            val result =
                am.requestAudioFocus(
                    focusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN,
                )
            Log.i(TAG, "requestAudioFocus (legacy): result=$result")
        }
    }

    @Suppress("deprecation")
    private fun releaseAudioFocus() {
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusChangeListener?.let {
                    val req =
                        android.media.AudioFocusRequest
                            .Builder(AudioManager.AUDIOFOCUS_GAIN)
                            .setOnAudioFocusChangeListener(it)
                            .build()
                    am.abandonAudioFocusRequest(req)
                }
            } else {
                am.abandonAudioFocus(focusChangeListener)
            }
        }
        focusChangeListener = null
        audioManager = null
    }

    override fun stop() {
        active = false
        renderThread?.join(500)
        renderThread = null
        voices.clear()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
        releaseAudioFocus()
        Log.i(TAG, "stop() completed")
    }

    override fun noteOn(
        midi: Int,
        velocity: Int,
    ) {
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
        Log.d(TAG, "noteOn midi=$midi freq=${freq.roundToInt()}Hz voices=${voices.size}")
    }

    override fun noteOff(midi: Int) {
        voices[midi]?.let {
            if (!it.released) {
                it.released = true
                it.releaseFrame = it.frameCount
            }
        }
    }

    override fun allNotesOff() {
        for ((_, voice) in voices) {
            if (!voice.released) {
                voice.released = true
                voice.releaseFrame = voice.frameCount
            }
        }
    }
}
