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
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.MusicXmlException
import com.gang.piano.domain.MusicXmlParser
import com.gang.piano.domain.ScoreTimeline
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 全应用共享的曲库状态。
 * 切片期只有一份内置包，加载一次就够；后续接增量更新时在这里换成可刷新的源。
 */
class AppViewModel(app: Application) : AndroidViewModel(app) {

    private val reader = PackReader(app.assets)
    private val parser = MusicXmlParser()

    var library by mutableStateOf<LibraryLoadResult?>(null)
        private set

    var loading by mutableStateOf(true)
        private set

    var error by mutableStateOf<String?>(null)
        private set

    /** 收藏先放内存里，Room 接上来之前够用。 */
    val favorites = mutableStateListOf<String>()

    private val timelines = mutableMapOf<String, ScoreTimeline>()
    private val parseErrors = mutableMapOf<String, String>()

    init {
        reload()
    }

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

    fun isFavorite(id: String) = favorites.contains(id)

    fun toggleFavorite(id: String) {
        if (favorites.contains(id)) favorites.remove(id) else favorites.add(id)
    }

    // 练习预设：切片期放内存，接 Room 后换成持久化
    private val presets = mutableStateMapOf<String, PracticePreset>()

    fun presetOf(scoreId: String): PracticePreset =
        presets[scoreId] ?: PracticePreset()

    fun savePreset(scoreId: String, preset: PracticePreset) {
        presets[scoreId] = preset
    }

    fun scoreById(id: String): ScoreMeta? = library?.catalog?.scores?.firstOrNull { it.id == id }
}

/** 曲目详情页选好的练习参数，进跟练页时作为初始值。 */
data class PracticePreset(
    val audioSourceKey: String = "demo",
    val handKey: String = "both",
    val speed: Float = 0.9f
)
