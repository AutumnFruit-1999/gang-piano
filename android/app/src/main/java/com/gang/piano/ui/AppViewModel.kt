package com.gang.piano.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.data.AudioCache
import com.gang.piano.data.CompositeLibrarySource
import com.gang.piano.data.EmptyLibrarySource
import com.gang.piano.data.ImportedLibrarySource
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.PackManifest
import com.gang.piano.data.LibrarySource
import com.gang.piano.data.MergePlan
import com.gang.piano.data.MergeResult
import com.gang.piano.data.OnlineLibrarySource
import com.gang.piano.data.PackImporter
import com.gang.piano.data.PackMerger
import com.gang.piano.data.PackVerifier
import com.gang.piano.data.UpdateChecker
import com.gang.piano.data.UpdateHttpClient
import com.gang.piano.data.PracticeState
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.ScorePackageMerger
import com.gang.piano.data.SettingsSnapshot
import com.gang.piano.data.SettingsStore
import com.gang.piano.data.UserScoreImporter
import com.gang.piano.data.UserScoreStore
import com.gang.piano.data.ZipReader
import java.io.File
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.FavoriteEntity
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.domain.MusicXmlException
import com.gang.piano.domain.MusicXmlParser
import com.gang.piano.domain.ScoreTimeline
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全应用共享的曲库状态 + 本地记录。
 *
 * 曲库来自 assets 里的包；收藏、练习记录来自 Room。
 * 内存里保留一份快照给 Compose 直接读，写操作立刻落库——切片期数据量很小，
 * 不需要为它引入 Flow 的响应式链路。
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val parser = MusicXmlParser()
    private val settingsStore = SettingsStore(app)
    private val userScoreStore = UserScoreStore(File(app.filesDir, "user-scores-data"))
    private val audioCache = AudioCache(File(app.filesDir, "audio-cache"))

    /** 音轨缓存变化计数，Compose 读它来刷新「已下载」状态。 */
    var audioCacheTick by mutableStateOf(0)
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

    /** 局域网更新状态。失败按"无更新"记录，不阻塞曲库使用。 */
    var updateState by mutableStateOf<UpdateState>(UpdateState.Idle)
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
    private val parseErrors = mutableMapOf<String, String>()

    init {
        loadLocal()
        reload(andCheck = true)
    }

    // ---------------------------------------------------------------- 曲库

    fun reload(andCheck: Boolean = false) {
        loading = true
        error = null
        timelines.clear()
        parseErrors.clear()

        // 确保使用最新的数据源
        val url = settings.updateUrl.trim()
        android.util.Log.i("AppViewModel", "reload: url='$url', isOnline=${url.isNotEmpty()}")
        baseSource = resolveBaseSource(settings)
        source = CompositeLibrarySource(baseSource, userScoreStore)

        viewModelScope.launch {
            try {
                android.util.Log.i("AppViewModel", "reload: 开始加载...")
                val result = withContext(Dispatchers.IO) { source.load() }
                android.util.Log.i("AppViewModel", "reload: 成功, ${result.catalog.scores.size} 首曲目")
                val online = onlineSource
                withContext(Dispatchers.IO) {
                    for (score in result.catalog.scores) {
                        // 在线模式：只解析已缓存的谱面，未缓存的留到用户打开时下载
                        if (online != null && !online.isScoreCached(score.id) && !score.id.startsWith("user-")) {
                            continue
                        }
                        try {
                            timelines[score.id] = parser.parseString(source.scoreXml(score))
                        } catch (e: MusicXmlException) {
                            parseErrors[score.id] = e.message ?: "谱面解析失败"
                        }
                    }
                }
                library = result
                if (andCheck && !isOnlineMode) checkUpdate()
            } catch (e: Exception) {
                android.util.Log.e("AppViewModel", "reload: 失败 - ${e.javaClass.simpleName}: ${e.message}", e)
                error = e.message ?: "曲库加载失败"
                if (andCheck && !isOnlineMode) checkUpdate()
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
            withContext(Dispatchers.IO) {
                val xml = source.scoreXml(score)
                val tl = parser.parseString(xml)
                timelines[score.id] = tl
            }
            true
        } catch (e: Exception) {
            parseErrors[score.id] = e.message ?: "下载/解析失败"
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
    fun audioUriOf(score: ScoreMeta, kind: String): String? {
        val path = score.audioPath(kind) ?: return null
        if (!settings.audioOnDemand) return source.audioUri(score, kind)
        return audioCache.cachedFile(path)?.let { "file://${it.absolutePath}" }
    }

    fun audioCached(score: ScoreMeta, kind: String): Boolean {
        val path = score.audioPath(kind) ?: return false
        return audioCache.has(path)
    }

    /** 从当前曲库包把音轨写入本地缓存，返回是否成功。 */
    fun downloadAudio(score: ScoreMeta, kind: String): Boolean {
        val path = score.audioPath(kind) ?: return false
        val bytes = try {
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

    /** 检查剩余磁盘空间是否够用，不够时返回错误描述。 */
    private fun checkDiskSpace(dir: File, requiredBytes: Long): String? {
        return try {
            val stat = StatFs(dir.absolutePath)
            val available = stat.availableBytes
            if (available < requiredBytes + 10 * 1024 * 1024) {
                val needMb = requiredBytes / (1024 * 1024)
                val freeMb = available / (1024 * 1024)
                "存储空间不足：需要约 ${needMb}MB，当前可用 ${freeMb}MB"
            } else null
        } catch (_: Exception) { null }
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
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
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
                val disk = PackVerifier.verifyFiles(check.manifest) { path ->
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

    /** 重置曲库；在线模式下保留服务器设置。 */
    fun useBuiltinLibrary() {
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
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IllegalStateException("无法读取所选文件")
                val name = ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else "imported.musicxml"
                } ?: "imported.musicxml"

                val result = UserScoreImporter.inspect(name, bytes)
                if (!result.ok || result.score == null) {
                    withContext(Dispatchers.Main) {
                        userImportState = UserImportState.Failed(result.reason ?: "导入失败")
                    }
                    return@launch
                }
                val score = result.score
                userScoreStore.add(score.meta, score.xml)
                withContext(Dispatchers.Main) {
                    userImportState = UserImportState.Success(score.meta.title)
                    reload()
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) {
                    userImportState = UserImportState.Failed(e.message ?: "导入失败")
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

    // ---------------------------------------------------------------- 增量更新

    /**
     * 查 manifest → 下包 → 校验 → 复制当前库到可写目录 → 合并 → 原子换名。
     * 任何失败都只记到 updateState，不让用户卡在错误页。
     *
     * [manual] 表示用户点了「检查更新」：没填地址也要给反馈，不能静默返回。
     */
    fun checkUpdate(manual: Boolean = false) {
        // 在线模式下直接刷新曲库，不走旧的曲库包更新流程
        if (isOnlineMode) {
            if (manual) {
                refreshOnlineLibrary()
                updateState = UpdateState.NoUpdate("在线模式已刷新曲库")
            }
            return
        }
        val url = settings.updateUrl.trim()
        if (url.isEmpty()) {
            if (manual) {
                updateState = UpdateState.NoUpdate("还没填曲库更新地址，先在设置里填一下")
            }
            return
        }
        val now = updateState
        if (now is UpdateState.Checking || now is UpdateState.Downloading) return

        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            var tmp: File? = null
            try {
                withContext(Dispatchers.Main) { updateState = UpdateState.Checking }
                val manifestText = UpdateHttpClient.getText(UpdateHttpClient.manifestUrl(url))
                val lib = library
                // 本地曲库读不出来时也要能更新：用设置里记录的版本兜底，靠全量包整库修复
                val version = lib?.manifest?.versionCode ?: settings.importedVersion
                val libraryId = lib?.manifest?.libraryId ?: ""
                val check = UpdateChecker.check(manifestText, version, libraryId)
                if (!check.hasUpdate || check.info == null) {
                    withContext(Dispatchers.Main) {
                        updateState = UpdateState.NoUpdate(
                            check.reason ?: "已是最新版本（v$version）"
                        )
                    }
                    return@launch
                }
                val info = check.info

                val singleTargets = info.changedScores.mapNotNull { id ->
                    info.scorePackages[id]?.let { id to it }
                }
                // 本地库不可用时没有可合并的基底，只能整库替换
                val useSingleScore = lib != null && UpdateChecker.preferSingleScore(info)

                val entries: Map<String, ByteArray>
                if (useSingleScore) {
                    // 按曲目逐个下载，最后合成一个累积 patch 再统一合并。
                    val combined = linkedMapOf<String, ByteArray>()
                    val packTexts = mutableListOf<String>()
                    for ((index, target) in singleTargets.withIndex()) {
                        val pkg = target.second
                        val bytes = UpdateHttpClient.getBytesResumable(
                            UpdateHttpClient.scorePackageUrl(url, pkg.packageName)
                        ) { progress ->
                            val overall = ((index * 100f + progress) / singleTargets.size)
                                .toInt().coerceIn(0, 100)
                            viewModelScope.launch(Dispatchers.Main) {
                                updateState = UpdateState.Downloading(overall)
                            }
                        }
                        val download = UpdateChecker.verifyBytes(bytes, pkg.sha256, pkg.size)
                        if (!download.ok) {
                            withContext(Dispatchers.Main) {
                                updateState = UpdateState.NoUpdate(download.reason)
                            }
                            return@launch
                        }
                        val single = ZipReader.readAll(bytes)
                        val packJson = single["pack.json"]?.toString(Charsets.UTF_8)
                        if (packJson == null) {
                            withContext(Dispatchers.Main) {
                                updateState = UpdateState.NoUpdate("单曲包缺少 pack.json")
                            }
                            return@launch
                        }
                        packTexts.add(packJson)
                        for ((path, data) in single) {
                            if (path != "pack.json") combined[path] = data
                        }
                    }
                    combined["pack.json"] = ScorePackageMerger.merge(
                        packTexts,
                        info.libraryId,
                        info.latestVersionCode,
                        info.latestVersionName,
                        version,
                        info.notes
                    ).toByteArray(Charsets.UTF_8)
                    entries = combined
                } else {
                    val bytes = UpdateHttpClient.getBytesResumable(
                        UpdateHttpClient.packageUrl(url, info.packageName)
                    ) { progress ->
                        viewModelScope.launch(Dispatchers.Main) {
                            updateState = UpdateState.Downloading(progress)
                        }
                    }
                    val download = UpdateChecker.verifyDownload(bytes, info)
                    if (!download.ok) {
                        withContext(Dispatchers.Main) {
                            updateState = UpdateState.NoUpdate(download.reason)
                        }
                        return@launch
                    }
                    entries = ZipReader.readAll(bytes)
                }
                val pack = PackImporter.check(entries, currentVersion = version)
                if (!pack.ok || pack.manifest == null) {
                    withContext(Dispatchers.Main) {
                        updateState = UpdateState.NoUpdate(pack.reasons.joinToString("；"))
                    }
                    return@launch
                }
                if (pack.manifest.type != "patch" && pack.manifest.type != "full") {
                    withContext(Dispatchers.Main) { updateState = UpdateState.NoUpdate("更新包类型不支持") }
                    return@launch
                }
                val merged = if (pack.manifest.type == "full") {
                    // 全量包直接整库替换，用来修复历史不一致或强制重新同步
                    val stale = lib?.manifest?.files?.map { it.path }?.filter { it !in entries }.orEmpty()
                    MergeResult(
                        ok = true,
                        reasons = emptyList(),
                        plan = MergePlan(
                            filesToWrite = entries,
                            pathsToDelete = stale,
                            versionCode = pack.manifest.versionCode,
                            scoreCount = pack.catalog?.scores?.size ?: 0
                        )
                    )
                } else {
                    if (lib == null) {
                        withContext(Dispatchers.Main) {
                            updateState = UpdateState.NoUpdate("本地曲库不可用，需要后台发一个全量包才能修复")
                        }
                        return@launch
                    }
                    PackMerger.plan(lib.manifest, lib.catalog, pack.manifest, entries, version)
                }
                if (!merged.ok || merged.plan == null) {
                    withContext(Dispatchers.Main) {
                        updateState = UpdateState.NoUpdate(merged.reasons.joinToString("；"))
                    }
                    return@launch
                }
                val plan = merged.plan

                // 写入前检查磁盘空间（需求 9）
                val root = File(ctx.filesDir, "library")
                root.mkdirs()
                val totalBytes = plan.filesToWrite.values.sumOf { it.size.toLong() }
                val spaceError = checkDiskSpace(root, totalBytes * 2)
                if (spaceError != null) {
                    withContext(Dispatchers.Main) { updateState = UpdateState.NoUpdate(spaceError) }
                    return@launch
                }

                // 内置库在 assets 里不可写，先把当前完整库复制到本地临时目录再合并
                tmp = File(root, ".tmp-${System.currentTimeMillis()}")
                for (f in lib?.manifest?.files.orEmpty()) {
                    val out = File(tmp, f.path)
                    out.parentFile?.mkdirs()
                    out.writeBytes(source.fileBytes(f.path))
                }
                for (path in plan.pathsToDelete) File(tmp, path).delete()
                for ((path, data) in plan.filesToWrite) {
                    val out = File(tmp, path)
                    out.parentFile?.mkdirs()
                    out.writeBytes(data)
                }

                val newManifest = PackManifest.fromJson(String(plan.filesToWrite["pack.json"]!!))
                val manifestPaths = newManifest.files.map { it.path }.toSet()
                val missing = pack.catalog?.scores
                    ?.map { it.scorePath }
                    ?.filter { it !in manifestPaths }
                    .orEmpty()
                if (missing.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        updateState = UpdateState.NoUpdate(
                            "更新包的 catalog 引用了缺失文件：${missing.take(3).joinToString("、")}"
                        )
                    }
                    return@launch
                }
                val verified = PackVerifier.verifyFiles(newManifest) { path ->
                    File(tmp, path).takeIf { it.isFile }?.readBytes()
                }
                if (!verified.ok) {
                    withContext(Dispatchers.Main) {
                        updateState = UpdateState.NoUpdate(verified.failures.joinToString("；"))
                    }
                    return@launch
                }

                root.mkdirs()
                val dest = File(root, plan.versionCode.toString())
                val backup = File(root, ".backup-${System.currentTimeMillis()}")
                if (dest.exists() && !dest.renameTo(backup)) {
                    throw IllegalStateException("旧版曲库无法备份，更新已中止")
                }
                if (!tmp.renameTo(dest)) {
                    if (backup.exists()) backup.renameTo(dest)
                    throw IllegalStateException("新曲库无法就位，已恢复原状")
                }
                backup.deleteRecursively()

                val next = settings.copy(importedVersion = plan.versionCode)
                settingsStore.save(next)
                withContext(Dispatchers.Main) {
                    settings = next
                    baseSource = ImportedLibrarySource(dest)
                    source = CompositeLibrarySource(baseSource, userScoreStore)
                    updateState = UpdateState.Updated(
                        plan.versionCode, info.latestVersionName, plan.scoreCount, info.notes
                    )
                    reload()
                }
            } catch (e: Exception) {
                tmp?.deleteRecursively()
                withContext(Dispatchers.Main) {
                    updateState = UpdateState.NoUpdate("检查更新失败：${e.message ?: "网络不可达"}（不影响离线使用）")
                }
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

        // 服务器 URL 变化时，防抖 1 秒后重新加载曲库
        if (prev.updateUrl.trim() != next.updateUrl.trim()) {
            urlReloadJob?.cancel()
            urlReloadJob = viewModelScope.launch {
                delay(1000) // 等待用户停止输入
                baseSource = resolveBaseSource(next)
                source = CompositeLibrarySource(baseSource, userScoreStore)
                reload()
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
                val conn = java.net.URL(testUrl).openConnection() as java.net.HttpURLConnection
                conn.connectTimeout = 5000
                conn.readTimeout = 10000
                conn.requestMethod = "GET"
                try {
                    val code = conn.responseCode
                    val body = if (code in 200..299) {
                        conn.inputStream.use { it.bufferedReader().readText() }
                    } else {
                        conn.errorStream?.bufferedReader()?.readText() ?: ""
                    }
                    val elapsed = System.currentTimeMillis() - begin
                    if (code in 200..299) {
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
                } finally {
                    conn.disconnect()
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

    private fun persist(id: String, state: PracticeState) {
        practiceStates[id] = state
        viewModelScope.launch(Dispatchers.IO) { practiceDao.upsert(state.toEntity(id)) }
    }

    /** 退出跟练页时调用：内容和"最近练习时间"一起落库。 */
    fun savePracticeState(id: String, state: PracticeState) {
        persist(id, state.copy(updatedAt = System.currentTimeMillis()))
    }

    /** 练过的曲目，按最近一次练习倒序。列表页"最近练习"和排序都用它。 */
    fun recentScoreIds(): List<String> = practiceStates.entries
        .filter { it.value.hasPracticed }
        .sortedByDescending { it.value.updatedAt }
        .map { it.key }

    fun practicedCount(): Int = practiceStates.count { it.value.hasPracticed }

    // ---------------------------------------------------------------- 练习预设

    fun presetOf(scoreId: String): PracticePreset {
        val state = practiceStateOf(scoreId)
        return PracticePreset(
            audioSourceKey = state.audioSourceKey,
            handKey = state.handKey,
            speed = state.speed
        )
    }

    /** 详情页改预设只存设置，不动"最近练习时间"。 */
    fun savePreset(scoreId: String, preset: PracticePreset) {
        persist(
            scoreId,
            practiceStateOf(scoreId).copy(
                audioSourceKey = preset.audioSourceKey,
                handKey = preset.handKey,
                speed = preset.speed
            )
        )
    }

    /**
     * 五线谱页的"指法/踏板"开关。两者共用同一份练习状态，
     * 这样在一页关掉踏板，另一页进来也还是关着的。
     */
    fun saveViewPrefs(scoreId: String, fingering: Boolean, pedal: Boolean) {
        persist(
            scoreId,
            practiceStateOf(scoreId).copy(
                fingering = fingering,
                pedal = pedal,
                updatedAt = System.currentTimeMillis()
            )
        )
    }
}

/** 用户曲谱导入状态。 */
sealed interface UserImportState {
    data object Idle : UserImportState
    data object Running : UserImportState
    data class Success(val title: String) : UserImportState
    data class Failed(val reason: String) : UserImportState
}

/** 局域网更新状态。失败按"无更新"记录，不阻塞曲库使用。 */
sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data class Downloading(val progress: Int) : UpdateState
    data class Updated(
        val version: Int,
        val versionName: String,
        val scoreCount: Int,
        val note: String
    ) : UpdateState
    data class NoUpdate(val reason: String? = null) : UpdateState
}

/** 手动导入的状态，设置页据此显示进度或错误原因。 */
sealed interface ImportState {
    data object Idle : ImportState
    data object Running : ImportState
    data class Success(val version: Int, val scoreCount: Int) : ImportState
    data class Failed(val reasons: List<String>) : ImportState
}

/** 曲目详情页选好的练习参数，进跟练页时作为初始值。 */
data class PracticePreset(
    val audioSourceKey: String = "demo",
    val handKey: String = "both",
    val speed: Float = 0.9f
)
