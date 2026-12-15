package com.gang.piano.ui.practice

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.R
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.Hand
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.KeyboardRange
import com.gang.piano.domain.PianoLayout
import com.gang.piano.domain.PracticeState
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.Space
import com.gang.piano.ui.theme.colors
import timber.log.Timber
import java.util.Locale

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
        practiceVm.loadForPractice(score.id, timeline, audioResolver)
    }

    // 注册生命周期观察者：后台自动暂停 + 保存
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        practiceVm.observeLifecycle(lifecycleOwner)
    }

    val saved = remember(score.id) { practiceVm.practiceStateOf(score.id) }
    val practicedBase = saved.practicedMs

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

    // 应用保存的设置到 controller
    LaunchedEffect(score.id) {
        practiceVm.controller.setSpeed(saved.speed)
        val source = if (saved.hasRecord) saved.audioSource else settingsVm.settings.defaultAudio
        practiceVm.controller.setAudioSource(source)
        practiceVm.controller.setMetronome(saved.metronome)
        if (saved.hasLoop) practiceVm.setLoop(timeline, saved.loopStart, saved.loopEnd)
    }

    // 每次状态变化更新 VM 快照（落盘由 VM 在三个触发点统一处理）
    LaunchedEffect(
        currentMeasure,
        playhead,
        speed,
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
        }.coerceIn(21, 108)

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
        Column(Modifier.fillMaxSize()) {
            if (!fullscreen) {
                if (isPortrait) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            "建议横屏使用，以获得更好的跟练体验",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.xs),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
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
            }

            if (panelExpanded) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                    modifier = Modifier.fillMaxWidth().height(PracticeMetrics.ScorePanel),
                ) {
                    com.gang.piano.ui.score.ScoreWebView(
                        xml = libraryVm.scoreXmlOf(score),
                        currentMeasure = currentMeasure,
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
                modifier = Modifier.fillMaxWidth().height(KeyboardHeight),
            )

            if (!fullscreen) {
                ControlBar(
                    playing = playing,
                    speed = speed,
                    audioSource = audioSource,
                    handMode = handMode,
                    onTogglePlay = { practiceVm.togglePlay() },
                    onRestart = { practiceVm.restart() },
                    onSpeedChange = { practiceVm.controller.setSpeed(it) },
                    onAudioSource = { practiceVm.controller.setAudioSource(it) },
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
                    onLoopChange = { a, b ->
                        loopA = a
                        loopB = b
                        practiceVm.setLoop(timeline, a, b)
                    },
                    onOpenScore = onOpenScore,
                    fullscreen = fullscreen,
                    onToggleFullscreen = { fullscreen = !fullscreen },
                    measureCount = timeline.measures.size,
                )
            } else {
                FloatingPlayButton(
                    playing = playing,
                    onToggle = { practiceVm.togglePlay() },
                    onExitFullscreen = { fullscreen = false },
                )
            }
        }
    }
}

@Composable
private fun TopStatusBar(
    title: String,
    currentMeasure: Int,
    totalMeasures: Int,
    playheadMs: Long,
    durationMs: Long,
    onBack: () -> Unit,
    onSeek: (Long) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(Space.lg))
            Text(
                stringResource(R.string.practice_measure_progress, currentMeasure + 1, totalMeasures),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(Space.lg))
            Text(
                "${formatMs(playheadMs)} / ${formatMs(durationMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            GangSlider(
                value = playheadMs.toFloat(),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                modifier = Modifier.weight(1f).padding(horizontal = Space.lg),
            )
        }
    }
}

