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
import com.gang.piano.data.ImportedLibrarySource
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.LibrarySource
import com.gang.piano.data.PackImporter
import com.gang.piano.data.PackReader
import com.gang.piano.data.PackVerifier
import com.gang.piano.data.PracticeState
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.SettingsSnapshot
import com.gang.piano.data.SettingsStore
import com.gang.piano.data.ZipReader
import java.io.File
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.FavoriteEntity
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.domain.MusicXmlException
import com.gang.piano.domain.MusicXmlParser
import com.gang.piano.domain.ScoreTimeline
import kotlinx.coroutines.Dispatchers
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

    private val builtinReader = PackReader(app.assets)
    private val parser = MusicXmlParser()
    private val settingsStore = SettingsStore(app)

    /** 设置页的单值偏好，Compose 直接读这份快照。 */
    var settings by mutableStateOf(settingsStore.load())
        private set

    /** 当前生效的曲库来源；导入成功后换成 ImportedLibrarySource。 */
    private var source: LibrarySource = settings.importedVersion
        .takeIf { it > 0 }
        ?.let { File(app.filesDir, "imported/$it").takeIf { d -> d.isDirectory } }
        ?.let { ImportedLibrarySource(it) }
        ?: builtinReader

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
    private val parseErrors = mutableMapOf<String, String>()

    init {
        loadLocal()
        reload()
    }

    // ---------------------------------------------------------------- 曲库

    fun reload() {
        loading = true
        error = null
        timelines.clear()
        parseErrors.clear()
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { source.load() }
                // 打包时就把谱面解析掉，进页面前不用等
                withContext(Dispatchers.IO) {
                    for (score in result.catalog.scores) {
                        try {
                            timelines[score.id] = parser.parseString(source.scoreXml(score))
                        } catch (e: MusicXmlException) {
                            parseErrors[score.id] = e.message ?: "谱面解析失败"
                        }
                    }
                }
                library = result
            } catch (e: Exception) {
                error = e.message ?: "曲库加载失败"
            } finally {
                loading = false
            }
        }
    }

    fun timelineOf(id: String): ScoreTimeline? = timelines[id]

    fun parseErrorOf(id: String): String? = parseErrors[id]

    fun scoreXmlOf(score: ScoreMeta): String = source.scoreXml(score)

    fun audioUriOf(score: ScoreMeta, kind: String): String? = source.audioUri(score, kind)

    fun coverUriOf(score: ScoreMeta): String? = source.coverUri(score)

    /** 设置页展示当前曲库来自内置包还是用户导入。 */
    val sourceLabel: String get() = source.label

    // ---------------------------------------------------------------- 曲库导入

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
                    source = ImportedLibrarySource(dest)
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

    /** 切回内置包；已导入的包留在磁盘上，之后还能再切回来。 */
    fun useBuiltinLibrary() {
        val next = settings.copy(importedVersion = 0)
        settingsStore.save(next)
        settings = next
        source = builtinReader
        reload()
    }

    // ---------------------------------------------------------------- 设置

    fun updateSettings(block: (SettingsSnapshot) -> SettingsSnapshot) {
        val next = block(settings)
        settings = next
        viewModelScope.launch(Dispatchers.IO) { settingsStore.save(next) }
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
