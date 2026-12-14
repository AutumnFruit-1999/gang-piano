package com.gang.piano.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * 基于 SoundFont (SF2) 的钢琴合成器。
 *
 * 使用 TinySoundFont (C) 加载 SF2 音色文件，实现专业级钢琴音质。
 * SF2 文件支持从 assets 加载或从服务器按需下载。
 *
 * 架构：
 * - Native 层：TinySoundFont 负责 SF2 解析、音符合成
 * - Kotlin 层：AudioTrack 实时播放 + 渲染线程
 */
class SoundFontSynth(private val context: Context) : SynthEngine {

    companion object {
        private const val TAG = "SoundFontSynth"
        private const val SF2_CACHE_DIR = "soundfont"
        private const val SF2_FILENAME = "piano.sf2"
        private const val SF2_ASSET_PATH = "soundfont/piano.sf2"

        init {
            System.loadLibrary("piano_synth")
        }
    }

    /* ---- native methods ---- */
    private external fun nativeLoadFile(path: String, sampleRate: Int): Boolean
    private external fun nativeLoadMemory(data: ByteArray, sampleRate: Int): Boolean
    private external fun nativeClose()
    private external fun nativeNoteOn(key: Int, velocity: Float)
    private external fun nativeNoteOff(key: Int)
    private external fun nativeAllNotesOff()
    private external fun nativeRender(buffer: ShortArray, frames: Int)
    private external fun nativeActiveVoices(): Int
    private external fun nativeSetVolume(gain: Float)

    private var audioTrack: AudioTrack? = null
    private var renderThread: Thread? = null
    @Volatile private var active = false
    private var sampleRate = 44100
    private var bufferFrames = 1024
    private var audioManager: AudioManager? = null
    @Suppress("deprecation")
    private var focusChangeListener: AudioManager.OnAudioFocusChangeListener? = null

    /** SF2 是否已加载 */
    @Volatile var sf2Loaded = false
        private set

    /** 加载状态信息 */
    @Volatile var loadStatus: String = "未加载"
        private set

    /** 当前使用的音色文件名。 */
    @Volatile var currentSf2: String = SF2_FILENAME
        private set

    /**
     * 加载 SF2 文件。优先从缓存加载，没有则从服务器下载。
     *
     * @param serverUrl 服务器地址（如 "http://192.168.1.100:9999"）
     * @param filename  SF2 文件名（默认 "piano.sf2"）
     */
    suspend fun loadSoundFont(
        serverUrl: String? = null,
        filename: String = SF2_FILENAME
    ): Boolean = withContext(Dispatchers.IO) {
        loadStatus = "正在加载音色..."
        Log.i(TAG, "loadSoundFont: serverUrl=$serverUrl filename=$filename")

        val cacheDir = File(context.cacheDir, SF2_CACHE_DIR)
        cacheDir.mkdirs()
        val cacheFile = File(cacheDir, filename)

        // 1. 先尝试本地缓存
        if (cacheFile.exists() && cacheFile.length() > 0) {
            Log.i(TAG, "Loading SF2 from cache: ${cacheFile.absolutePath} (${cacheFile.length()} bytes)")
            if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                sf2Loaded = true
                currentSf2 = filename
                loadStatus = "音色已加载（缓存）"
                return@withContext true
            }
            Log.w(TAG, "Cache file corrupted, deleting")
            cacheFile.delete()
        }