@Suppress("LongParameterList", "LongMethod")
@Composable
private fun ControlBar(
    playing: Boolean,
    speed: Float,
    audioSource: AudioSource,
    handMode: HandMode,
    onTogglePlay: () -> Unit,
    onRestart: () -> Unit,
    onSpeedChange: (Float) -> Unit,
    onAudioSource: (AudioSource) -> Unit,
    onHandMode: (HandMode) -> Unit,
    rangeMode: KeyboardRange,
    onRangeMode: (KeyboardRange) -> Unit,
    fingeringVisible: Boolean,
    onFingering: (Boolean) -> Unit,
    pedalVisible: Boolean,
    onPedal: (Boolean) -> Unit,
    panelExpanded: Boolean,
    onTogglePanel: () -> Unit,
    loopA: Int?,
    loopB: Int?,
    onLoopChange: (Int?, Int?) -> Unit,
    onOpenScore: () -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    measureCount: Int,
) {
    var moreOpen by remember { mutableStateOf(false) }
    var loopDialogOpen by remember { mutableStateOf(false) }

    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, shadowElevation = 2.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(PracticeMetrics.ControlBar)
                .padding(horizontal = Space.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.sm),
        ) {
            FilledIconButton(
                onClick = onTogglePlay,
                modifier = Modifier.size(PracticeMetrics.PlayButton),
                colors =
                    IconButtonDefaults.filledIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
            ) {
                Icon(
                    imageVector = if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription =
                        stringResource(
                            if (playing) R.string.practice_pause else R.string.practice_play,
                        ),
                    modifier = Modifier.size(30.dp),
                )
            }

            IconButton(onClick = onRestart) {
                Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.cd_replay))
            }

            GangSlider(
                value = speed,
                onValueChange = onSpeedChange,
                label = stringResource(R.string.practice_speed_format, String.format(Locale.US, "%.1f", speed)),
                valueRange = 0.5f..1.0f,
                steps = 9,
                modifier = Modifier.width(130.dp),
            )

            ControlDivider()

            HandMode.entries.forEach { mode ->
                FilterChip(
                    selected = handMode == mode,
                    onClick = { onHandMode(mode) },
                    label = { Text(mode.label) },
                )
            }

            Spacer(Modifier.weight(1f))

            Box {
                OutlinedButton(
                    onClick = { moreOpen = true },
                    contentPadding = PaddingValues(horizontal = Space.md, vertical = 0.dp),
                    modifier = Modifier.height(40.dp),
                ) {
                    Icon(Icons.Filled.MoreVert, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(Space.xs))
                    Text("更多")
                }

                DropdownMenu(
                    expanded = moreOpen,
                    onDismissRequest = { moreOpen = false },
                    containerColor = MaterialTheme.colorScheme.surface,
                ) {
                    Text(
                        "音源",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Space.lg, vertical = Space.xs),
                    )
                    AudioSource.entries.forEach { source ->
                        MenuToggle(source.label, audioSource == source) {
                            onAudioSource(source)
                            moreOpen = false
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = Space.xs))
                    MenuToggle("指法", fingeringVisible) { onFingering(!fingeringVisible) }
                    MenuToggle("踏板", pedalVisible) { onPedal(!pedalVisible) }
                    MenuToggle("谱面", panelExpanded) {
                        onTogglePanel()
                        moreOpen = false
                    }
                    HorizontalDivider(Modifier.padding(vertical = Space.xs))
                    if (loopA != null && loopB != null) {
                        MenuToggle("取消 AB 循环 ${loopA + 1}-${loopB + 1}", true) {
                            onLoopChange(null, null)
                            moreOpen = false
                        }
                    }
                    DropdownMenuItem(
                        text = { Text(if (loopA != null) "修改 AB 循环范围…" else "设 AB 循环…") },
                        onClick = {
                            moreOpen = false
                            loopDialogOpen = true
                        },
                    )
                    HorizontalDivider(Modifier.padding(vertical = Space.xs))
                    KeyboardRange.entries.forEach { mode ->
                        MenuToggle(mode.label, rangeMode == mode) {
                            onRangeMode(mode)
                            moreOpen = false
                        }
                    }
                    HorizontalDivider(Modifier.padding(vertical = Space.xs))
                    DropdownMenuItem(
                        text = { Text("五线谱页") },
                        onClick = {
                            moreOpen = false
                            onOpenScore()
                        },
                    )
                }
            }

            IconButton(onClick = onToggleFullscreen) {
                Icon(
                    if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription =
                        stringResource(
                            if (fullscreen) R.string.practice_exit_fullscreen else R.string.practice_fullscreen,
                        ),
                )
            }
        }
    }

    if (loopDialogOpen) {
        LoopRangeDialog(
            currentA = loopA,
            currentB = loopB,
            measureCount = measureCount,
            onConfirm = { a, b ->
                onLoopChange(a, b)
                loopDialogOpen = false
            },
            onDismiss = { loopDialogOpen = false },
        )
    }
}

