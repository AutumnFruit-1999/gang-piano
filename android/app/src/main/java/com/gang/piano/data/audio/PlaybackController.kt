package com.gang.piano.data.audio

import android.os.SystemClock
import com.gang.piano.di.IoDispatcher
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.domain.audio.AudioResolver
import com.gang.piano.domain.audio.PlaybackMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.SampleAccurateScheduler
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/** 当前曲目的元信息（迷你播放条 / 全屏播放页使用）。 */
data class TrackInfo(
    val scoreId: String,
    val title: String,
    val composer: String,
    val durationMs: Long,
    /** 原曲 BPM，全屏播放页按真实 BPM 调速用。 */
    val bpm: Int = 120,
)

/**
 * 播放控制器（@Singleton，跨曲目复用）。
 *
 * 核心设计：
 * 1. 音频线程是唯一时钟源，UI 只读 [playheadMs]。
 * 2. 时间轴（timeline）运行时 [load]，不放构造参数（审查 F2）。
 * 3. 任何失败中断功能 + 报错，不降级（零兜底铁律）。
 * 4. 变速 0.25–1.5x，越界抛异常。
 * 5. 预备拍保留（审查 B3-9）。
 *
 * 架构（方案 B）：
 * - Kotlin 侧用 [SampleAccurateScheduler] 预计算当前 buffer 的事件
 * - 经 [NativeAudioEngine.submitEvents] 提交到 C++ SPSC 队列
 * - C++ onAudioReady 消费事件、推进帧计数
 * - Kotlin 读 framesRendered 换算 playheadMs
 */
