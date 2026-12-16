package com.gang.piano.ui.settings

import android.content.Context
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.data.PackImporter
import com.gang.piano.data.PackVerifier
import com.gang.piano.data.ZipReader
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.Settings
import com.gang.piano.domain.SoundFontInfo
import com.gang.piano.domain.repository.SettingsRepository
import com.gang.piano.ui.ImportState
import com.gang.piano.ui.playback.SoundFontSynth
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import javax.inject.Inject

/**
 * 设置页的 ViewModel。
 *
 * 职责：设置读写、连接测试、曲库包导入、SF2 音色管理。
 */
@HiltViewModel
class SettingsViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val settingsRepo: SettingsRepository,
        val soundFontSynth: SoundFontSynth,
    ) : ViewModel() {
        /** 设置快照。Screen 直接读这个 state。 */
        var settings by mutableStateOf(Settings())
            private set

        val settingsFlow: StateFlow<Settings> =
            settingsRepo.settings
                .stateIn(viewModelScope, SharingStarted.Eagerly, Settings())

        /** 连接测试结果。 */
        var connectionTestResult by mutableStateOf<String?>(null)
            private set

        /** 手动导入进度。 */
        var importState by mutableStateOf<ImportState>(ImportState.Idle)
            private set

        /** SF2 加载状态。 */
        var sf2Status by mutableStateOf("未加载")
            private set

        /** 服务器上可用的音色列表。 */
        var availableSoundFonts by mutableStateOf<List<SoundFontInfo>>(emptyList())
            private set

        /** 正在下载的音色文件名。 */
        var sf2DownloadingFile by mutableStateOf<String?>(null)
            private set

        /** SF2 下载/切换错误信息。 */
        var sf2Error by mutableStateOf<String?>(null)
            private set

        /** 是否为在线模式。 */
        val isOnlineMode: Boolean get() = settings.updateUrl.trim().isNotEmpty()

        /** 缓存大小（字节）。 */
        var cacheSizeBytes by mutableStateOf(0L)
            private set

        private var urlReloadJob: Job? = null

        /** 通知 LibraryViewModel 需要重新加载曲库的回调（B5 迁 Navigation 后改为 SharedFlow）。 */
        var onLibraryNeedsReload: (() -> Unit)? = null

        init {
            viewModelScope.launch {
                settingsFlow.collect { s -> settings = s }
            }
            preloadSoundFont()
            refreshCacheSize()
        }

        fun updateSettings(block: (Settings) -> Settings) {
            val prev = settings
            val next = block(prev)
            settings = next
            viewModelScope.launch { settingsRepo.update { next } }

            if (prev.updateUrl.trim() != next.updateUrl.trim()) {
                urlReloadJob?.cancel()
                urlReloadJob =
                    viewModelScope.launch {
                        delay(1000)
                        onLibraryNeedsReload?.invoke()
                        if (!soundFontSynth.sf2Loaded) preloadSoundFont()
                    }
            }
        }

        fun testConnection() {
            val url = settings.updateUrl.trim()
            if (url.isEmpty()) {
                connectionTestResult = "❌ 请先填写服务器地址"
                return
            }
            connectionTestResult = "⏳ 正在测试连接..."
            viewModelScope.launch {
                when (val result = withContext(Dispatchers.IO) { settingsRepo.testConnection(url) }) {
                    is Outcome.Success -> {
                        val r = result.value
                        connectionTestResult =
                            "✅ 连接成功！（${r.elapsedMs}ms）\n服务器返回 ${r.scoreCount} 首曲目\nURL: ${r.url}/app/catalog\nHTTP ${r.httpCode}"
                    }
                    is Outcome.Failure -> {
                        connectionTestResult = "❌ 连接失败"
                    }
                }
            }
        }

        fun resetToOnlineSource() {
            updateSettings { it.copy(importedVersion = 0) }
            onLibraryNeedsReload?.invoke()
        }

        // ---- SF2 音色管理 ----

        private fun preloadSoundFont() {
            viewModelScope.launch {
                val url = settings.updateUrl.trim().ifEmpty { null }
                sf2Status = "加载中..."
                val sf2File = settings.sf2Filename.ifEmpty { "piano.sf2" }
                val ok = soundFontSynth.loadSoundFont(url, sf2File)
                sf2Status = if (ok) "已加载" else "未加载（使用合成音色）"
                Timber.i("SF2 preload: ok=$ok status=$sf2Status file=$sf2File")
                if (url != null) {
                    availableSoundFonts = soundFontSynth.fetchAvailableSoundFonts(url)
                }
            }
        }

        fun switchSoundFont(filename: String) {
            if (sf2DownloadingFile != null) return
            sf2DownloadingFile = filename
            sf2Error = null
            viewModelScope.launch {
                val url = settings.updateUrl.trim()
                val previousFile = soundFontSynth.currentSf2
                val wasLoaded = soundFontSynth.sf2Loaded
                val ok = soundFontSynth.loadSoundFont(url.ifEmpty { null }, filename)
                sf2DownloadingFile = null
                refreshCacheSize()
                if (ok) {
                    sf2Status = "已加载"
                    sf2Error = null
                    updateSettings { it.copy(sf2Filename = filename) }
                } else {
                    val failReason = soundFontSynth.loadStatus
                    if (wasLoaded && previousFile != filename) {
                        val restored = soundFontSynth.loadSoundFont(url.ifEmpty { null }, previousFile)
                        if (restored) {
                            sf2Status = "已加载"
                            sf2Error = "切换到 $filename 失败（已恢复原音色）：$failReason"
                        } else {
                            sf2Status = "未加载（使用合成音色）"
                            sf2Error = "切换失败且无法恢复：$failReason"
                        }
                    } else {
                        sf2Status = "切换失败"
                        sf2Error = "加载失败：$failReason"
                    }
                }
            }
        }

        /** 切回合成音色：标记 SF2 未加载，下次发音走数学合成。 */
        fun switchToSynth() {
            if (soundFontSynth.sf2Loaded) {
                soundFontSynth.markUnloaded()
                sf2Status = "未加载"
                updateSettings { it.copy(sf2Filename = "") }
            }
        }

        /** 清理所有缓存。 */
        fun clearCache() {
            viewModelScope.launch(Dispatchers.IO) {
                val importedDir = File(context.filesDir, "imported")
                val cacheDir = context.cacheDir
                importedDir.deleteRecursively()
                cacheDir.deleteRecursively()
                withContext(Dispatchers.Main) {
                    cacheSizeBytes = 0L
                    // 导入包目录已删，版本号留着会让曲库来源指向不存在的包
                    if (settings.importedVersion != 0) {
                        updateSettings { it.copy(importedVersion = 0) }
                    }
                }
            }
        }

        /** 重算缓存大小。进入设置页、下载音色、导入曲库包后都要刷新，否则显示的是进程启动时的旧值。 */
        fun refreshCacheSize() {
            viewModelScope.launch(Dispatchers.IO) {
                val importedSize = File(context.filesDir, "imported").walkBottomUp().sumOf { it.length() }
                val cacheSize = context.cacheDir.walkBottomUp().sumOf { it.length() }
                withContext(Dispatchers.Main) {
                    cacheSizeBytes = importedSize + cacheSize
                }
            }
        }

        fun refreshSoundFontList() {
            val url = settings.updateUrl.trim()
            if (url.isEmpty()) return
            viewModelScope.launch {
                availableSoundFonts = soundFontSynth.fetchAvailableSoundFonts(url)
            }
        }

        // ---- 曲库包导入 ----

        fun importPack(uri: android.net.Uri) {
            importState = ImportState.Running
            viewModelScope.launch(Dispatchers.IO) {
                val root = File(context.filesDir, "imported")
                var tmp: File? = null
                var dest: File? = null
                var backup: File? = null
                try {
                    val bytes =
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("无法读取所选文件")

                    root.mkdirs()
                    val spaceError = checkDiskSpace(root, bytes.size.toLong() * 2)
                    if (spaceError != null) {
                        withContext(Dispatchers.Main) { importState = ImportState.Failed(listOf(spaceError)) }
                        return@launch
                    }
                    val entries = ZipReader.readAll(bytes)
                    if (entries.isEmpty()) throw IllegalStateException("不是有效的 zip 曲库包")

                    val check = PackImporter.check(entries)
                    if (!check.ok || check.manifest == null || check.catalog == null) {
                        withContext(Dispatchers.Main) { importState = ImportState.Failed(check.reasons) }
                        return@launch
                    }

                    val version = check.manifest.versionCode
                    tmp = File(root, ".tmp-${System.currentTimeMillis()}")
                    dest = File(root, version.toString())
                    backup = File(root, ".backup-${System.currentTimeMillis()}")
                    for ((path, data) in entries) {
                        val f = File(tmp, path)
                        f.parentFile?.mkdirs()
                        f.writeBytes(data)
                    }

                    val disk =
                        PackVerifier.verifyFiles(check.manifest) { path ->
                            File(tmp, path).takeIf { it.isFile }?.readBytes()
                        }
                    if (!disk.ok) {
                        withContext(Dispatchers.Main) { importState = ImportState.Failed(disk.failures) }
                        return@launch
                    }

                    root.mkdirs()
                    if (dest.exists() && !dest.renameTo(backup)) {
                        throw IllegalStateException("旧版曲库无法备份，导入已中止")
                    }
                    if (!tmp.renameTo(dest)) {
                        if (backup.exists()) backup.renameTo(dest)
                        throw IllegalStateException("曲库包无法就位，已恢复原状")
                    }
                    backup.deleteRecursively()

                    withContext(Dispatchers.Main) {
                        updateSettings { it.copy(importedVersion = version) }
                        importState = ImportState.Success(version, check.catalog.scores.size)
                        refreshCacheSize()
                        onLibraryNeedsReload?.invoke()
                    }
                } catch (e: Exception) {
                    tmp?.deleteRecursively()
                    val reason = e.message ?: "导入失败"
                    withContext(Dispatchers.Main) { importState = ImportState.Failed(listOf(reason)) }
                }
            }
        }

        private fun checkDiskSpace(
            dir: File,
            requiredBytes: Long,
        ): String? =
            try {
                val stat = StatFs(dir.absolutePath)
                val available = stat.availableBytes
                if (available < requiredBytes + SPACE_MARGIN_BYTES) {
                    val needMb = requiredBytes / (1024 * 1024)
                    val freeMb = available / (1024 * 1024)
                    "存储空间不足：需要约 ${needMb}MB，当前可用 ${freeMb}MB"
                } else {
                    null
                }
            } catch (e: Exception) {
                Timber.e(e, "无法检查磁盘空间，中止导入以免写满磁盘")
                "无法检查磁盘空间，已中止导入：${e.message ?: e.javaClass.simpleName}"
            }

        private companion object {
            const val SPACE_MARGIN_BYTES = 10L * 1024 * 1024
        }
    }