@Composable
private fun ControlDivider() {
    VerticalDivider(
        Modifier.height(26.dp).padding(horizontal = Space.xs),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

@Composable
private fun LoopRangeDialog(
    currentA: Int?,
    currentB: Int?,
    measureCount: Int,
    onConfirm: (Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var startText by remember { mutableStateOf((currentA?.plus(1) ?: 1).toString()) }
    var endText by remember { mutableStateOf((currentB?.plus(1) ?: measureCount.coerceAtLeast(2)).toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("AB 循环范围") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                Text("选择循环的起始和结束小节（1-$measureCount）", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                    OutlinedTextField(
                        value = startText,
                        onValueChange = { startText = it.filter(Char::isDigit).take(4) },
                        label = { Text("起始") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = endText,
                        onValueChange = { endText = it.filter(Char::isDigit).take(4) },
                        label = { Text("结束") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val a = (startText.toIntOrNull() ?: 1).coerceIn(1, measureCount) - 1
                val b = (endText.toIntOrNull() ?: measureCount).coerceIn(1, measureCount) - 1
                if (a < b) onConfirm(a, b)
            }) { Text("确定") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun MenuToggle(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        trailingIcon = {
            if (checked) {
                Icon(
                    Icons.Filled.Check,
                    contentDescription = stringResource(R.string.cd_check_enabled),
                    modifier = Modifier.size(20.dp),
                )
            }
        },
    )
}

@Composable
private fun FloatingPlayButton(
    playing: Boolean,
    onToggle: () -> Unit,
    onExitFullscreen: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(Space.md),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onToggle) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp),
            )
        }
        Spacer(Modifier.width(Space.lg))
        TextButton(onClick = onExitFullscreen) { Text("退出全屏") }
    }
}

/** 预备拍视觉倒计时：在落键区中央显示跳动的数字。 */
@Composable
private fun CountInOverlay(beat: Int) {
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(200),
        label = "countScale",
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = "$beat",
            style =
                MaterialTheme.typography.displaySmall.copy(
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Bold,
                ),
            color = MaterialTheme.colorScheme.onPrimary,
            modifier =
                Modifier.graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                },
        )
    }
}

@Composable
private fun FinishedOverlay(
    durationMs: Long,
    reachedMeasure: Int,
    onAgain: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.55f)),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shape =
                androidx.compose.foundation.shape
                    .RoundedCornerShape(20.dp),
        ) {
            Column(
                Modifier.padding(Space.xxl),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("练习完成", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(Space.sm))
                Text(
                    "练习时长 ${formatMs(durationMs)} · 到达第 $reachedMeasure 小节",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.xl))
                Row {
                    TextButton(onClick = onAgain) { Text("再练一次") }
                    Spacer(Modifier.width(Space.md))
                    TextButton(onClick = onBack) { Text("返回详情") }
                }
            }
        }
    }
}

@Composable
private fun PracticeErrorPane(
    message: String,
    onBack: () -> Unit,
    onOpenScore: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("无法进入跟练", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(Space.sm))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.xl))
            Row {
                TextButton(onClick = onOpenScore) { Text("改看五线谱") }
                Spacer(Modifier.width(Space.md))
                TextButton(onClick = onBack) { Text("返回") }
            }
        }
    }
}

/**
 * 踏板动画提示：踩下时平滑放大、变色，并用一条进度条走完当前踏板区间；
 * 松开时回弹变淡。状态切换都走 120ms 补间，不会硬跳。
 */
@Composable
private fun PedalIndicator(
    down: Boolean,
    progress: Float,
) {
    val scale by animateFloatAsState(
        targetValue = if (down) 1f else 0.88f,
        animationSpec = tween(120),
        label = "pedalScale",
    )
    val background by animateColorAsState(
        targetValue =
            if (down) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        animationSpec = tween(120),
        label = "pedalColor",
    )
    val foreground by animateColorAsState(
        targetValue =
            if (down) {
                MaterialTheme.colorScheme.onPrimary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        animationSpec = tween(120),
        label = "pedalText",
    )

    Column(
        modifier =
            Modifier
                .padding(start = Space.sm, bottom = Space.xs)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    transformOrigin =
                        androidx.compose.ui.graphics
                            .TransformOrigin(0f, 1f)
                },
    ) {
        Surface(color = background, shape = MaterialTheme.shapes.small) {
            Text(
                text = if (down) "Ped  ▼" else "Ped",
                color = foreground,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
            )
        }
        if (down) {
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.width(56.dp).height(2.dp),
            )
        }
    }
}

/**
 * 曲目音域模式的键盘下限：从最低音下面一个音开始，但必须落在白键上。
 * 否则键盘最左边就是一个黑键，它的基准白键被排除在范围外，会贴到屏幕边缘。
 */
private fun autoLowestKey(lowestMidi: Int): Int {
    var low = lowestMidi - 1
    while (low > 21 && !PianoLayout.isWhiteKey(low)) low--
    return low
}
