package com.gang.piano.ui.playback

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import com.gang.piano.data.remote.SharedOkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber
import java.io.File

/**
 * 基于 SoundFont (SF2) 的钢琴合成器。
 *
 * **已废弃**：B3 用 FluidSynth + Oboe 替换了 TinySoundFont + AudioTrack。
 * 新的音频路径走 [com.gang.piano.data.audio.NativeAudioEngine]（FluidSynth）
 * 和 [com.gang.piano.data.audio.PlaybackController]。
 *
 * 本类的 native 方法（原 soundfont_synth_jni.c）已删除，调用会抛 UnsatisfiedLinkError。
 * B5/B6 完成 UI 迁移后整个文件删除。
 */
@Deprecated("B3: 被 NativeAudioEngine (FluidSynth) 替代，B5/B6 删除")
class SoundFontSynth(
    private val context: Context,
) : SynthEngine {
    companion object {
        private const val SF2_CACHE_DIR = "soundfont"
        private const val SF2_FILENAME = "piano.sf2"
        private const val SF2_ASSET_PATH = "soundfont/piano.sf2"

        init {
            System.loadLibrary("piano_synth")
        }
    }

    // ---- native methods (B3: 旧 JNI 已无 C++ 实现，安全降级) ----
    private fun nativeLoadFile(path: String, sampleRate: Int): Boolean {
        Timber.w("nativeLoadFile: 旧 JNI 已移除 (B3)，SF2 加载跳过")
        return false
    }

    private fun nativeLoadMemory(data: ByteArray, sampleRate: Int): Boolean {
        Timber.w("nativeLoadMemory: 旧 JNI 已移除 (B3)")
        return false
    }

    private fun nativeClose() {
        Timber.d("nativeClose: no-op (B3)")
    }

    private fun nativeNoteOn(key: Int, velocity: Float) {}

    private fun nativeNoteOff(key: Int) {}

    private fun nativeAllNotesOff() {}

    private fun nativeRender(buffer: ShortArray, frames: Int) {}

    private fun nativeActiveVoices(): Int = 0

    private fun nativeSetVolume(gain: Float) {}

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
     * 注意：此方法可能被用于初始加载或切换音色。切换时如果失败，
     * 调用方（SettingsViewModel）负责回退到之前的音色。
     *
     * @param serverUrl 服务器地址（如 "http://192.168.1.100:9999"）
     * @param filename  SF2 文件名（默认 "piano.sf2"）
     */
    suspend fun loadSoundFont(
        serverUrl: String? = null,
        filename: String = SF2_FILENAME,
    ): Boolean =
        withContext(Dispatchers.IO) {
            loadStatus = "正在加载音色..."
            Timber.i(
                "loadSoundFont: serverUrl=$serverUrl filename=$filename currentlyLoaded=$sf2Loaded current=$currentSf2",
            )

            val cacheDir = File(context.cacheDir, SF2_CACHE_DIR)
            cacheDir.mkdirs()
            val cacheFile = File(cacheDir, filename)

            // 1. 先尝试本地缓存
            if (cacheFile.exists() && cacheFile.length() > 0) {
                Timber.i("Loading SF2 from cache: ${cacheFile.absolutePath} (${cacheFile.length()} bytes)")
                if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                    sf2Loaded = true
                    currentSf2 = filename
                    loadStatus = "音色已加载（缓存）"
                    Timber.i("SF2 loaded from cache OK")
                    return@withContext true
                }
                Timber.w("Cache file corrupted or native load failed, deleting")
                cacheFile.delete()
                // nativeLoadFile 已经关闭了旧的 SF2
                sf2Loaded = false
            }

            // 2. 尝试 assets（仅默认文件名）
            if (filename == SF2_FILENAME) {
                try {
                    context.assets.open(SF2_ASSET_PATH).use { input ->
                        cacheFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    Timber.i("Copied SF2 from assets: ${cacheFile.length()} bytes")
                    if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                        sf2Loaded = true
                        currentSf2 = filename
                        loadStatus = "音色已加载（内置）"
                        return@withContext true
                    }
                    // nativeLoadFile 已经关闭了旧的 SF2
                    sf2Loaded = false
                } catch (_: Exception) {
                    Timber.i("No SF2 in assets, will try server download")
                }
            }

            // 3. 从服务器下载
            if (!serverUrl.isNullOrBlank()) {
                loadStatus = "正在下载音色文件..."
                Timber.i("Will download SF2 from server: $serverUrl filename=$filename")
                if (downloadSf2(serverUrl, filename, cacheFile)) {
                    return@withContext true
                }
                Timber.w("SF2 download/load failed")
            } else {
                Timber.w("No server URL provided, cannot download")
            }

            loadStatus = "音色加载失败"
            // 注意：不在这里设置 sf2Loaded = false。
            // 如果之前有音色加载（且 nativeLoadFile 没被调过），native 层仍可用。
            // 调用方（SettingsViewModel）负责判断状态和回退。
            false
        }

    private fun downloadSf2(
        serverUrl: String,
        filename: String,
        cacheFile: File,
    ): Boolean {
        val downloadUrl = "${serverUrl.trimEnd('/')}/app/soundfont/$filename"
        Timber.i("Downloading SF2: $downloadUrl")
        loadStatus = "正在连接服务器..."
        return try {
            val request =
                Request
                    .Builder()
                    .url(downloadUrl)
                    .get()
                    .build()
            SharedOkHttp.client.newCall(request).execute().use { response ->
                val code = response.code
                if (code == SharedOkHttp.HTTP_OK) {
                    val contentLength = response.body.contentLength()
                    Timber.i("SF2 download started: HTTP 200, contentLength=$contentLength")
                    loadStatus = "正在下载音色..."
                    val tmpFile = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
                    response.body.byteStream().use { input ->
                        tmpFile.outputStream().use { output ->
                            val buf = ByteArray(32768) // 更大缓冲区加速下载
                            var totalRead = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                totalRead += n
                                if (totalRead % (256 * 1024) == 0L) {
                                    val mb = "%.1f".format(totalRead / (1024.0 * 1024.0))
                                    val totalMb =
                                        if (contentLength >
                                            0
                                        ) {
                                            "%.1f".format(contentLength / (1024.0 * 1024.0))
                                        } else {
                                            "?"
                                        }
                                    loadStatus = "下载中 $mb/$totalMb MB"
                                }
                            }
                            Timber.i("Downloaded SF2: $totalRead bytes to ${tmpFile.absolutePath}")
                        }
                    }

                    if (!tmpFile.exists() || tmpFile.length() < 100) {
                        Timber.e("Downloaded file is too small or missing: ${tmpFile.length()} bytes")
                        loadStatus = "下载的文件无效"
                        tmpFile.delete()
                        return false
                    }

                    tmpFile.renameTo(cacheFile)
                    Timber.i("Renamed to cache: ${cacheFile.absolutePath} (${cacheFile.length()} bytes)")

                    loadStatus = "正在加载音色文件..."
                    if (nativeLoadFile(cacheFile.absolutePath, sampleRate)) {
                        sf2Loaded = true
                        currentSf2 = cacheFile.name
                        loadStatus = "音色已加载"
                        Timber.i("SF2 native load OK: $filename")
                        true
                    } else {
                        Timber.e("nativeLoadFile failed for downloaded SF2: ${cacheFile.absolutePath}")
                        loadStatus = "音色文件格式错误"
                        // nativeLoadFile 失败意味着旧的 SF2 也被关闭了
                        sf2Loaded = false
                        cacheFile.delete()
                        false
                    }
                } else {
                    val errorBody =
                        try {
                            response.body.string().take(200)
                        } catch (
                            _: Exception,
                        ) {
                            null
                        }
                    Timber.e("SF2 download failed: HTTP $code, body=$errorBody")
                    loadStatus = "服务器返回错误 (HTTP $code)"
                    false
                }
            }
        } catch (e: java.net.SocketTimeoutException) {
            Timber.e("SF2 download timeout: ${e.message}")
            loadStatus = "下载超时，请检查网络连接"
            false
        } catch (e: java.net.ConnectException) {
            Timber.e("SF2 download connect error: ${e.message}")
            loadStatus = "无法连接服务器"
            false
        } catch (e: Exception) {
            Timber.e(e, "SF2 download error: ${e.javaClass.simpleName}: ${e.message}")
            loadStatus = "下载出错：${e.message}"
            false
        }
    }

    /**
     * 获取服务器上可用的音色列表。
     *
     * B3：从 org.json 迁移到 kotlinx.serialization。
     * B5/B6 后本方法随整个文件删除，新路径走 SoundFontRepositoryImpl。
     */
    suspend fun fetchAvailableSoundFonts(serverUrl: String): List<SoundFontInfo> =
        withContext(Dispatchers.IO) {
            try {
                val url = "${serverUrl.trimEnd('/')}/app/soundfonts"
                val request =
                    Request
                        .Builder()
                        .url(url)
                        .get()
                        .build()
                val body =
                    SharedOkHttp.client.newCall(request).execute().use { response ->
                        if (response.code != SharedOkHttp.HTTP_OK) {
                            error("HTTP ${response.code}")
                        }
                        response.body.string()
                    }
                val json =
                    kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
                val wrapper = json.decodeFromString<SoundFontsResponse>(body)
                wrapper.soundfonts.map { dto ->
                    SoundFontInfo(
                        filename = dto.filename,
                        label = dto.label.ifEmpty { dto.filename },
                        description = dto.description,
                        size = dto.size,
                        downloadUrl = dto.downloadUrl,
                        sha256 = dto.sha256,
                    )
                }
            } catch (e: Exception) {
                Timber.w("fetchAvailableSoundFonts failed: ${e.message}")
                emptyList()
            }
        }

    @kotlinx.serialization.Serializable
    private data class SoundFontsResponse(
        val soundfonts: List<SoundFontDto> = emptyList(),
    )

    @kotlinx.serialization.Serializable
    private data class SoundFontDto(
        val filename: String,
        val label: String = "",
        val description: String = "",
        val size: Long = 0,
        @kotlinx.serialization.SerialName("download_url")
        val downloadUrl: String = "",
        val sha256: String = "",
    )

    /** 外部标记 SF2 为未加载（切回合成音色时调用）。 */
    fun markUnloaded() {
        sf2Loaded = false
        loadStatus = "未加载"
    }

    /** 检查某个音色文件是否已缓存。 */
    fun isCached(filename: String): Boolean {
        val cacheFile = File(File(context.cacheDir, SF2_CACHE_DIR), filename)
        return cacheFile.exists() && cacheFile.length() > 0
    }

    override fun start() {
        if (active) return
        active = true
        Timber.i("start()")

        audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val am = audioManager!!

        requestAudioFocus(am)

        val optRate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)
        val optFrames = am.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
        sampleRate = optRate?.toIntOrNull() ?: 44100
        bufferFrames = optFrames?.toIntOrNull() ?: 1024
        if (sampleRate < 44100) sampleRate = 44100
        if (bufferFrames < 256) bufferFrames = 256

        Timber.i("Device: sampleRate=$sampleRate bufferFrames=$bufferFrames")

        val track =
            createAudioTrack() ?: run {
                Timber.e("Cannot create AudioTrack")
                active = false
                return
            }
        audioTrack = track

        try {
            track.play()
        } catch (e: Exception) {
            Timber.e(e, "AudioTrack.play() failed")
            active = false
            releaseAudioFocus()
            return
        }

        renderThread =
            Thread({
                Timber.i("Render thread started")
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_URGENT_AUDIO)

                val pcmBuf = ShortArray(bufferFrames * 2) // stereo
                var totalWritten = 0L
                var logCounter = 0

                while (active) {
                    nativeRender(pcmBuf, bufferFrames)

                    if (logCounter++ % (sampleRate / bufferFrames) == 0) {
                        val voices = nativeActiveVoices()
                        val peak = pcmBuf.maxOf { kotlin.math.abs(it.toInt()) }
                        Timber.d("Render: voices=$voices peak=$peak written=$totalWritten")
                    }

                    try {
                        val written = track.write(pcmBuf, 0, bufferFrames * 2)
                        if (written < 0) {
                            Timber.e("write error: $written")
                            break
                        }
                        totalWritten += written
                    } catch (e: Exception) {
                        Timber.e(e, "write exception")
                        break
                    }
                }
                Timber.i("Render thread exiting, totalWritten=$totalWritten")
            }, "SFSynth-Render")
        renderThread!!.priority = Thread.MAX_PRIORITY
        renderThread!!.start()
    }

    private fun createAudioTrack(): AudioTrack? {
        val minBuf =
            AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
        if (minBuf <= 0) return null

        val bufSize = maxOf(minBuf * 4, bufferFrames * 4)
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
                            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build(),
                    ).setBufferSizeInBytes(bufSize)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                null
            } else {
                track
            }
        } catch (e: Exception) {
            Timber.w("AudioTrack creation failed: ${e.message}")
            null
        }
    }

    override fun noteOn(
        midi: Int,
        velocity: Int,
    ) {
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
        } catch (_: Exception) {
        }
        audioTrack = null
        nativeClose()
        sf2Loaded = false
        releaseAudioFocus()
        Timber.i("stop() completed")
    }

    @Suppress("deprecation")
    private fun requestAudioFocus(am: AudioManager) {
        focusChangeListener =
            AudioManager.OnAudioFocusChangeListener { change ->
                Timber.i("Audio focus changed: $change")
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
}

/** 已移到 domain，typealias 让现有 ui 调用点无需改。 */
typealias SoundFontInfo = com.gang.piano.domain.SoundFontInfo
