package com.gang.piano.data.audio

import android.os.SystemClock
import com.gang.piano.di.IoDispatcher
import com.gang.piano.di.MainDispatcher
import com.gang.piano.domain.AppError
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.AudioTrackKind
import com.gang.piano.domain.Outcome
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
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

data class TrackInfo(
    val scoreId: String,
    val title: String,
    val composer: String,
    val durationMs: Long,
    val bpm: Int = 120,
)

@Suppress("TooManyFunctions")
@Singleton
class PlaybackController
    @Inject
    constructor(
        private val audioEngine: AudioEnginePort,
        @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
        private val recordedAudio: RecordedAudioPort? = null,
        @MainDispatcher private val mainDispatcher: CoroutineDispatcher = ioDispatcher,
        private val audioFocus: AudioFocusPort? = null,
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
        private val _audioSource = MutableStateFlow(AudioSource.SYNTH)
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
        private var practiceStartRealtime: Long? = null
        private var completedPracticeMs = 0L
        private var loopStartMs: Long? = null
        private var loopEndMs: Long? = null
        private var framesAtPlayStart: Long = 0L
        private var preparing: Job? = null
        private var preparedSource: AudioSource? = null
        private var originPositionMs = 0L
        private var scheduledThroughFrame = 0L
        private var renderedOriginFrame = 0L
        private var audioOffsetMs = 0
        private var trackOffsetMs = 0
        private var handMode = com.gang.piano.domain.HandMode.BOTH
        private val isRecorded: Boolean get() =
            _audioSource.value == AudioSource.DEMO ||
                _audioSource.value == AudioSource.ACCOMPANIMENT

        fun setOffsets(
            deviceMs: Int,
            trackMs: Int = 0,
        ) {
            audioOffsetMs = deviceMs
            trackOffsetMs = trackMs
        }

        fun setHandMode(value: com.gang.piano.domain.HandMode) {
            handMode = value
            reconfigure()
        }

        private var lastFramesRendered: Long = 0L

        fun load(
            newTimeline: ScoreTimeline,
            resolver: AudioResolver,
            info: TrackInfo? = null,
        ) {
            release()
            timeline = newTimeline
            audioResolver = resolver
            controllerScope = CoroutineScope(mainDispatcher + SupervisorJob())
            _playheadMs.value = 0L
            _practicedMs.value = 0L
            completedPracticeMs = 0L
            practiceStartRealtime = null
            _trackInfo.value = info
            _state.value = PlaybackState.Paused
            Timber.i("PlaybackController: loaded timeline, duration=${newTimeline.durationMs}ms")
        }

        fun release() {
            audioFocus?.release()
            preparing?.cancel()
            preparing = null
            recordedAudio?.stop()
            preparedSource = null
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
            val busy = _state.value is PlaybackState.Playing || _state.value is PlaybackState.CountingIn
            if (!busy && preparing?.isActive != true) {
                if (_state.value is PlaybackState.Finished) seekTo(0)
                if (isRecorded && preparedSource != _audioSource.value) {
                    prepareRecording()
                } else {
                    beginWithCountIn(tl)
                }
            }
        }

        private fun beginWithCountIn(tl: ScoreTimeline) {
            if (_countInEnabled.value && _playheadMs.value <= 0) {
                startCountIn(tl)
            } else {
                startPlayback(tl)
            }
        }

        @Suppress("TooGenericExceptionCaught") // Decoder and resolver failures share the playback error boundary.
        private fun prepareRecording() {
            preparing =
                controllerScope?.launch {
                    try {
                        val resolver = checkNotNull(audioResolver)
                        val source = _audioSource.value
                        val kind = if (source == AudioSource.DEMO) AudioTrackKind.DEMO else AudioTrackKind.ACCOMPANIMENT
                        when (val result = withContext(ioDispatcher) { resolver.uriFor(kind) }) {
                            is Outcome.Success -> {
                                checkNotNull(recordedAudio).prepare(result.value)
                                preparedSource = source
                                preparing = null
                                timeline?.let(::beginWithCountIn)
                            }
                            is Outcome.Failure -> _state.value = PlaybackState.Failed(result.error)
                        }
                    } catch (e: Exception) {
                        if (e is kotlinx.coroutines.CancellationException) throw e
                        _state.value = PlaybackState.Failed(AppError.AudioUnavailable(e))
                    }
                }
        }

        fun pause() {
            preparing?.cancel()
            preparing = null
            recordedAudio?.pause()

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
            audioEngine.stop()
            audioFocus?.release()
            accumulatePracticedTime()
            _state.value = PlaybackState.Paused
        }

        fun primeLeadIn() {
            if (timeline == null) return
            if (_playheadMs.value != 0L) return
            _playheadMs.value = -LEAD_IN_MS
        }

        fun seekTo(ms: Long) {
            val tl = timeline ?: return
            val clampedMs = ms.coerceIn(0, tl.durationMs)
            val wasPlaying = _state.value is PlaybackState.Playing
            if (wasPlaying) pause()
            audioEngine.allNotesOff()
            _playheadMs.value = clampedMs
            recordedAudio?.seekTo((clampedMs + trackOffsetMs).coerceAtLeast(0))
            if (wasPlaying) play()
        }

        fun setSpeed(v: Float) {
            require(v in SampleAccurateScheduler.MIN_SPEED..SampleAccurateScheduler.MAX_SPEED) {
                "变速范围 ${SampleAccurateScheduler.MIN_SPEED}–${SampleAccurateScheduler.MAX_SPEED}，收到 $v"
            }
            if (_speed.value == v) return
            val resume = _state.value is PlaybackState.Playing
            if (resume) pause()
            _speed.value = v
            recordedAudio?.setSpeed(v)
            if (resume) timeline?.let(::startPlayback)
        }

        fun setAudioSource(source: AudioSource) {
            if (_audioSource.value == source) return
            val resume = _state.value is PlaybackState.Playing
            pause()
            preparedSource = null
            recordedAudio?.stop()
            _audioSource.value = source
            if (resume) play()
        }

        fun setMode(newMode: PlaybackMode) {
            if (_mode.value != newMode) pause()
            _mode.value = newMode
        }

        fun setMetronome(on: Boolean) {
            if (_metronomeEnabled.value == on) return
            _metronomeEnabled.value = on
            reconfigure()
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

        private fun reconfigure() {
            if (_state.value is PlaybackState.Playing) {
                pause()
                timeline?.let(::startPlayback)
            }
        }

        @Suppress("ReturnCount")
        private fun startPlayback(tl: ScoreTimeline) {
            val scope = controllerScope ?: return
            if (_audioSource.value == AudioSource.SF2 && !audioEngine.hasSoundFont()) {
                _state.value =
                    PlaybackState.Failed(AppError.AudioUnavailable(IllegalStateException("请先在设置中加载 SF2 音色")))
                return
            }
            if (!isRecorded && audioFocus?.acquire { pause() } == false) {
                _state.value = PlaybackState.Failed(AppError.AudioUnavailable(IllegalStateException("无法获取音频焦点")))
                return
            }
            val engineReady = ensureEngineRunning()
            if (!engineReady) {
                audioFocus?.release()
                return
            }

            val sr = audioEngine.sampleRate()
            if (sr <= 0) {
                _state.value =
                    PlaybackState.Failed(
                        AppError.AudioUnavailable(RuntimeException("无法获取采样率")),
                    )
                return
            }

            scheduler = createScheduler(tl, sr)

            audioEngine.setSynthMode(if (_audioSource.value == AudioSource.SF2) 0 else 1)
            framesAtPlayStart = audioEngine.framesRendered()
            renderedOriginFrame = framesAtPlayStart + sr * OUTPUT_LEAD_MS / MS_PER_SECOND
            scheduledThroughFrame = renderedOriginFrame
            originPositionMs = _playheadMs.value
            if (isRecorded) {
                recordedAudio?.setSpeed(_speed.value)
                recordedAudio?.seekTo((_playheadMs.value + trackOffsetMs).coerceAtLeast(0))
            }

            lastFramesRendered = framesAtPlayStart
            practiceStartRealtime = if (_mode.value == PlaybackMode.PRACTICE) SystemClock.elapsedRealtime() else null
            _state.value = PlaybackState.Playing
            tickJob = scope.launch { runPlaybackLoop(tl) }
        }

        private fun createScheduler(
            tl: ScoreTimeline,
            sampleRate: Int,
        ): SampleAccurateScheduler =
            SampleAccurateScheduler(
                sampleRate,
                tl.notes.filter(::shouldSynthesize),
                tl.measures,
                tl.bpm,
                _metronomeEnabled.value && _mode.value == PlaybackMode.PRACTICE,
            ).also { it.seekTo(_playheadMs.value) }

        private fun shouldSynthesize(note: com.gang.piano.domain.NoteEvent): Boolean {
            val handAllowed =
                when (handMode) {
                    com.gang.piano.domain.HandMode.BOTH -> true
                    com.gang.piano.domain.HandMode.LEFT -> note.hand == com.gang.piano.domain.Hand.LEFT
                    com.gang.piano.domain.HandMode.RIGHT -> note.hand == com.gang.piano.domain.Hand.RIGHT
                }
            return handAllowed && !isRecorded && _audioSource.value != AudioSource.OFF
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

        @Suppress("TooGenericExceptionCaught") // Native output and decoder failures stop playback together.
        private suspend fun runPlaybackLoop(tl: ScoreTimeline) {
            val sched = scheduler ?: return
            val sr = audioEngine.sampleRate()
            var recordingStarted = false
            var continuePlaying = true
            try {
                while (continuePlaying && controllerScope?.isActive == true && _state.value is PlaybackState.Playing) {
                    check(audioEngine.isRunning()) { "音频输出已断开，请重新播放" }
                    val nowFrames = audioEngine.framesRendered()
                    val pos =
                        originPositionMs +
                            ((nowFrames - renderedOriginFrame).coerceAtLeast(0) * 1000.0 / sr * _speed.value).toLong()
                    recordingStarted = startRecordingIfDue(recordingStarted, nowFrames, pos)
                    recordedAudio?.error()?.let { throw it }
                    if (isRecorded && recordingStarted && recordedAudio?.interrupted() == true) {
                        pause()
                        continuePlaying = false
                    } else {
                        refreshPracticedTime()
                        val actual =
                            if (isRecorded &&
                                recordingStarted
                            ) {
                                checkNotNull(recordedAudio).positionMs() - trackOffsetMs
                            } else {
                                pos
                            }
                        _playheadMs.value = actual - (audioOffsetMs * _speed.value).toLong()
                        scheduleAhead(sched, sr, nowFrames)
                        continuePlaying = !handlePlaybackBoundary(tl, actual)
                    }
                    if (continuePlaying) delay(POLL_INTERVAL_MS)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                stopOutputs()
                _state.value = PlaybackState.Failed(AppError.AudioUnavailable(e))
            }
        }

        private fun startRecordingIfDue(
            started: Boolean,
            frame: Long,
            position: Long,
        ): Boolean {
            val reachedStart = frame >= renderedOriginFrame && position + trackOffsetMs >= 0
            if (isRecorded && !started && reachedStart) {
                recordedAudio?.play()
                return true
            }
            return started
        }

        private fun scheduleAhead(
            sched: SampleAccurateScheduler,
            sampleRate: Int,
            nowFrames: Long,
        ) {
            val end = nowFrames + sampleRate * SCHEDULE_AHEAD_MS / 1000
            if (scheduledThroughFrame < end) {
                val frames = (end - scheduledThroughFrame).toInt().coerceAtMost(sampleRate)
                val events = sched.advance(frames, _speed.value)
                if (events.isNotEmpty()) {
                    check(audioEngine.submitEventsAt(events, scheduledThroughFrame) == events.size) { "音频事件队列已满" }
                }
                scheduledThroughFrame += frames
            }
        }

        private fun handlePlaybackBoundary(
            tl: ScoreTimeline,
            position: Long,
        ): Boolean {
            val loopEnd = loopEndMs
            return when {
                loopEnd != null && position >= loopEnd -> {
                    val destination = loopStartMs ?: 0L
                    pause()
                    _playheadMs.value = destination
                    startPlayback(tl)
                    true
                }
                position >= tl.durationMs -> {
                    stopOutputs()
                    _state.value = PlaybackState.Finished
                    true
                }
                else -> false
            }
        }

        private fun stopOutputs() {
            recordedAudio?.pause()
            audioEngine.allNotesOff()
            audioEngine.stop()
            audioFocus?.release()
            accumulatePracticedTime()
        }

        private fun startCountIn(tl: ScoreTimeline) {
            val scope = controllerScope ?: return
            countInJob?.cancel()
            _playheadMs.value = -LEAD_IN_MS
            _state.value = PlaybackState.CountingIn(COUNT_IN_SECONDS, COUNT_IN_SECONDS)
            countInJob =
                scope.launch {
                    for (remaining in COUNT_IN_SECONDS - 1 downTo 1) {
                        delay(COUNT_IN_STEP_MS)

                        if (_state.value !is PlaybackState.CountingIn) return@launch
                        _state.value = PlaybackState.CountingIn(remaining, COUNT_IN_SECONDS)
                    }
                    delay(COUNT_IN_STEP_MS)
                    if (_state.value !is PlaybackState.CountingIn) return@launch
                    startPlayback(tl)
                }
        }

        private fun accumulatePracticedTime() {
            refreshPracticedTime()
            completedPracticeMs = _practicedMs.value
            practiceStartRealtime = null
        }

        private fun refreshPracticedTime() {
            val start = practiceStartRealtime ?: return
            _practicedMs.value = completedPracticeMs + (SystemClock.elapsedRealtime() - start).coerceAtLeast(0)
        }

        companion object {
            private const val OUTPUT_LEAD_MS = 40L
            private const val MS_PER_SECOND = 1000L
            private const val SCHEDULE_AHEAD_MS = 83L
            private const val POLL_INTERVAL_MS = 16L

            private const val LEAD_IN_MS = 1400L

            private const val COUNT_IN_SECONDS = 3

            private const val COUNT_IN_STEP_MS = 1000L
        }
    }
