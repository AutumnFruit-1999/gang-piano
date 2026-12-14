package com.gang.piano.ui

import android.app.Application
import android.net.Uri
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.R
import com.gang.piano.data.AudioCache
import com.gang.piano.data.CompositeLibrarySource
import com.gang.piano.data.EmptyLibrarySource
import com.gang.piano.data.ImportedLibrarySource
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.LibrarySource
import com.gang.piano.data.OnlineLibrarySource
import com.gang.piano.data.PackImporter
import com.gang.piano.data.PackVerifier
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.SettingsSnapshot
import com.gang.piano.data.SettingsStore
import com.gang.piano.data.UserScoreImporter
import com.gang.piano.data.UserScoreStore
import com.gang.piano.data.ZipReader
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.FavoriteEntity
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.data.remote.SharedOkHttp
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.musicxml.MusicXmlParser
import com.gang.piano.ui.playback.SoundFontInfo
import com.gang.piano.ui.playback.SoundFontSynth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import timber.log.Timber
import java.io.File
import java.io.IOException

/**
 * 全应用共享的曲库状态 + 本地记录。
 *
 * 曲目从在线服务器获取，按需下载到本地缓存；收藏、练习记录来自 Room。
 * 内存里保留一份快照给 Compose 直接读，写操作立刻落库——切片期数据量很小，
 * 不需要为它引入 Flow 的响应式链路。
 */
