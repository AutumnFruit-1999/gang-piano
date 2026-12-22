package com.gang.piano.ui.practice

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.Hand
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.KeyboardRange
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.effectiveBpm
import com.gang.piano.domain.audio.originalBpmInt
import com.gang.piano.domain.audio.speedForBpm
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.colors
import timber.log.Timber

@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList")
@Composable
fun PracticeScreen(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    settingsVm: SettingsViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
    onOpenScore: () -> Unit,
) {
    val timeline = libraryVm.timelineOf(score.id)
    if (timeline == null) {
        PracticeErrorPane(
            message = libraryVm.parseErrorOf(score.id) ?: "谱面未就绪",
            onBack = onBack,
            onOpenScore = onOpenScore,
        )
        return
    }

    // 进入时加载曲目到 PlaybackController（同一首曲重复进入只切模式）
    val audioResolver = remember(score.id) { LibraryAudioResolver(libraryVm, score) }
    LaunchedEffect(score.id) {
        practiceVm.loadForPractice(score.id, score.title, score.composer, timeline, audioResolver)
    }

    // 注册生命周期观察者：后台自动暂停 + 保存
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val remove = practiceVm.observeLifecycle(lifecycleOwner)
        onDispose {
            practiceVm.persistLatestSnapshot()
            remove()
        }
    }

    val saved = remember(score.id) { practiceVm.practiceStateOf(score.id) }
    val practicedBase = practiceVm.practicedBaseOf(score.id)

    // 收集 PlaybackController 状态
    val playbackState by practiceVm.controller.state.collectAsState()
    val playhead by practiceVm.controller.playheadMs.collectAsState()
    val speed by practiceVm.controller.speed.collectAsState()
    val audioSource by practiceVm.controller.audioSource.collectAsState()
    val metronomeEnabled by practiceVm.controller.metronomeEnabled.collectAsState()
    val practicedMs by practiceVm.controller.practicedMs.collectAsState()

    val playing = playbackState is PlaybackState.Playing
    val finished = playbackState is PlaybackState.Finished
    val countingIn = playbackState is PlaybackState.CountingIn
    val countInBeat = (playbackState as? PlaybackState.CountingIn)?.beat ?: 0
    val currentMeasure = timeline.measureIndexAt(playhead)

    var handMode by remember { mutableStateOf(saved.handMode) }
    LaunchedEffect(handMode) { practiceVm.controller.setHandMode(handMode) }
    LaunchedEffect(settingsVm.settings.audioOffsetMs, score.audio.offsetMs) {
        practiceVm.controller.setOffsets(settingsVm.settings.audioOffsetMs, score.audio.offsetMs)
    }

    var rangeMode by remember { mutableStateOf(saved.keyboardRange) }
    var customLow by remember { mutableStateOf(timeline.lowestMidi - 2) }
    var customHigh by remember { mutableStateOf(timeline.highestMidi + 2) }
    var fingeringVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.fingering else settingsVm.settings.fingeringDefault)
    }
    var pedalVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.pedal else settingsVm.settings.pedalDefault)
    }
    val handColors =
        remember(settingsVm.settings.handColorScheme) { settingsVm.settings.handColorScheme.colors }
    var panelExpanded by remember { mutableStateOf(false) }
    var fullscreen by remember { mutableStateOf(false) }
    var loopA by remember { mutableStateOf(saved.loopStart.takeIf { it >= 0 }) }
    var loopB by remember { mutableStateOf(saved.loopEnd.takeIf { it >= 0 }) }
    var loopPickerOpen by remember { mutableStateOf(false) }

    // 应用保存的设置到 controller
    LaunchedEffect(score.id) {
        practiceVm.controller.setSpeed(saved.speed)
        val source = if (saved.hasRecord) saved.audioSource else settingsVm.settings.defaultAudio
        practiceVm.controller.setAudioSource(source)
        practiceVm.controller.setMetronome(saved.metronome)
        // 跟练页开启固定 3 秒预备拍：仅在本页生效，离开时在 DisposableEffect 中复原
        practiceVm.controller.setCountIn(true)
        if (saved.hasLoop) practiceVm.setLoop(timeline, saved.loopStart, saved.loopEnd)
    }

    DisposableEffect(Unit) {
        onDispose { practiceVm.controller.setCountIn(false) }
    }

    // 每次状态变化更新 VM 快照（落盘由 VM 在三个触发点统一处理）
    LaunchedEffect(
        currentMeasure,
        playhead,
        speed,
        practicedMs,
        metronomeEnabled,
        handMode,
        audioSource,
        rangeMode,
        fingeringVisible,
        pedalVisible,
        loopA,
        loopB,
    ) {
        practiceVm.updateSnapshot(
            score.id,
            PracticeState(
                lastMeasure = currentMeasure,
                playheadMs = playhead,
                practicedMs = practicedBase + practicedMs,
                speed = speed,
                handMode = handMode,
                audioSource = audioSource,
                metronome = metronomeEnabled,
                keyboardRange = rangeMode,
                fingering = fingeringVisible,
                pedal = pedalVisible,
                loopStart = loopA ?: -1,
                loopEnd = loopB ?: -1,
            ),
        )
    }

    // 暂停时也落一次盘
    var playedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (playing) {
            playedOnce = true
        } else if (playedOnce) {
            practiceVm.persistLatestSnapshot()
        }
    }

    val low =
        when (rangeMode) {
            KeyboardRange.FULL -> 21
            KeyboardRange.AUTO -> autoLowestKey(timeline.lowestMidi)
            KeyboardRange.CUSTOM -> customLow
        }.coerceIn(21, 102)

    val high =
        when (rangeMode) {
            KeyboardRange.FULL -> 108
            KeyboardRange.AUTO -> timeline.highestMidi + 1
            KeyboardRange.CUSTOM -> customHigh
        }.coerceIn(low + 6, 108)

    // 单次遍历替代两次 filter + map + toSet，每帧少 2 次堆分配
    val sounding = timeline.notesSoundingAt(playhead)
    val leftMidis = remember { mutableSetOf<Int>() }
    val rightMidis = remember { mutableSetOf<Int>() }
    leftMidis.clear()
    rightMidis.clear()
    for (note in sounding) {
        when {
            note.hand == Hand.LEFT && handMode != HandMode.RIGHT -> leftMidis.add(note.midi)
            note.hand == Hand.RIGHT && handMode != HandMode.LEFT -> rightMidis.add(note.midi)
        }
    }
    val activeLeft: Set<Int> = leftMidis
    val activeRight: Set<Int> = rightMidis

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val isPortrait = maxHeight > maxWidth
        val keyboardHeight = if (isPortrait) PracticeMetrics.KeyboardPortrait else KeyboardHeight
        Column(Modifier.fillMaxSize()) {
            if (playbackState is PlaybackState.Failed) {
                androidx.compose.material3.Text(
                    "音频播放失败，请检查音轨或切换合成音色后重试。",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (!fullscreen) {
                PracticeTools(
                    handMode,
                    audioSource,
                    metronomeEnabled,
                    loopA != null && loopB != null,
                    onHand = { handMode = it },
                    onSource = { practiceVm.controller.setAudioSource(it) },
                    onMetronome = { practiceVm.controller.setMetronome(it) },
                    onLoop = {
                        loopPickerOpen =
                            !loopPickerOpen
                    },
                )
                if (loopPickerOpen) {
                    LoopRangePicker(loopA, loopB, timeline.measures.size, onLoopChange = { a, b ->
                        loopA = a
                        loopB = b
                        practiceVm.setLoop(timeline, a, b)
                    })
                }
                TopStatusBar(
                    title = score.title,
                    currentMeasure = currentMeasure,
                    totalMeasures = timeline.measures.size,
                    playheadMs = playhead,
                    durationMs = timeline.durationMs,
                    onBack = onBack,
                    onSeek = { practiceVm.controller.seekTo(it) },
                )
                PracticeProgress(
                    playheadMs = playhead,
                    durationMs = timeline.durationMs,
                    totalMeasures = timeline.measures.size,
                    lastPracticedMeasure = saved.lastMeasure,
                    onSeek = { practiceVm.controller.seekTo(it) },
                )
            }

            if (panelExpanded) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    modifier = Modifier.fillMaxWidth().height(PracticeMetrics.ScorePanel),
                ) {
                    com.gang.piano.ui.score.ScoreWebView(
                        xml = libraryVm.scoreXmlOf(score),
                        currentMeasure = currentMeasure,
                        handMode = handMode,
                        fingeringVisible = fingeringVisible,
                        pedalVisible = pedalVisible,
                        dark = false,
                        zoom = 0.86f,
                        onReady = { count ->
                            Timber.i("OSMD 渲染完成，可高亮小节数 = $count")
                        },
                        onError = { Timber.e("OSMD 渲染失败：$it") },
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                FallingNotes(
                    timeline = timeline,
                    playheadMs = playhead,
                    keyboardLow = low,
                    keyboardHigh = high,
                    handMode = handMode,
                    fingeringVisible = fingeringVisible,
                    handColors = handColors,
                    modifier = Modifier.fillMaxSize(),
                )
                if (countingIn && countInBeat > 0) {
                    CountInOverlay(beat = countInBeat)
                }
                if (finished) {
                    FinishedOverlay(
                        durationMs = timeline.durationMs,
                        reachedMeasure = currentMeasure + 1,
                        onAgain = { practiceVm.restart() },
                        onBack = onBack,
                    )
                }
            }

            if (pedalVisible && timeline.hasPedal) {
                val pedalSegment = timeline.pedalSegmentAt(playhead)
                val pedalProgress =
                    pedalSegment?.let {
                        (playhead - it.startMs).toFloat() / (it.endMs - it.startMs).coerceAtLeast(1L)
                    } ?: 0f
                PedalIndicator(
                    down = pedalSegment != null,
                    progress = pedalProgress.coerceIn(0f, 1f),
                )
            }

            PianoKeyboard(
                low = low,
                high = high,
                activeLeft = activeLeft,
                activeRight = activeRight,
                handColors = handColors,
                modifier = Modifier.fillMaxWidth().height(keyboardHeight),
            )

            var morePanelOpen by remember { mutableStateOf(false) }

            if (!fullscreen) {
                PracticeControlBar(
                    playing = playing,
                    bpm = effectiveBpm(timeline.bpm, speed),
                    originalBpm = originalBpmInt(timeline.bpm),
                    onTogglePlay = { practiceVm.togglePlay() },
                    onRestart = { practiceVm.restart() },
                    onBpmChange = {
                        practiceVm.controller.setSpeed(speedForBpm(timeline.bpm, it))
                    },
                    onMoreClick = { morePanelOpen = true },
                )
            } else {
                FloatingPlayButton(
                    playing = playing,
                    onToggle = { practiceVm.togglePlay() },
                    onExitFullscreen = { fullscreen = false },
                )
            }

            if (morePanelOpen) {
                PracticeMorePanel(
                    audioSource = audioSource,
                    onAudioSource = { practiceVm.controller.setAudioSource(it) },
                    handMode = handMode,
                    onHandMode = { handMode = it },
                    rangeMode = rangeMode,
                    onRangeMode = { rangeMode = it },
                    fingeringVisible = fingeringVisible,
                    onFingering = { fingeringVisible = it },
                    pedalVisible = pedalVisible,
                    onPedal = { pedalVisible = it },
                    panelExpanded = panelExpanded,
                    onTogglePanel = { panelExpanded = !panelExpanded },
                    loopA = loopA,
                    loopB = loopB,
                    onLoopPickerToggle = { loopPickerOpen = !loopPickerOpen },
                    fullscreen = fullscreen,
                    onToggleFullscreen = { fullscreen = !fullscreen },
                    onOpenScore = onOpenScore,
                    onDismiss = { morePanelOpen = false },
                )
            }
        }
    }
}
