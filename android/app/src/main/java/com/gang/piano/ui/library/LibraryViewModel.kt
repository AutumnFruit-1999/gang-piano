package com.gang.piano.ui.library

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.R
import com.gang.piano.data.AudioCache
import com.gang.piano.data.CompositeLibrarySource
import com.gang.piano.data.LibraryLoadResult
import com.gang.piano.data.LibrarySource
import com.gang.piano.data.LibrarySourceFactory
import com.gang.piano.data.MissingServerConfig
import com.gang.piano.data.ScoreMeta
import com.gang.piano.data.UserScoreStore
import com.gang.piano.domain.Outcome
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.musicxml.MusicXmlParser
import com.gang.piano.domain.repository.PracticeRepository
import com.gang.piano.domain.repository.UserScoreRepository
import com.gang.piano.ui.UserImportState
import com.gang.piano.ui.toUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject

/**
 * 曲库列表页的 ViewModel。
 *
 * 职责：曲库加载、在线/离线切换、谱面缓存、收藏、用户曲谱导入。
 * AppRoot 也用它做加载门和路由。
 */
@HiltViewModel
class LibraryViewModel
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
        private val sourceFactory: LibrarySourceFactory,
        private val practiceRepo: PracticeRepository,
        private val userScoreRepo: UserScoreRepository,
        private val settingsStore: com.gang.piano.data.SettingsStore,
        @com.gang.piano.di.IoDispatcher
        private val ioDispatcher: kotlinx.coroutines.CoroutineDispatcher =
            kotlinx.coroutines.Dispatchers.IO,
    ) : ViewModel() {
        private val parser = MusicXmlParser()
        private val userScoreStore = UserScoreStore(File(context.filesDir, "user-scores-data"))
        private val audioCache = AudioCache(File(context.filesDir, "audio-cache"))

        internal var source: LibrarySource? = null
            private set

        /** 在线源引用，供设置页读取 lastError 等状态。 */
        val onlineSource: com.gang.piano.data.OnlineLibrarySource?
            get() = source as? com.gang.piano.data.OnlineLibrarySource

        var library by mutableStateOf<LibraryLoadResult?>(null)
            private set

        var loading by mutableStateOf(true)
            private set

        var error by mutableStateOf<String?>(null)
            private set

        /** 是否为在线模式。 */
        var isOnlineMode by mutableStateOf(false)
            private set

        /** 是否需要配置服务器地址。 */
        val needsServerConfig: Boolean
            get() =
                settingsStore
                    .load()
                    .updateUrl
                    .trim()
                    .isEmpty()

        /** 当前设置快照，供 UI 层读取 audioOnDemand 等设置。 */
        val settings: com.gang.piano.domain.Settings
            get() = settingsStore.load()

        /** 曲库偏好的初始值（首次读取后缓存，避免重复 IO）。 */
        val initialLibraryPrefs: com.gang.piano.domain.Settings by lazy { settingsStore.load() }

        /** 保存曲库偏好变更。 */
        internal fun saveLibraryPrefs(
            entry: Entry,
            difficulties: Set<com.gang.piano.domain.Difficulty>,
            tags: Set<String>,
            sort: Sort,
            listMode: Boolean,
        ) {
            val current = settingsStore.load()
            settingsStore.save(
                current.copy(
                    libraryEntry = entry.key,
                    libraryDifficulties = difficulties.mapTo(mutableSetOf()) { it.key },
                    libraryTags = tags,
                    librarySort = sort.key,
                    libraryListMode = listMode,
                ),
            )
        }

        val favorites = mutableStateListOf<String>()

        var userImportState by mutableStateOf<UserImportState>(UserImportState.Idle)
            private set

        var audioCacheTick by mutableStateOf(0)
            private set

        var scoreDownloading by mutableStateOf<String?>(null)
            private set

        private val timelines = mutableMapOf<String, ScoreTimeline>()
        private val parseErrors = mutableMapOf<String, String>()
        private val scoreXmlCache = mutableMapOf<String, String>()

        private val recentScoreIdsFlow: StateFlow<List<String>> =
            practiceRepo
                .recentScoreIds()
                .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

        private val practiceStatesCache = mutableMapOf<String, PracticeState>()

        init {
            loadLocal()
            reload()
        }

        private fun loadLocal() {
            viewModelScope.launch {
                practiceRepo.favorites().collect { favSet ->
                    favorites.clear()
                    favorites.addAll(favSet)
                }
            }
        }

        fun reload() {
            loading = true
            error = null
            timelines.clear()
            parseErrors.clear()
            scoreXmlCache.clear()

            val settings = settingsStore.load()
            isOnlineMode = settings.updateUrl.trim().isNotEmpty() && settings.importedVersion == 0

            viewModelScope.launch {
                try {
                    val currentSource =
                        withContext(ioDispatcher) {
                            val base = sourceFactory.create(settings)
                            CompositeLibrarySource(base, userScoreStore).also { source = it }
                        }

                    Timber.i("reload: 开始加载...")
                    val result = withContext(ioDispatcher) { currentSource.load() }
                    Timber.i("reload: 成功, ${result.catalog.scores.size} 首曲目")

                    withContext(ioDispatcher) {
                        for (score in result.catalog.scores) {
                            if (isOnlineMode && !isScoreCachedInternal(score) && !score.id.startsWith("user-")) {
                                continue
                            }
                            try {
                                val xml = currentSource.scoreXml(score)
                                scoreXmlCache[score.id] = xml
                                when (val parsed = parser.parseString(xml)) {
                                    is Outcome.Success -> timelines[score.id] = parsed.value
                                    is Outcome.Failure -> {
                                        parseErrors[score.id] = parsed.error.toUserMessage(context)
                                    }
                                }
                            } catch (e: Exception) {
                                Timber.w(e, "reload: 跳过 ${score.id}")
                            }
                        }
                    }
                    library = result
                } catch (e: MissingServerConfig) {
                    Timber.i("reload: 未配置服务器")
                } catch (e: Exception) {
                    Timber.e(e, "reload: 失败 - ${e.javaClass.simpleName}: ${e.message}")
                    error = context.getString(R.string.error_network)
                } finally {
                    loading = false
                }
            }
        }

        private fun isScoreCachedInternal(score: ScoreMeta): Boolean {
            val src = source
            return src is CompositeLibrarySource || timelines.containsKey(score.id)
        }

        fun isFavorite(id: String): Boolean = favorites.contains(id)

        fun toggleFavorite(id: String) {
            val adding = !favorites.contains(id)
            if (adding) favorites.add(id) else favorites.remove(id)
            viewModelScope.launch { practiceRepo.toggleFavorite(id) }
        }

        fun practiceStateOf(id: String): PracticeState = practiceStatesCache[id] ?: PracticeState()

        fun loadPracticeStates() {
            viewModelScope.launch {
                practiceRepo.recentScoreIds().collect { _ -> }
            }
        }

        fun timelineOf(id: String): ScoreTimeline? = timelines[id]

        fun parseErrorOf(id: String): String? = parseErrors[id]

        fun scoreXmlOf(score: ScoreMeta): String =
            scoreXmlCache[score.id] ?: source?.scoreXml(score)?.also { scoreXmlCache[score.id] = it } ?: ""

        fun isScoreCached(scoreId: String): Boolean {
            if (!isOnlineMode) return true
            return timelines.containsKey(scoreId)
        }

        fun audioUriOf(
            score: ScoreMeta,
            kind: String,
        ): String? {
            val path = score.audioPath(kind) ?: return null
            val settings = settingsStore.load()
            if (!settings.audioOnDemand) return source?.audioUri(score, kind)
            return audioCache.cachedFile(path)?.let { "file://${it.absolutePath}" }
        }

        fun audioCached(
            score: ScoreMeta,
            kind: String,
        ): Boolean {
            val path = score.audioPath(kind) ?: return false
            return audioCache.has(path)
        }

        fun downloadAudio(
            score: ScoreMeta,
            kind: String,
        ): Boolean {
            val path = score.audioPath(kind) ?: return false
            val currentSource = source ?: return false
            val bytes =
                try {
                    currentSource.fileBytes(path)
                } catch (e: Exception) {
                    Timber.e(e, "下载音频失败: ${score.id}/$kind")
                    return false
                }
            val ok = audioCache.save(path, bytes)
            if (ok) audioCacheTick++
            return ok
        }

        fun coverUriOf(score: ScoreMeta): String? = source?.coverUri(score)

        val sourceLabel: String get() = source?.label ?: "未知"

        fun scoreById(id: String): ScoreMeta? = library?.catalog?.scores?.firstOrNull { it.id == id }

        suspend fun ensureTimeline(score: ScoreMeta): Boolean {
            if (timelines.containsKey(score.id)) return true
            if (parseErrors.containsKey(score.id)) return false
            scoreDownloading = score.id
            return try {
                val xml = withContext(ioDispatcher) { source?.scoreXml(score) ?: "" }
                if (xml.isEmpty()) {
                    parseErrors[score.id] = context.getString(R.string.error_network)
                    return false
                }
                scoreXmlCache[score.id] = xml
                when (val parsed = parser.parseString(xml)) {
                    is Outcome.Success -> {
                        timelines[score.id] = parsed.value
                        true
                    }
                    is Outcome.Failure -> {
                        parseErrors[score.id] = parsed.error.toUserMessage(context)
                        false
                    }
                }
            } catch (e: IOException) {
                Timber.e(e, "ensureTimeline: 下载失败 ${score.id}")
                parseErrors[score.id] = context.getString(R.string.error_network)
                false
            } finally {
                scoreDownloading = null
            }
        }

        fun recentScoreIds(): List<String> = recentScoreIdsFlow.value

        fun practicedCount(): Int = recentScoreIdsFlow.value.size

        fun importUserScore(uri: android.net.Uri) {
            userImportState = UserImportState.Running
            viewModelScope.launch(ioDispatcher) {
                try {
                    val bytes =
                        context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                            ?: throw IllegalStateException("无法读取所选文件")
                    val name =
                        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            val idx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else "imported.musicxml"
                        } ?: "imported.musicxml"

                    val result =
                        com.gang.piano.data.UserScoreImporter
                            .inspect(name, bytes)
                    if (!result.ok || result.score == null) {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                            val reason = result.reason
                            userImportState =
                                UserImportState.Failed(
                                    reason?.toUserMessage(context)
                                        ?: context.getString(com.gang.piano.R.string.import_failed),
                                )
                        }
                        return@launch
                    }
                    val score = result.score
                    userScoreStore.add(score.meta, score.xml)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        userImportState = UserImportState.Success(score.meta.title, result.droppedNotes)
                        reload()
                    }
                } catch (e: Exception) {
                    timber.log.Timber.e(e, "导入失败")
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        userImportState =
                            UserImportState.Failed(context.getString(com.gang.piano.R.string.import_failed))
                    }
                }
            }
        }

        fun removeUserScore(id: String) {
            viewModelScope.launch(ioDispatcher) {
                userScoreStore.remove(id)
                practiceRepo.removeAllFor(id)
                withContext(Dispatchers.Main) { reload() }
            }
        }

        fun refreshOnlineLibrary() {
            reload()
        }
    }