class AppViewModel(
    app: Application,
) : AndroidViewModel(app) {
    private val parser = MusicXmlParser()
    private val settingsStore = SettingsStore(app)
    private val userScoreStore = UserScoreStore(File(app.filesDir, "user-scores-data"))
    private val audioCache = AudioCache(File(app.filesDir, "audio-cache"))

    /** 音轨缓存变化计数，Compose 读它来刷新「已下载」状态。 */
    var audioCacheTick by mutableStateOf(0)
        private set

    /** SF2 钢琴音色合成器（全局共享加载状态）。 */
    val soundFontSynth = SoundFontSynth(app)

    /** SF2 加载状态。 */
    var sf2Status by mutableStateOf("未加载")
        private set

    /** 服务器上可用的音色列表。 */
    var availableSoundFonts by mutableStateOf<List<SoundFontInfo>>(emptyList())
        private set

    /** 正在下载的音色文件名，null 表示未在下载。 */
    var sf2DownloadingFile by mutableStateOf<String?>(null)
        private set

    /** SF2 下载/切换错误信息。 */
    var sf2Error by mutableStateOf<String?>(null)
        private set

    /** 设置页的单值偏好，Compose 直接读这份快照。 */
    var settings by mutableStateOf(settingsStore.load())
        private set

    /** 在线曲库数据源。 */
    var onlineSource: OnlineLibrarySource? = null
        private set

    /** 是否已配置服务器地址。 */
    val isOnlineMode: Boolean get() = onlineSource != null

    /** 是否需要配置服务器地址（未配置时提示用户去设置页）。 */
    val needsServerConfig: Boolean get() = settings.updateUrl.trim().isEmpty()

    /** 当前生效的曲库来源。纯在线模式，所有曲目从服务器获取。 */
    private var baseSource: LibrarySource = resolveBaseSource(settings)

    private fun resolveBaseSource(s: SettingsSnapshot): LibrarySource {
        val ctx = getApplication<Application>()
        val url = s.updateUrl.trim()
        if (url.isNotEmpty()) {
            val online = OnlineLibrarySource(url, File(ctx.filesDir, "online-library"))
            onlineSource = online
            return online
        }
        onlineSource = null
        // 未配置服务器时返回空数据源
        return EmptyLibrarySource
    }

    /** 用户曲谱叠加在当前包来源之上。 */
    private var source: LibrarySource = CompositeLibrarySource(baseSource, userScoreStore)

    /** 用户导入曲谱的状态，列表页直接读。 */
    var userImportState by mutableStateOf<UserImportState>(UserImportState.Idle)
        private set

    /** 手动导入的进度与结果，设置页直接读。 */
    var importState by mutableStateOf<ImportState>(ImportState.Idle)
        private set

    private val favoriteDao = AppDatabase.get(app).favorites()
    private val practiceDao = AppDatabase.get(app).practiceStates()

    var library by mutableStateOf<LibraryLoadResult?>(null)
        private set

    var loading by mutableStateOf(true)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** 本地记录是否已从库里读完，列表页据此决定要不要显示"最近练习"数量。 */
    var localLoaded by mutableStateOf(false)
        private set

    val favorites = mutableStateListOf<String>()

    /** 曲目 id → 练习记录。读的时候用 practiceStateOf()，缺省给默认值。 */
    private val practiceStates = mutableStateMapOf<String, PracticeState>()

    private val timelines = mutableMapOf<String, ScoreTimeline>()

    /** 谱面解析失败的原因，已经翻译成用户看得懂的话。 */
    private val parseErrors = mutableMapOf<String, String>()

    private val app: Application get() = getApplication()

    init {
        loadLocal()
        reload()
        preloadSoundFont()
    }

    /** 后台预加载 SF2 钢琴音色。 */
    private fun preloadSoundFont() {
        viewModelScope.launch {
            val url = settings.updateUrl.trim().ifEmpty { null }
            sf2Status = "加载中..."
            val sf2File = settings.sf2Filename.ifEmpty { "piano.sf2" }
            val ok = soundFontSynth.loadSoundFont(url, sf2File)
            sf2Status = if (ok) "已加载" else "未加载（使用合成音色）"
            Timber.i("SF2 preload: ok=$ok status=$sf2Status file=$sf2File")
            // 同时获取可用音色列表
            if (url != null) {
                availableSoundFonts = soundFontSynth.fetchAvailableSoundFonts(url)
            }
        }
    }

    /** 切换到指定音色。失败时自动回退到之前的音色。 */
    fun switchSoundFont(filename: String) {
        if (sf2DownloadingFile != null) return
        sf2DownloadingFile = filename
        sf2Error = null
        viewModelScope.launch {
            val url = settings.updateUrl.trim()
            val previousFile = soundFontSynth.currentSf2
            val wasLoaded = soundFontSynth.sf2Loaded
            Timber.i(
                "switchSoundFont: $filename url='$url' previous=$previousFile wasLoaded=$wasLoaded",
            )

            val ok = soundFontSynth.loadSoundFont(url.ifEmpty { null }, filename)
            sf2DownloadingFile = null

            if (ok) {
                sf2Status = "已加载"
                sf2Error = null
                val next = settings.copy(sf2Filename = filename)
                settings = next
                withContext(Dispatchers.IO) { settingsStore.save(next) }
                Timber.i("switchSoundFont: success, file=$filename")
            } else {
                val failReason = soundFontSynth.loadStatus
                Timber.e(
                    "switchSoundFont: failed ($failReason), trying to restore $previousFile",
                )
                // 切换失败：尝试回退到之前的音色
                if (wasLoaded && previousFile != filename) {
                    val restored = soundFontSynth.loadSoundFont(url.ifEmpty { null }, previousFile)
                    if (restored) {
                        sf2Status = "已加载"
                        sf2Error = "切换到 $filename 失败（已恢复原音色）：$failReason"
                        Timber.i("switchSoundFont: restored $previousFile")
                    } else {
                        sf2Status = "未加载（使用合成音色）"
                        sf2Error = "切换失败且无法恢复：$failReason"
                        Timber.e("switchSoundFont: restore also failed!")
                    }
                } else {
                    sf2Status = "切换失败"
                    sf2Error = "加载失败：$failReason"
                }
            }
        }
    }

    /** 刷新可用音色列表。 */
    fun refreshSoundFontList() {
        val url = settings.updateUrl.trim()
        if (url.isEmpty()) return
        viewModelScope.launch {
            availableSoundFonts = soundFontSynth.fetchAvailableSoundFonts(url)
        }
    }

    // ---------------------------------------------------------------- 曲库

    fun reload() {
        loading = true
        error = null
        timelines.clear()
        parseErrors.clear()

        // 确保使用最新的数据源
        val url = settings.updateUrl.trim()
        Timber.i("reload: url='$url', isOnline=${url.isNotEmpty()}")
        baseSource = resolveBaseSource(settings)
        source = CompositeLibrarySource(baseSource, userScoreStore)

        viewModelScope.launch {
            try {
                Timber.i("reload: 开始加载...")
                val result = withContext(Dispatchers.IO) { source.load() }
                Timber.i("reload: 成功, ${result.catalog.scores.size} 首曲目")
                val online = onlineSource
                withContext(Dispatchers.IO) {
                    for (score in result.catalog.scores) {
                        // 在线模式：只解析已缓存的谱面，未缓存的留到用户打开时下载
                        if (online != null && !online.isScoreCached(score.id) && !score.id.startsWith("user-")) {
                            continue
                        }
                        when (val parsed = parser.parseString(source.scoreXml(score))) {
                            is Outcome.Success -> timelines[score.id] = parsed.value
                            is Outcome.Failure -> parseErrors[score.id] = parsed.error.toUserMessage(app)
                        }
                    }
                }
                library = result
            } catch (e: Exception) {
                Timber.e(e, "reload: 失败 - ${e.javaClass.simpleName}: ${e.message}")
                // 不把异常原文当文案（可能是技术细节或中文长串）；提交 4 ViewModel 化后
                // 这里改为 Outcome.Failure(AppError) → AppErrorMessages.toUserMessage()。
                error = app.getString(R.string.error_network)
            } finally {
                loading = false
            }
        }
    }

    /** 按需加载单曲谱面（在线模式用）。返回 true 表示解析成功。 */
    var scoreDownloading by mutableStateOf<String?>(null)
        private set

    suspend fun ensureTimeline(score: ScoreMeta): Boolean {
        if (timelines.containsKey(score.id)) return true
        if (parseErrors.containsKey(score.id)) return false
        scoreDownloading = score.id
        return try {
            val xml = withContext(Dispatchers.IO) { source.scoreXml(score) }
            when (val parsed = parser.parseString(xml)) {
                is Outcome.Success -> {
                    timelines[score.id] = parsed.value
                    true
                }

                is Outcome.Failure -> {
                    parseErrors[score.id] = parsed.error.toUserMessage(app)
                    false
                }
            }
        } catch (e: IOException) {
            // 谱面还没下载到本地，source 抛的是网络层异常
            Timber.e(e, "ensureTimeline: 下载失败 ${score.id}")
            parseErrors[score.id] = app.getString(R.string.error_network)
            false
        } finally {
            scoreDownloading = null
        }
    }

    /** 检查曲目谱面是否已缓存（在线模式用）。 */
    fun isScoreCached(scoreId: String): Boolean {
        if (!isOnlineMode) return true
        return onlineSource?.isScoreCached(scoreId) ?: true
    }

    fun timelineOf(id: String): ScoreTimeline? = timelines[id]

    fun parseErrorOf(id: String): String? = parseErrors[id]

    fun scoreXmlOf(score: ScoreMeta): String = source.scoreXml(score)

    /**
     * 按需下载开启时，只有已经缓存到本地的音轨才返回 URI；
     * 没缓存的返回 null，由 UI 给出「下载音频」按钮。
     */
    fun audioUriOf(
        score: ScoreMeta,
        kind: String,
    ): String? {
        val path = score.audioPath(kind) ?: return null
        if (!settings.audioOnDemand) return source.audioUri(score, kind)
        return audioCache.cachedFile(path)?.let { "file://${it.absolutePath}" }
    }

    fun audioCached(
        score: ScoreMeta,
        kind: String,
    ): Boolean {
        val path = score.audioPath(kind) ?: return false
        return audioCache.has(path)
    }

    /** 从当前曲库包把音轨写入本地缓存，返回是否成功。 */
    fun downloadAudio(
        score: ScoreMeta,
        kind: String,
    ): Boolean {
        val path = score.audioPath(kind) ?: return false
        val bytes =
            try {
                source.fileBytes(path)
            } catch (e: Exception) {
                return false
            }
        val ok = audioCache.save(path, bytes)
        if (ok) audioCacheTick++
        return ok
    }

    fun coverUriOf(score: ScoreMeta): String? = source.coverUri(score)

    /** 设置页展示当前曲库来自内置包还是用户导入。 */
    val sourceLabel: String get() = source.label

    // ---------------------------------------------------------------- 曲库导入

    /**
     * 检查剩余磁盘空间。返回 null 表示足够；否则返回错误描述，导入必须中止。
     * StatFs 失败不能当"空间够"——那会继续写盘直到写满，是最危险的一处静默兜底。
     */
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

    /**
     * SAF 选中的 zip → 校验 → 写临时目录 → 原子换名 → 切来源。
     * 任何一步失败都保留原来源，错误原因逐条反馈给设置页。
     */
    fun importPack(uri: Uri) {
        importState = ImportState.Running
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            val root = File(ctx.filesDir, "imported")
            var tmp: File? = null
            var dest: File? = null
            var backup: File? = null
            try {
                val bytes =
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("无法读取所选文件")

                // 写入前检查磁盘空间（需求 9）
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

                // 落盘后再校验一次，避免写坏或漏写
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

                val next = settings.copy(importedVersion = version)
                settingsStore.save(next)
                withContext(Dispatchers.Main) {
                    settings = next
                    baseSource = ImportedLibrarySource(dest)
                    source = CompositeLibrarySource(baseSource, userScoreStore)
                    importState = ImportState.Success(version, check.catalog.scores.size)
                    reload()
                }
            } catch (e: Exception) {
                tmp?.deleteRecursively()
                val reason = e.message ?: "导入失败"
                withContext(Dispatchers.Main) { importState = ImportState.Failed(listOf(reason)) }
            }
        }
    }

    /** 重置导入的曲库包，恢复使用在线数据源。 */
    fun resetToOnlineSource() {
        val next = settings.copy(importedVersion = 0)
        settingsStore.save(next)
        settings = next
        baseSource = resolveBaseSource(next)
        source = CompositeLibrarySource(baseSource, userScoreStore)
        reload()
    }

    // ---------------------------------------------------------------- 用户曲谱导入

    fun importUserScore(uri: Uri) {
        userImportState = UserImportState.Running
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            try {
                val bytes =
                    ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: throw IllegalStateException("无法读取所选文件")
                val name =
                    ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                        val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else "imported.musicxml"
                    } ?: "imported.musicxml"

                val result = UserScoreImporter.inspect(name, bytes)
                if (!result.ok || result.score == null) {
                    withContext(Dispatchers.Main) {
                        val reason = result.reason
                        userImportState =
                            UserImportState.Failed(
                                reason?.toUserMessage(ctx) ?: ctx.getString(R.string.import_failed),
                            )
                    }
                    return@launch
                }
                val score = result.score
                userScoreStore.add(score.meta, score.xml)
                withContext(Dispatchers.Main) {
                    userImportState = UserImportState.Success(score.meta.title, result.droppedNotes)
                    reload()
                }
            } catch (e: Exception) {
                Timber.e(e, "导入失败")
                withContext(Dispatchers.Main) {
                    userImportState = UserImportState.Failed(ctx.getString(R.string.import_failed))
                }
            }
        }
    }

    fun removeUserScore(id: String) {
        viewModelScope.launch(Dispatchers.IO) {
            userScoreStore.remove(id)
            // 曲目没了，收藏和练习记录也要跟着走，否则库里留着一堆打不开的脏 id，
            // 侧栏计数和列表会对不上（"收藏 1、点进去 0 首"）
            favoriteDao.remove(id)
            practiceDao.remove(id)
            withContext(Dispatchers.Main) {
                favorites.remove(id)
                practiceStates.remove(id)
                reload()
            }
        }
    }

    // ---------------------------------------------------------------- 设置

    private var urlReloadJob: Job? = null

    fun updateSettings(block: (SettingsSnapshot) -> SettingsSnapshot) {
        val prev = settings
        val next = block(prev)
        settings = next
        viewModelScope.launch(Dispatchers.IO) { settingsStore.save(next) }

        // 服务器 URL 变化时，防抖 1 秒后重新加载曲库 + SF2
        if (prev.updateUrl.trim() != next.updateUrl.trim()) {
            urlReloadJob?.cancel()
            urlReloadJob =
                viewModelScope.launch {
                    delay(1000)
                    baseSource = resolveBaseSource(next)
                    source = CompositeLibrarySource(baseSource, userScoreStore)
                    reload()
                    // URL 变了且 SF2 还没加载，尝试从新 URL 下载
                    if (!soundFontSynth.sf2Loaded) {
                        preloadSoundFont()
                    }
                }
        }
    }

    /** 手动触发刷新在线曲库。 */
    fun refreshOnlineLibrary() {
        reload()
    }

    /** 连接测试结果。 */
    var connectionTestResult by mutableStateOf<String?>(null)
        private set

    /** 测试服务器连接，在设置页直接显示结果。 */
    fun testConnection() {
        val url = settings.updateUrl.trim()
        if (url.isEmpty()) {
            connectionTestResult = "❌ 请先填写服务器地址"
            return
        }
        connectionTestResult = "⏳ 正在测试连接..."
        viewModelScope.launch(Dispatchers.IO) {
            val testUrl = "$url/app/catalog"
            try {
                val begin = System.currentTimeMillis()
                val request =
                    Request
                        .Builder()
                        .url(testUrl)
                        .get()
                        .build()
                SharedOkHttp.client.newCall(request).execute().use { response ->
                    val code = response.code
                    val body = response.body.string()
                    val elapsed = System.currentTimeMillis() - begin
                    if (code in SharedOkHttp.HTTP_OK..SharedOkHttp.HTTP_LAST_SUCCESS) {
                        val json = org.json.JSONObject(body)
                        val count = json.getJSONArray("scores").length()
                        withContext(Dispatchers.Main) {
                            connectionTestResult = "✅ 连接成功！（${elapsed}ms）\n服务器返回 $count 首曲目\nURL: $testUrl\nHTTP $code"
                        }
                    } else {
                        withContext(Dispatchers.Main) {
                            connectionTestResult = "❌ 服务器返回错误\nHTTP $code\nURL: $testUrl\n响应: ${body.take(200)}"
                        }
                    }
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    connectionTestResult = "❌ 连接失败\n${e.javaClass.simpleName}: ${e.message}\nURL: $testUrl"
                }
            }
        }
    }

    fun scoreById(id: String): ScoreMeta? = library?.catalog?.scores?.firstOrNull { it.id == id }

    // ---------------------------------------------------------------- 本地记录

    private fun loadLocal() {
        viewModelScope.launch {
            val favs = withContext(Dispatchers.IO) { favoriteDao.all() }
            val states = withContext(Dispatchers.IO) { practiceDao.all() }
            favorites.clear()
            favorites.addAll(favs)
            for (entity in states) {
                practiceStates[entity.scoreId] = entity.toModel()
            }
            localLoaded = true
        }
    }

    fun isFavorite(id: String) = favorites.contains(id)

    fun toggleFavorite(id: String) {
        val adding = !favorites.contains(id)
        if (adding) favorites.add(id) else favorites.remove(id)
        viewModelScope.launch(Dispatchers.IO) {
            if (adding) {
                favoriteDao.add(FavoriteEntity(id, System.currentTimeMillis()))
            } else {
                favoriteDao.remove(id)
            }
        }
    }

    fun practiceStateOf(id: String): PracticeState = practiceStates[id] ?: PracticeState()

    private fun persist(
        id: String,
        state: PracticeState,
    ) {
        practiceStates[id] = state
        viewModelScope.launch(Dispatchers.IO) { practiceDao.upsert(state.toEntity(id)) }
    }

    /** 退出跟练页时调用：内容和"最近练习时间"一起落库。 */
    fun savePracticeState(
        id: String,
        state: PracticeState,
    ) {
        persist(id, state.copy(updatedAt = System.currentTimeMillis()))
    }

    /** 练过的曲目，按最近一次练习倒序。列表页"最近练习"和排序都用它。 */
    fun recentScoreIds(): List<String> =
        practiceStates.entries
            .filter { it.value.hasPracticed }
            .sortedByDescending { it.value.updatedAt }
            .map { it.key }

    fun practicedCount(): Int = practiceStates.count { it.value.hasPracticed }

    // ---------------------------------------------------------------- 练习预设

    fun presetOf(scoreId: String): PracticePreset {
        val state = practiceStateOf(scoreId)
        return PracticePreset(
            audioSource = state.audioSource,
            handMode = state.handMode,
            speed = state.speed,
        )
    }

    /** 详情页改预设只存设置，不动"最近练习时间"。 */
    fun savePreset(
        scoreId: String,
        preset: PracticePreset,
    ) {
        persist(
            scoreId,
            practiceStateOf(scoreId).copy(
                audioSource = preset.audioSource,
                handMode = preset.handMode,
                speed = preset.speed,
            ),
        )
    }

    /**
     * 五线谱页的"指法/踏板"开关。两者共用同一份练习状态，
     * 这样在一页关掉踏板，另一页进来也还是关着的。
     */
    fun saveViewPrefs(
        scoreId: String,
        fingering: Boolean,
        pedal: Boolean,
    ) {
        persist(
            scoreId,
            practiceStateOf(scoreId).copy(
                fingering = fingering,
                pedal = pedal,
                updatedAt = System.currentTimeMillis(),
            ),
        )
    }
}

/** 用户曲谱导入状态。 */
sealed interface UserImportState {
    data object Idle : UserImportState

    data object Running : UserImportState

    data class Success(
        val title: String,
        /** MIDI 转谱时舍弃的重叠音符数，0 表示谱面完整。 */
        val droppedNotes: Int = 0,
    ) : UserImportState

    data class Failed(
        val reason: String,
    ) : UserImportState
}

/** 手动导入的状态，设置页据此显示进度或错误原因。 */
sealed interface ImportState {
    data object Idle : ImportState

    data object Running : ImportState

    data class Success(
        val version: Int,
        val scoreCount: Int,
    ) : ImportState

    data class Failed(
        val reasons: List<String>,
    ) : ImportState
}

/** 曲目详情页选好的练习参数，进跟练页时作为初始值。 */
data class PracticePreset(
    val audioSource: AudioSource = AudioSource.DEMO,
    val handMode: HandMode = HandMode.BOTH,
    val speed: Float = 0.9f,
)
