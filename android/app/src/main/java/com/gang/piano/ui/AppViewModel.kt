package com.gang.piano.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.PackReader
import com.gang.piano.data.PracticeState
import com.gang.piano.data.ScoreMeta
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

    private val reader = PackReader(app.assets)
    private val parser = MusicXmlParser()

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
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { reader.load() }
                // 打包时就把谱面解析掉，进页面前不用等
                withContext(Dispatchers.IO) {
                    for (score in result.catalog.scores) {
                        try {
                            timelines[score.id] = parser.parseString(reader.scoreXml(score))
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

    fun scoreXmlOf(score: ScoreMeta): String = reader.scoreXml(score)

    fun audioUriOf(score: ScoreMeta, kind: String): String? = reader.audioUri(score, kind)

    fun coverUriOf(score: ScoreMeta): String? = reader.coverUri(score)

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

/** 曲目详情页选好的练习参数，进跟练页时作为初始值。 */
data class PracticePreset(
    val audioSourceKey: String = "demo",
    val handKey: String = "both",
    val speed: Float = 0.9f
)