@Suppress("TooManyFunctions") // 播放控制器需要完整的播放状态管理接口
@Singleton
class PlaybackController
    @Inject
    constructor(
        private val audioEngine: AudioEnginePort,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    ) {
        val state: StateFlow<PlaybackState> get() = _state.asStateFlow()
        val playheadMs: StateFlow<Long> get() = _playheadMs.asStateFlow()
        val practicedMs: StateFlow<Long> get() = _practicedMs.asStateFlow()
        val speed: StateFlow<Float> get() = _speed.asStateFlow()
        val audioSource: StateFlow<AudioSource> get() = _audioSource.asStateFlow()
        val metronomeEnabled: StateFlow<Boolean> get() = _metronomeEnabled.asStateFlow()
        val countInEnabled: StateFlow<Boolean> get() = _countInEnabled.asStateFlow()
        val mode: StateFlow<PlaybackMode> get() = _mode.asStateFlow()
        val trackInfo: StateFlow<TrackInfo?> get() = _trackInfo.asStateFlow()

        private val _state = MutableStateFlow<PlaybackState>(PlaybackState.Idle)
        private val _playheadMs = MutableStateFlow(0L)
        private val _practicedMs = MutableStateFlow(0L)
        private val _speed = MutableStateFlow(1.0f)
        private val _audioSource = MutableStateFlow(AudioSource.DEMO)
        private val _metronomeEnabled = MutableStateFlow(false)
        private val _countInEnabled = MutableStateFlow(false)
        private val _mode = MutableStateFlow(PlaybackMode.PRACTICE)
        private val _trackInfo = MutableStateFlow<TrackInfo?>(null)

        private var timeline: ScoreTimeline? = null
        private var audioResolver: AudioResolver? = null
        private var scheduler: SampleAccurateScheduler? = null
        private var controllerScope: CoroutineScope? = null
        private var tickJob: Job? = null
        private var countInJob: Job? = null
        private var practiceStartRealtime: Long = 0L
        private var loopStartMs: Long? = null
        private var loopEndMs: Long? = null
        private var framesAtPlayStart: Long = 0L

        /** 上一轮播放循环已消费的渲染帧数（播放头按渲染帧增量推进的基准）。 */
        private var lastFramesRendered: Long = 0L

        /** 加载一首曲子。卸载旧时间轴、停音频、装新时间轴。 */
        fun load(
            newTimeline: ScoreTimeline,
            resolver: AudioResolver,
            info: TrackInfo? = null,
        ) {
            release()
            timeline = newTimeline
            audioResolver = resolver
            controllerScope = CoroutineScope(ioDispatcher + SupervisorJob())
            _playheadMs.value = 0L
            _practicedMs.value = 0L
            _trackInfo.value = info
            _state.value = PlaybackState.Paused
            Timber.i("PlaybackController: loaded timeline, duration=${newTimeline.durationMs}ms")
        }

        /** 释放当前曲目的所有资源。 */
        fun release() {
            tickJob?.cancel()
            tickJob = null
            countInJob?.cancel()
            countInJob = null
            controllerScope?.cancel()
            controllerScope = null
            if (audioEngine.isRunning()) {
                audioEngine.allNotesOff()
                audioEngine.stop()
            }
            scheduler = null
            timeline = null
            audioResolver = null
            loopStartMs = null
            loopEndMs = null
            _state.value = PlaybackState.Idle
            _playheadMs.value = 0L
            _trackInfo.value = null
        }

        fun play() {
            val tl = timeline ?: return
            if (_state.value is PlaybackState.Playing) return
            // 预备拍只在从头开始时倒数：暂停续播（进度不在开头）直接播放
            // 开头待机位是 -LEAD_IN_MS（音符悬空），也按「从头开始」处理
            val atStart = _playheadMs.value <= 0L
            if (_countInEnabled.value && atStart && _state.value !is PlaybackState.CountingIn) {
                startCountIn(tl)
            } else {
                startPlayback(tl)
            }
        }

        fun pause() {
            // 倒计时中暂停：取消倒计时，停在开头
            if (_state.value is PlaybackState.CountingIn) {
                countInJob?.cancel()
                countInJob = null
                _state.value = PlaybackState.Paused
                return
            }
            if (_state.value !is PlaybackState.Playing) return
            tickJob?.cancel()
            tickJob = null
            audioEngine.allNotesOff()
            accumulatePracticedTime()
            _state.value = PlaybackState.Paused
        }

        /**
         * 把开头的播放头预置到 -[LEAD_IN_MS]：未播放时音符就悬在落键区中央，
         * 与倒计时期间的画面一致。仅在已加载且播放头位于起点时生效。
         */
        fun primeLeadIn() {
            if (timeline == null) return
            if (_playheadMs.value != 0L) return
            _playheadMs.value = -LEAD_IN_MS
        }

        fun seekTo(ms: Long) {
            val tl = timeline ?: return
            val clampedMs = ms.coerceIn(0, tl.durationMs)
            scheduler?.seekTo(clampedMs)
            _playheadMs.value = clampedMs
        }

        fun setSpeed(v: Float) {
            require(v in SampleAccurateScheduler.MIN_SPEED..SampleAccurateScheduler.MAX_SPEED) {
                "变速范围 ${SampleAccurateScheduler.MIN_SPEED}–${SampleAccurateScheduler.MAX_SPEED}，收到 $v"
            }
            _speed.value = v
        }

        fun setAudioSource(source: AudioSource) {
            _audioSource.value = source
        }

        fun setMode(newMode: PlaybackMode) {
            _mode.value = newMode
        }

        fun setMetronome(on: Boolean) {
            _metronomeEnabled.value = on
        }

        fun setCountIn(on: Boolean) {
            _countInEnabled.value = on
        }

        fun setLoop(
            startMs: Long?,
            endMs: Long?,
        ) {
            loopStartMs = startMs
            loopEndMs = endMs
        }

        // --- 内部实现 ---

        @Suppress("ReturnCount") // 多个提前返回是错误检查链
        private fun startPlayback(tl: ScoreTimeline) {
            val scope = controllerScope ?: return
            val engineReady = ensureEngineRunning()
            if (!engineReady) return

            val sr = audioEngine.sampleRate()
            if (sr <= 0) {
                _state.value =
                    PlaybackState.Failed(
                        AppError.AudioUnavailable(RuntimeException("无法获取采样率")),
                    )
                return
            }

            val metroEnabled = _metronomeEnabled.value && _mode.value == PlaybackMode.PRACTICE
            scheduler =
                SampleAccurateScheduler(
                    sampleRate = sr,
                    notes = tl.notes,
                    measures = tl.measures,
                    bpm = tl.bpm,
                    metronomeEnabled = metroEnabled,
                ).also { it.seekTo(_playheadMs.value) }

            framesAtPlayStart = audioEngine.framesRendered()
            // 播放头以音频引擎真实渲染帧数为时钟源，从此刻的帧数开始累计
            lastFramesRendered = framesAtPlayStart
            practiceStartRealtime = SystemClock.elapsedRealtime()
            _state.value = PlaybackState.Playing
            tickJob = scope.launch { runPlaybackLoop(tl) }
        }

        @Suppress("ReturnCount")
        private fun ensureEngineRunning(): Boolean {
            if (audioEngine.isRunning()) return true
            if (!audioEngine.start()) {
                _state.value =
                    PlaybackState.Failed(
                        AppError.AudioUnavailable(RuntimeException("Oboe 音频流启动失败")),
                    )
                return false
            }
            return true
        }

        private suspend fun runPlaybackLoop(tl: ScoreTimeline) {
            val sched = scheduler ?: return

            while (controllerScope?.isActive == true && _state.value is PlaybackState.Playing) {
                // 时钟源＝音频引擎真实渲染帧数：轮询间隔再不准也不会让速度漂移，
                // 引擎这一轮多渲染了多少帧，谱面就按倍率补推进多少。
                val nowFrames = audioEngine.framesRendered()
                val deltaFrames = (nowFrames - lastFramesRendered).coerceAtLeast(0L)
                if (deltaFrames > 0L) {
                    lastFramesRendered = nowFrames
                    val events =
                        sched.advance(
                            deltaFrames.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                            _speed.value,
                        )
                    if (events.isNotEmpty()) audioEngine.submitEvents(events)
                }

                val posMs = sched.positionMs
                _playheadMs.value = posMs

                handleLoopIfNeeded(sched, posMs)

                if (posMs >= tl.durationMs) {
                    delay(TAIL_DECAY_MS)
                    _state.value = PlaybackState.Finished
                    audioEngine.allNotesOff()
                    accumulatePracticedTime()
                    return
                }
                delay(POLL_INTERVAL_MS)
            }
        }

        private fun handleLoopIfNeeded(
            sched: SampleAccurateScheduler,
            posMs: Long,
        ) {
            val loopEnd = loopEndMs ?: return
            if (posMs < loopEnd) return
            val loopStart = loopStartMs ?: 0L
            val offs = sched.loopBack(loopStart)
            if (offs.isNotEmpty()) audioEngine.submitEvents(offs)
            _playheadMs.value = loopStart
        }

        /**
         * 固定 3 秒预备拍：界面显示 3→2→1，每秒一跳，与乐曲速度无关，结束后才开始落音符。
         * [PlaybackState.CountingIn.beat] 表示当前显示的倒计时数字（3、2、1）。
         *
         * 倒计时期间把播放头置于 -[LEAD_IN_MS]：第一个音符悬在落键区中央等待，
         * 倒计时结束播放头从负位置推进，音符从中央开始下落，到达判定线时正好发声。
         */
        private fun startCountIn(tl: ScoreTimeline) {
            val scope = controllerScope ?: return
            countInJob?.cancel()
            _playheadMs.value = -LEAD_IN_MS
            _state.value = PlaybackState.CountingIn(COUNT_IN_SECONDS, COUNT_IN_SECONDS)
            countInJob =
                scope.launch {
                    for (remaining in COUNT_IN_SECONDS - 1 downTo 1) {
                        delay(COUNT_IN_STEP_MS)
                        // 倒计时中被暂停/切歌则不再推进
                        if (_state.value !is PlaybackState.CountingIn) return@launch
                        _state.value = PlaybackState.CountingIn(remaining, COUNT_IN_SECONDS)
                    }
                    delay(COUNT_IN_STEP_MS)
                    if (_state.value !is PlaybackState.CountingIn) return@launch
                    startPlayback(tl)
                }
        }

        private fun accumulatePracticedTime() {
            if (practiceStartRealtime > 0) {
                _practicedMs.value += SystemClock.elapsedRealtime() - practiceStartRealtime
                practiceStartRealtime = 0L
            }
        }

        companion object {
            private const val POLL_INTERVAL_MS = 4L
            private const val TAIL_DECAY_MS = 1500L

            /**
             * 预备拍期间播放头的预置位置（毫秒，负值）。
             * 取落键区基准提前量（2800ms）的一半，使首个音符约在区域中央开始下落。
             */
            private const val LEAD_IN_MS = 1400L

            /** 预备拍固定总时长（秒），显示 3→2→1。 */
            private const val COUNT_IN_SECONDS = 3

            /** 预备拍每跳间隔（毫秒），每秒一个数字。 */
            private const val COUNT_IN_STEP_MS = 1000L
        }
    }
