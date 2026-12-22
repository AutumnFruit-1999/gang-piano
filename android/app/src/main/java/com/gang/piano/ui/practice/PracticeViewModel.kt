package com.gang.piano.ui.practice

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.data.audio.TrackInfo
import com.gang.piano.data.local.AppDatabase
import com.gang.piano.data.local.toEntity
import com.gang.piano.data.local.toModel
import com.gang.piano.di.IoDispatcher
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.audio.PlaybackMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.originalBpmInt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * 跟练页与五线谱页共享的练习状态 ViewModel。
 *
 * B6 起，播放逻辑统一走 [PlaybackController]（@Singleton，跨曲目复用），
 * 本 ViewModel 负责：
 * 1. 练习记录的读写和视图偏好保存
 * 2. 曲目加载 / 模式切换
 * 3. 保存时机（进后台 / 暂停 / onCleared）
 */
@Suppress("TooManyFunctions") // 播放控制器需要完整的播放状态管理接口
@HiltViewModel
class PracticeViewModel
    @Inject
    constructor(
        database: AppDatabase,
        val controller: PlaybackController,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    ) : ViewModel() {
        private val practiceDao = database.practiceStates()
        private val practiceStates = mutableStateMapOf<String, PracticeState>()
        private var loaded = false
        var recordsReady by mutableStateOf(false)
            private set
        private val sessionBase = mutableMapOf<String, Long>()
        private val writer = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + ioDispatcher)
        private val writes =
            kotlinx.coroutines.channels.Channel<Pair<String, PracticeState>>(
                kotlinx.coroutines.channels.Channel.UNLIMITED,
            )

        @Suppress("TooGenericExceptionCaught") // A failed database write must not discard subsequent queued records.
        private fun startWriter() {
            writer.launch {
                for ((id, state) in writes) {
                    try {
                        practiceDao.upsert(state.toEntity(id))
                    } catch (
                        e: Exception,
                    ) {
                        timber.log.Timber.e(e, "保存练习记录失败")
                    }
                }
                writer.coroutineContext[kotlinx.coroutines.Job]?.cancel()
            }
        }

        init {
            startWriter()
        }

        fun practicedBaseOf(id: String): Long = sessionBase[id] ?: practiceStateOf(id).practicedMs

        /** 当前已装载的 scoreId，重复进入同一首不重新 load。 */
        private var loadedScoreId: String? = null
        private var loadedTimeline: ScoreTimeline? = null

        /** 最新一帧的练习快照，三个保存触发点取它落盘。 */
        private var latestSnapshot: Pair<String, PracticeState>? = null

        fun ensureLoaded() {
            if (loaded) return
            loaded = true
            viewModelScope.launch {
                val states = withContext(ioDispatcher) { practiceDao.all() }
                for (entity in states) practiceStates[entity.scoreId] = entity.toModel()
                recordsReady = true
            }
        }

        fun practiceStateOf(id: String): PracticeState = practiceStates[id] ?: PracticeState()

        // ---- 曲目加载 ----

        /**
         * 为跟练页加载曲目。同一首曲重复进入只切模式，不重新 load。
         */
        @Suppress("LongParameterList")
        fun loadForPractice(
            scoreId: String,
            title: String,
            composer: String,
            timeline: ScoreTimeline,
            audioResolver: AudioResolver,
        ) {
            if (loadedScoreId == scoreId &&
                loadedTimeline === timeline &&
                controller.trackInfo.value?.scoreId == scoreId
            ) {
                controller.setMode(PlaybackMode.PRACTICE)
                return
            }
            val info =
                TrackInfo(
                    scoreId,
                    title,
                    composer,
                    timeline.durationMs,
                    bpm = originalBpmInt(timeline.bpm),
                )
            controller.pause()
            persistLatestSnapshot()
            latestSnapshot = null
            sessionBase[scoreId] = practiceStateOf(scoreId).practicedMs
            controller.load(timeline, audioResolver, info)
            val saved = practiceStateOf(scoreId)
            controller.setSpeed(saved.speed)
            controller.setAudioSource(saved.audioSource)
            controller.setMetronome(saved.metronome)
            controller.seekTo(saved.playheadMs.coerceIn(0, timeline.durationMs))
            controller.setMode(PlaybackMode.PRACTICE)
            // 未播放的待机画面：音符悬在半空（与倒计时期间一致），而不是贴着键盘
            controller.primeLeadIn()
            loadedScoreId = scoreId
            loadedTimeline = timeline
        }

        /**
         * 为五线谱页加载曲目。同一首曲重复进入只切模式。
         */
        @Suppress("LongParameterList")
        fun loadForScore(
            scoreId: String,
            title: String,
            composer: String,
            timeline: ScoreTimeline,
            audioResolver: AudioResolver,
        ) {
            if (loadedScoreId == scoreId &&
                loadedTimeline === timeline &&
                controller.trackInfo.value?.scoreId == scoreId
            ) {
                controller.setMode(PlaybackMode.PRACTICE)
                return
            }
            val info =
                TrackInfo(
                    scoreId,
                    title,
                    composer,
                    timeline.durationMs,
                    bpm = originalBpmInt(timeline.bpm),
                )
            controller.pause()
            persistLatestSnapshot()
            latestSnapshot = null
            sessionBase[scoreId] = practiceStateOf(scoreId).practicedMs
            controller.load(timeline, audioResolver, info)
            val saved = practiceStateOf(scoreId)
            controller.setSpeed(saved.speed)
            controller.setAudioSource(saved.audioSource)
            controller.setMetronome(saved.metronome)
            controller.seekTo(saved.playheadMs.coerceIn(0, timeline.durationMs))
            controller.setMode(PlaybackMode.PRACTICE)
            loadedScoreId = scoreId
            loadedTimeline = timeline
        }

        // ---- 播放便捷方法 ----

        fun togglePlay() {
            val state = controller.state.value
            if (state is PlaybackState.Playing || state is PlaybackState.CountingIn) {
                controller.pause()
            } else {
                controller.play()
            }
        }

        fun restart() {
            controller.pause()
            controller.seekTo(0)
            controller.play()
        }

        /**
         * 设置 AB 循环（小节索引 → 毫秒转换）。
         */
        @Suppress("ReturnCount") // Invalid or absent loop bounds clear the active loop.
        fun setLoop(
            timeline: ScoreTimeline,
            startMeasure: Int?,
            endMeasure: Int?,
        ) {
            if (startMeasure == null || endMeasure == null) {
                controller.setLoop(null, null)
                return
            }
            if (timeline.measures.isEmpty()) return
            val a = startMeasure.coerceIn(0, timeline.measures.lastIndex)
            val b = endMeasure.coerceIn(0, timeline.measures.lastIndex)
            if (a > b) {
                controller.setLoop(null, null)
                return
            }
            controller.setLoop(timeline.measures[a].startMs, timeline.measures[b].endMs)
        }

        // ---- 保存 ----

        /**
         * UI 层每次状态变化后调用，只更新内存快照；落盘由三个触发点统一处理。
         */
        fun updateSnapshot(
            scoreId: String,
            state: PracticeState,
        ) {
            if (loadedScoreId == scoreId) latestSnapshot = scoreId to state
        }

        /** 进后台 / 暂停 / onCleared 时持久化最新快照。 */
        internal fun persistLatestSnapshot() {
            val id = loadedScoreId ?: return
            val state = latestSnapshot?.takeIf { it.first == id }?.second ?: practiceStateOf(id)
            persist(
                id,
                state.copy(
                    playheadMs = controller.playheadMs.value.coerceAtLeast(0),
                    practicedMs = practicedBaseOf(id) + controller.practicedMs.value,
                    speed = controller.speed.value,
                    audioSource = controller.audioSource.value,
                    metronome = controller.metronomeEnabled.value,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        /**
         * 注册生命周期观察者：ON_STOP 时自动暂停并保存。
         * 在 composable 里调用一次，不要每次重组都注册。
         */
        fun observeLifecycle(owner: LifecycleOwner): () -> Unit {
            val observer =
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) {
                        controller.pause()
                        persistLatestSnapshot()
                    }
                }
            owner.lifecycle.addObserver(observer)
            return { owner.lifecycle.removeObserver(observer) }
        }

        private fun persist(
            id: String,
            state: PracticeState,
        ) {
            practiceStates[id] = state
            writes.trySend(id to state)
        }

        fun savePracticeState(
            id: String,
            state: PracticeState,
        ) {
            persist(id, state.copy(updatedAt = System.currentTimeMillis()))
        }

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

        fun presetOf(scoreId: String): com.gang.piano.ui.PracticePreset {
            val state = practiceStateOf(scoreId)
            return com.gang.piano.ui.PracticePreset(
                audioSource = state.audioSource,
                handMode = state.handMode,
                speed = state.speed,
            )
        }

        fun savePreset(
            scoreId: String,
            preset: com.gang.piano.ui.PracticePreset,
        ) {
            persist(
                scoreId,
                practiceStateOf(scoreId).copy(
                    audioSource = preset.audioSource,
                    handMode = preset.handMode,
                    speed = preset.speed,
                    updatedAt = System.currentTimeMillis(),
                ),
            )
        }

        override fun onCleared() {
            controller.pause()
            persistLatestSnapshot()
            writes.close()
            super.onCleared()
        }
    }
