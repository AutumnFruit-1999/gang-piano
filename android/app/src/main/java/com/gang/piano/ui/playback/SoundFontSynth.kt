package com.gang.piano.ui.playback

import android.content.Context
import com.gang.piano.data.audio.NativeAudioEngine
import com.gang.piano.data.remote.SharedOkHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber
import java.io.File

/**
 * SF2 音色文件管理器 —— 负责下载、缓存、加载 SoundFont 文件。
 *
 * 实际音频合成由 [NativeAudioEngine]（Oboe + FluidSynth）完成，
 * 本类只负责 SF2 文件的获取与缓存，加载时委托 [NativeAudioEngine.loadSoundFont]。
 */
class SoundFontSynth(
    private val context: Context,
    private val audioEngine: NativeAudioEngine,
) {
    companion object {
        private const val SF2_CACHE_DIR = "soundfont"
        private const val SF2_FILENAME = "piano.sf2"
        private const val SF2_ASSET_PATH = "soundfont/piano.sf2"
    }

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
                if (loadViaNativeEngine(cacheFile.absolutePath)) {
                    currentSf2 = filename
                    loadStatus = "音色已加载（缓存）"
                    return@withContext true
                }
                Timber.w("Cache file corrupted or native load failed, deleting")
                cacheFile.delete()
                sf2Loaded = false
            }

            // 2. 尝试 assets（仅默认文件名）
            if (filename == SF2_FILENAME) {
                try {
                    context.assets.open(SF2_ASSET_PATH).use { input ->
                        cacheFile.outputStream().use { out -> input.copyTo(out) }
                    }
                    Timber.i("Copied SF2 from assets: ${cacheFile.length()} bytes")
                    if (loadViaNativeEngine(cacheFile.absolutePath)) {
                        currentSf2 = filename
                        loadStatus = "音色已加载（内置）"
                        return@withContext true
                    }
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
            false
        }

    /** 通过 NativeAudioEngine 加载 SF2 文件 */
    private fun loadViaNativeEngine(path: String): Boolean {
        if (audioEngine.isRunning()) audioEngine.stop()
        val fontId = audioEngine.loadSoundFont(path)
        if (fontId >= 0) {
            sf2Loaded = true
            Timber.i("SF2 loaded via NativeAudioEngine OK: fontId=$fontId")
            return true
        }
        Timber.w("NativeAudioEngine.loadSoundFont failed for: $path")
        return false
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
                            val buf = ByteArray(32768)
                            var totalRead = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                output.write(buf, 0, n)
                                totalRead += n
                                if (totalRead % (256 * 1024) == 0L) {
                                    val mb = "%.1f".format(totalRead / (1024.0 * 1024.0))
                                    val totalMb =
                                        if (contentLength > 0) {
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
                    if (loadViaNativeEngine(cacheFile.absolutePath)) {
                        currentSf2 = cacheFile.name
                        loadStatus = "音色已加载"
                        true
                    } else {
                        loadStatus = "音色文件格式错误"
                        sf2Loaded = false
                        cacheFile.delete()
                        false
                    }
                } else {
                    val errorBody =
                        try {
                            response.body.string().take(200)
                        } catch (_: Exception) {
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
        audioEngine.allNotesOff()
        audioEngine.setSynthMode(1)
        sf2Loaded = false
        loadStatus = "未加载"
    }

    /** 检查某个音色文件是否已缓存。 */
    fun isCached(filename: String): Boolean {
        val cacheFile = File(File(context.cacheDir, SF2_CACHE_DIR), filename)
        return cacheFile.exists() && cacheFile.length() > 0
    }
}

/** 已移到 domain，typealias 让现有 ui 调用点无需改。 */
typealias SoundFontInfo = com.gang.piano.domain.SoundFontInfo
