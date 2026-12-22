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
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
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
            get() = (source as? CompositeLibrarySource)?.base as? com.gang.piano.data.OnlineLibrarySource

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
        private var settingsSnapshot by mutableStateOf(
            com.gang.piano.domain
                .Settings(),
        )

        val needsServerConfig: Boolean get() = settingsSnapshot.updateUrl.isBlank()
        val settings: com.gang.piano.domain.Settings get() = settingsSnapshot
        val initialLibraryPrefs: com.gang.piano.domain.Settings get() = settingsSnapshot

        /** 保存曲库偏好变更。 */
        internal fun saveLibraryPrefs(
            entry: Entry,
            difficulties: Set<com.gang.piano.domain.Difficulty>,
            sort: Sort,
            listMode: Boolean,
        ) {
            viewModelScope.launch {
                settingsSnapshot =
                    settingsStore.update { current ->
                        current.copy(
                            libraryEntry = entry.key,
                            libraryDifficulties = difficulties.mapTo(mutableSetOf()) { it.key },
                            libraryTags = emptySet(),
                            librarySort = sort.key,
                            libraryListMode = listMode,
                        )
                    }
            }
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

        private val practiceStatesCache = androidx.compose.runtime.mutableStateMapOf<String, PracticeState>()

        init {
            loadPracticeStates()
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

        private var reloadJob: kotlinx.coroutines.Job? = null

        fun reload() {
            reloadJob?.cancel()
            loading = true
            error = null
            reloadJob =
                viewModelScope.launch {
                    try {
                        val settings = withContext(ioDispatcher) { settingsStore.load() }
                        settingsSnapshot = settings
                        val currentSource =
                            withContext(ioDispatcher) {
                                CompositeLibrarySource(sourceFactory.create(settings), userScoreStore)
                            }
                        val parsedTimelines = mutableMapOf<String, ScoreTimeline>()
                        val parsedErrors = mutableMapOf<String, String>()
                        val xmls = mutableMapOf<String, String>()
                        val result =
                            withContext(ioDispatcher) {
                                val result = currentSource.load()
                                for (score in result.catalog.scores) {
                                    if (currentSource.online && !currentSource.isCached(score.id)) continue
                                    try {
                                        val xml = currentSource.scoreXml(score)
                                        xmls[score.id] = xml
                                        when (val parsed = parser.parseString(xml)) {
                                            is Outcome.Success -> parsedTimelines[score.id] = parsed.value
                                            is Outcome.Failure ->
                                                parsedErrors[score.id] =
                                                    parsed.error.toUserMessage(context)
                                        }
                                    } catch (e: Exception) {
                                        if (e is kotlinx.coroutines.CancellationException) throw e
                                        Timber.w(e, "reload: 跳过 ${score.id}")
                                    }
                                }
                                result
                            }
                        source = currentSource
                        isOnlineMode = currentSource.online
                        timelines.clear()
                        timelines.putAll(parsedTimelines)
                        parseErrors.clear()
                        parseErrors.putAll(parsedErrors)
                        scoreXmlCache.clear()
                        scoreXmlCache.putAll(xmls)
                        library = result
                    } catch (e: MissingServerConfig) {
                        source = null
                        isOnlineMode = false
                        library = null
                        Timber.i("reload: 未配置服务器")
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        Timber.e(e, "reload failed")
                        error = context.getString(R.string.error_network)
                    } finally {
                        if (kotlinx.coroutines.currentCoroutineContext().isActive) loading = false
                    }
                }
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
                practiceRepo.recentScoreIds().collectLatest { ids ->
                    if (ids.isEmpty()) {
                        practiceStatesCache.clear()
                    } else {
                        combine(ids.map { id -> practiceRepo.practiceState(id).map { id to it } }) { it.toMap() }
                            .collect { states -> practiceStatesCache.putAll(states) }
                    }
                }
            }
        }

        fun timelineOf(id: String): ScoreTimeline? = timelines[id]

        fun parseErrorOf(id: String): String? = parseErrors[id]

        fun scoreXmlOf(score: ScoreMeta): String = scoreXmlCache[score.id].orEmpty()

        fun isScoreCached(scoreId: String): Boolean {
            if (!isOnlineMode) return true
            return source?.isCached(scoreId) == true
        }

        fun audioUriOf(
            score: ScoreMeta,
            kind: String,
        ): String? {
            val path = score.audioPath(kind) ?: return source?.audioUri(score, kind)
            val settings = settingsStore.load()
            if (!settings.audioOnDemand) return source?.audioUri(score, kind)
            return source?.audioUri(score, kind)?.takeIf { it.startsWith("file:") }
                ?: if (!isOnlineMode) audioCache.cachedFile(path)?.let { "file://${it.absolutePath}" } else null
        }

        fun audioCached(
            score: ScoreMeta,
            kind: String,
        ): Boolean {
            val path = score.audioPath(kind) ?: return false
            return source?.audioUri(score, kind)?.startsWith("file:") == true || (!isOnlineMode && audioCache.has(path))
        }

        @Suppress("ReturnCount") // Stop immediately when a track or its download is unavailable.
        private fun downloadAudioNow(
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
            val ok = if (isOnlineMode) bytes.isNotEmpty() else audioCache.save(path, bytes)
            return ok
        }

        fun downloadAudio(
            score: ScoreMeta,
            kind: String,
        ) {
            viewModelScope.launch(ioDispatcher) {
                val ok = downloadAudioNow(score, kind)
                withContext(Dispatchers.Main) {
                    if (ok) audioCacheTick++ else error = "音频下载失败，请检查网络后重试"
                }
            }
        }

        fun coverUriOf(score: ScoreMeta): String? = source?.coverUri(score)

        val sourceLabel: String get() = source?.label ?: "未知"

        fun scoreById(id: String): ScoreMeta? = library?.catalog?.scores?.firstOrNull { it.id == id }

        suspend fun ensureTimeline(score: ScoreMeta): Boolean {
            if (timelines.containsKey(score.id)) return true
            parseErrors.remove(score.id)
            scoreDownloading = score.id
            return try {
                val xml = withContext(ioDispatcher) { source?.scoreXml(score) ?: "" }
                if (xml.isEmpty()) {
                    parseErrors[score.id] = context.getString(R.string.error_network)
                    return false
                }
                scoreXmlCache[score.id] = xml
                when (val parsed = withContext(ioDispatcher) { parser.parseString(xml) }) {
                    is Outcome.Success -> {
                        timelines[score.id] = parsed.value
                        true
                    }
                    is Outcome.Failure -> {
                        source?.invalidate(score.id)
                        parseErrors[score.id] = parsed.error.toUserMessage(context)
                        false
                    }
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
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