        // 2. 尝试 assets（仅默认文件名）
        if (filename == SF2_FILENAME) {
            try {
                context.assets.open(SF2_ASSET_PATH).use { input ->
                    cacheFile.outputStream().use { out -> input.copyTo(out) }
                }
                Log.i(TAG, "Copied SF2 from assets: ${cacheFile.length()} bytes")
                if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                    sf2Loaded = true
                    currentSf2 = filename
                    loadStatus = "音色已加载（内置）"
                    return@withContext true
                }
            } catch (_: Exception) {
                Log.i(TAG, "No SF2 in assets, will try server download")
            }
        }

        // 3. 从服务器下载
        if (!serverUrl.isNullOrBlank()) {
            if (downloadSf2(serverUrl, filename, cacheFile)) {
                return@withContext true
            }
        }

        loadStatus = "音色加载失败（使用合成音色）"
        sf2Loaded = false
        false
    }

    private fun downloadSf2(serverUrl: String, filename: String, cacheFile: File): Boolean {
        val downloadUrl = "${serverUrl.trimEnd('/')}/app/soundfont/$filename"
        Log.i(TAG, "Downloading SF2: $downloadUrl")
        loadStatus = "正在下载钢琴音色..."
        return try {
            val conn = URL(downloadUrl).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 60_000
            conn.requestMethod = "GET"

            if (conn.responseCode == 200) {
                val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                conn.inputStream.use { input ->
                    tmpFile.outputStream().use { output ->
                        val buf = ByteArray(8192)
                        var totalRead = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            totalRead += n
                            if (totalRead % (512 * 1024) == 0L) {
                                loadStatus = "下载中... ${totalRead / 1024}KB"
                            }
                        }
                        Log.i(TAG, "Downloaded SF2: $totalRead bytes")
                    }
                }
                conn.disconnect()
                tmpFile.renameTo(cacheFile)
                if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                    sf2Loaded = true
                    currentSf2 = cacheFile.name
                    loadStatus = "音色已加载（已下载）"
                    true
                } else {
                    cacheFile.delete()
                    false
                }
            } else {
                Log.w(TAG, "SF2 download failed: HTTP ${conn.responseCode}")
                conn.disconnect()
                false
            }
        } catch (e: Exception) {
            Log.w(TAG, "SF2 download error: ${e.message}")
            false
        }
    }

    /**
     * 获取服务器上可用的音色列表。
     */
    suspend fun fetchAvailableSoundFonts(serverUrl: String): List<SoundFontInfo> =
        withContext(Dispatchers.IO) {
            try {
                val url = "${serverUrl.trimEnd('/')}/app/soundfonts"
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.connectTimeout = 5_000
                conn.readTimeout = 10_000
                val body = conn.inputStream.use { it.bufferedReader().readText() }
                conn.disconnect()
                val json = org.json.JSONObject(body)
                val arr = json.getJSONArray("soundfonts")
                (0 until arr.length()).map { i ->
                    val obj = arr.getJSONObject(i)
                    SoundFontInfo(
                        filename = obj.getString("filename"),
                        label = obj.optString("label", obj.getString("filename")),
                        description = obj.optString("description", ""),
                        size = obj.getLong("size"),
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "fetchAvailableSoundFonts failed: ${e.message}")
                emptyList()
            }
        }

    /** 检查某个音色文件是否已缓存。 */
    fun isCached(filename: String): Boolean {
        val cacheFile = File(File(context.cacheDir, SF2_CACHE_DIR), filename)
        return cacheFile.exists() && cacheFile.length() > 0
    }

    override fun start() {
        if (active) return
        active = true
        Log.i(TAG, "start()")

        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val am = audioManager!!

        requestAudioFocus(am)

        val optRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        val optFrames = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        sampleRate = optRate?.toIntOrNull() ?: 44100
        bufferFrames = optFrames?.toIntOrNull() ?: 1024
        if (sampleRate < 44100) sampleRate = 44100
        if (bufferFrames < 256) bufferFrames = 256

        Log.i(TAG, "Device: sampleRate=$sampleRate bufferFrames=$bufferFrames")

        val track = createAudioTrack() ?: run {
            Log.e(TAG, "Cannot create AudioTrack")
            active = false
            return
        }
        audioTrack = track

        try {
            track.play()
        } catch (e: Exception) {
            Log.e(TAG, "AudioTrack.play() failed", e)
            active = false
            releaseAudioFocus()
            return
        }

        renderThread = Thread({
            Log.i(TAG, "Render thread started")
            android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)

            val pcmBuf = ShortArray(bufferFrames * 2) // stereo
            var totalWritten = 0L
            var logCounter = 0

            while (active) {
                nativeRender(pcmBuf, bufferFrames)

                if (logCounter++ % (sampleRate / bufferFrames) == 0) {
                    val voices = nativeActiveVoices()
                    val peak = pcmBuf.maxOf { kotlin.math.abs(it.toInt()) }
                    Log.d(TAG, "Render: voices=$voices peak=$peak written=$totalWritten")
                }

                try {
                    val written = track.write(pcmBuf, 0, bufferFrames * 2)
                    if (written < 0) {
                        Log.e(TAG, "write error: $written")
                        break
                    }
                    totalWritten += written
                } catch (e: Exception) {
                    Log.e(TAG, "write exception", e)
                    break
                }
            }
            Log.i(TAG, "Render thread exiting, totalWritten=$totalWritten")
        }, "SFSynth-Render")
        renderThread!!.priority = Thread.MAX_PRIORITY
        renderThread!!.start()
    }

    private fun createAudioTrack(): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) return null

        val bufSize = maxOf(minBuf * 4, bufferFrames * 4)
        return try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                null
            } else track
        } catch (e: Exception) {
            Log.w(TAG, "AudioTrack creation failed: ${e.message}")
            null
        }
    }

    override fun noteOn(midi: Int, velocity: Int) {
        if (!active || !sf2Loaded) return
        val vel = (velocity / 127f).coerceIn(0.1f, 1.0f)
        nativeNoteOn(midi, vel)
    }

    override fun noteOff(midi: Int) {
        if (!sf2Loaded) return
        nativeNoteOff(midi)
    }

    override fun allNotesOff() {
        if (!sf2Loaded) return
        nativeAllNotesOff()
    }

    fun setVolume(gain: Float) {
        nativeSetVolume(gain.coerceIn(0f, 2f))
    }

    override fun stop() {
        active = false
        renderThread?.join(500)
        renderThread = null
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Exception) {}
        audioTrack = null
        nativeClose()
        sf2Loaded = false
        releaseAudioFocus()
        Log.i(TAG, "stop() completed")
    }

    @Suppress("deprecation")
    private fun requestAudioFocus(am: AudioManager) {
        focusChangeListener = AudioManager.OnAudioFocusChangeListener { change ->
            Log.i(TAG, "Audio focus changed: $change")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setOnAudioFocusChangeListener(focusChangeListener!!)
                .build()
            am.requestAudioFocus(req)
        } else {
            am.requestAudioFocus(focusChangeListener, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN)
        }
    }

    @Suppress("deprecation")
    private fun releaseAudioFocus() {
        audioManager?.let { am ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusChangeListener?.let {
                    val req = android.media.AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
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
}

data class SoundFontInfo(
    val filename: String,
    val label: String,
    val description: String,
    val size: Long,
)
