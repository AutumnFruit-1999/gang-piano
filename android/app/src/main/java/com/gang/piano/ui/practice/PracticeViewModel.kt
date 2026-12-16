package com.gang.piano.ui.practice

import androidx.compose.runtime.mutableStateMapOf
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
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.audio.PlaybackMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.originalBpmInt
import dagger.hilt.android.lifecycle.HiltViewModel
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
    ) : ViewModel() {
        private val practiceDao = database.practiceStates()
        private val practiceStates = mutableStateMapOf<String, PracticeState>()
        private var loaded = false

        /** 当前已装载的 scoreId，重复进入同一首不重新 load。 */
        private var loadedScoreId: String? = null

        /** 最新一帧的练习快照，三个保存触发点取它落盘。 */
        private var latestSnapshot: Pair<String, PracticeState>? = null

        fun ensureLoaded() {
            if (loaded) return
            loaded = true
            viewModelScope.launch {
                val states = withContext(Dispatchers.IO) { practiceDao.all() }
                for (entity in states) {
                    practiceStates[entity.scoreId] = entity.toModel()
                }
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
            if (loadedScoreId == scoreId) {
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
            controller.load(timeline, audioResolver, info)
            controller.setMode(PlaybackMode.PRACTICE)
            // 未播放的待机画面：音符悬在半空（与倒计时期间一致），而不是贴着键盘
            controller.primeLeadIn()
            loadedScoreId = scoreId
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
            if (loadedScoreId == scoreId) {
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
            controller.load(timeline, audioResolver, info)
            controller.setMode(PlaybackMode.PRACTICE)
            loadedScoreId = scoreId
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
        fun setLoop(
            timeline: ScoreTimeline,
            startMeasure: Int?,
            endMeasure: Int?,
        ) {
            if (startMeasure == null || endMeasure == null) {
                controller.setLoop(null, null)
                return
            }
            val a = startMeasure.coerceIn(0, timeline.measures.lastIndex)
            val b = endMeasure.coerceIn(0, timeline.measures.lastIndex)
            if (a >= b) {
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
            latestSnapshot = scoreId to state
        }

        /** 进后台 / 暂停 / onCleared 时持久化最新快照。 */
        internal fun persistLatestSnapshot() {
            val (id, state) = latestSnapshot ?: return
            persist(id, state.copy(updatedAt = System.currentTimeMillis()))
        }

        /**
         * 注册生命周期观察者：ON_STOP 时自动暂停并保存。
         * 在 composable 里调用一次，不要每次重组都注册。
         */
        fun observeLifecycle(owner: LifecycleOwner) {
            owner.lifecycle.addObserver(
                LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_STOP) {
                        val state = controller.state.value
                        if (state is PlaybackState.Playing || state is PlaybackState.CountingIn) {
                            controller.pause()
                        }
                        persistLatestSnapshot()
                    }
                },
            )
        }

        private fun persist(
            id: String,
            state: PracticeState,
        ) {
            practiceStates[id] = state
            viewModelScope.launch(Dispatchers.IO) { practiceDao.upsert(state.toEntity(id)) }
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
                ),
            )
        }

        override fun onCleared() {
            super.onCleared()
            persistLatestSnapshot()
        }
    }
