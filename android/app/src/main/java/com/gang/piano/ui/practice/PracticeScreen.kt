package com.gang.piano.ui.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gang.piano.data.PracticeState
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.Hand
import com.gang.piano.ui.AppViewModel
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.playback.AudioSource
import com.gang.piano.ui.playback.HandMode
import com.gang.piano.ui.playback.KeyboardRange
import com.gang.piano.ui.playback.PlaybackEngine
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.RightHandColor

@Composable
fun PracticeScreen(
    vm: AppViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
    onOpenScore: () -> Unit
) {
    val timeline = vm.timelineOf(score.id)
    if (timeline == null) {
        PracticeErrorPane(
            message = vm.parseErrorOf(score.id) ?: "谱面未就绪",
            onBack = onBack,
            onOpenScore = onOpenScore
        )
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // 进入时先取一次本地记录：设置按上次的样子恢复，进度只用于展示
    val saved = remember(score.id) { vm.practiceStateOf(score.id) }
    val practicedBase = saved.practicedMs

    val engine = remember(score.id) {
        PlaybackEngine(
            context = context,
            timeline = timeline,
            uriForKind = { kind -> vm.audioUriOf(score, kind) },
            scope = scope
        )
    }

    var handMode by remember { mutableStateOf(HandMode.valueOf(saved.handKey.uppercase())) }
    var rangeMode by remember {
        mutableStateOf(
            runCatching { KeyboardRange.valueOf(saved.keyboardRangeKey.uppercase()) }
                .getOrDefault(KeyboardRange.AUTO)
        )
    }
    var customLow by remember { mutableStateOf(timeline.lowestMidi - 2) }
    var customHigh by remember { mutableStateOf(timeline.highestMidi + 2) }
    var fingeringVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.fingering else vm.settings.fingeringDefault)
    }
    var pedalVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.pedal else vm.settings.pedalDefault)
    }
    var panelExpanded by remember { mutableStateOf(true) }
    var fullscreen by remember { mutableStateOf(false) }
    var loopA by remember { mutableStateOf(saved.loopStart.takeIf { it >= 0 }) }
    var loopB by remember { mutableStateOf(saved.loopEnd.takeIf { it >= 0 }) }

    /**
     * 保存闭包每次重组都刷新，onDispose 里读到的才是最新值——
     * 如果直接把变量写进 DisposableEffect 的闭包，拿到的会是首次组合的旧值。
     */
    val saveNow = remember { mutableStateOf<() -> Unit>({}) }
    saveNow.value = {
        vm.savePracticeState(
            score.id,
            PracticeState(
                lastMeasure = engine.currentMeasureIndex,
                playheadMs = engine.playheadMs,
                practicedMs = practicedBase + engine.practicedMs,
                speed = engine.speed,
                handKey = handMode.name.lowercase(),
                audioSourceKey = engine.audioSource.key,
                metronome = engine.metronomeEnabled,
                keyboardRangeKey = rangeMode.name.lowercase(),
                fingering = fingeringVisible,
                pedal = pedalVisible,
                loopStart = loopA ?: -1,
                loopEnd = loopB ?: -1
            )
        )
    }

    DisposableEffect(engine) {
        onDispose {
            saveNow.value()
            engine.release()
        }
    }

    // 暂停时也落一次盘：用户可能直接清后台，不能只等 onDispose
    var playedOnce by remember { mutableStateOf(false) }
    LaunchedEffect(engine.playing) {
        if (engine.playing) playedOnce = true else if (playedOnce) saveNow.value()
    }

    LaunchedEffect(engine) {
        engine.updateSpeed(saved.speed)
        val audioKey = if (saved.hasRecord) saved.audioSourceKey else vm.settings.defaultAudio
        engine.switchAudioSource(
            when (audioKey) {
                "accompaniment" -> AudioSource.ACCOMPANIMENT
                "off" -> AudioSource.OFF
                else -> AudioSource.DEMO
            }
        )
        engine.setMetronome(saved.metronome)
        engine.applyAudioOffset(vm.settings.audioOffsetMs)
        if (saved.hasLoop) engine.setLoop(saved.loopStart, saved.loopEnd)
    }

    val low = when (rangeMode) {
        KeyboardRange.FULL -> 21
        KeyboardRange.AUTO -> timeline.lowestMidi - 1
        KeyboardRange.CUSTOM -> customLow
    }.coerceIn(21, 108)

    val high = when (rangeMode) {
        KeyboardRange.FULL -> 108
        KeyboardRange.AUTO -> timeline.highestMidi + 1
        KeyboardRange.CUSTOM -> customHigh
    }.coerceIn(low + 6, 108)

    val playhead = engine.playheadMs
    val currentMeasure = engine.currentMeasureIndex
    val sounding = timeline.notesSoundingAt(playhead)
    // 分手模式下，非当前手的琴键也不再高亮，和下落区的淡出保持一致
    val activeLeft = if (handMode == HandMode.RIGHT) emptySet()
    else sounding.filter { it.hand == Hand.LEFT }.map { it.midi }.toSet()
    val activeRight = if (handMode == HandMode.LEFT) emptySet()
    else sounding.filter { it.hand == Hand.RIGHT }.map { it.midi }.toSet()

    Column(Modifier.fillMaxSize()) {
        if (!fullscreen) {
            TopStatusBar(
                title = score.title,
                currentMeasure = currentMeasure,
                totalMeasures = timeline.measures.size,
                playheadMs = playhead,
                durationMs = timeline.durationMs,
                onBack = onBack,
                onSeek = { engine.seekTo(it) }
            )
        }

        if (panelExpanded) {
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
                modifier = Modifier.fillMaxWidth().height(212.dp)
            ) {
                com.gang.piano.ui.score.ScoreWebView(
                    xml = vm.scoreXmlOf(score),
                    currentMeasure = currentMeasure,
                    fingeringVisible = fingeringVisible,
                    pedalVisible = pedalVisible,
                    dark = false,
                    zoom = 0.86f,
                    onReady = { count ->
                        android.util.Log.i("ScoreSync", "OSMD 渲染完成，可高亮小节数 = $count")
                    },
                    onError = { android.util.Log.e("ScoreSync", "OSMD 渲染失败：$it") },
                    modifier = Modifier.fillMaxSize()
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
                modifier = Modifier.fillMaxSize()
            )
            if (engine.finished) {
                FinishedOverlay(
                    durationMs = timeline.durationMs,
                    reachedMeasure = currentMeasure + 1,
                    onAgain = { engine.restart() },
                    onBack = onBack
                )
            }
        }

        PianoKeyboard(
            low = low,
            high = high,
            activeLeft = activeLeft,
            activeRight = activeRight,
            modifier = Modifier.fillMaxWidth().height(KeyboardHeight)
        )

        if (!fullscreen) {
            ControlBar(
                engine = engine,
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
                onLoopChange = { a, b ->
                    loopA = a
                    loopB = b
                    engine.setLoop(a, b)
                },
                onOpenScore = onOpenScore,
                fullscreen = fullscreen,
                onToggleFullscreen = { fullscreen = !fullscreen },
                measureCount = timeline.measures.size
            )
        } else {
            FloatingPlayButton(
                playing = engine.playing,
                onToggle = { engine.togglePlay() },
                onExitFullscreen = { fullscreen = false }
            )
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
    onSeek: (Long) -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(16.dp))
            Text(
                "第 ${currentMeasure + 1} / $totalMeasures 小节",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.width(16.dp))
            Text(
                "${formatMs(playheadMs)} / ${formatMs(durationMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Slider(
                value = playheadMs.toFloat(),
                onValueChange = { onSeek(it.toLong()) },
                valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
                modifier = Modifier.weight(1f).padding(horizontal = 16.dp)
            )
        }
    }
}

@Composable
private fun ControlBar(
    engine: PlaybackEngine,
    handMode: HandMode,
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
    measureCount: Int
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            IconButton(onClick = { engine.togglePlay() }) {
                Icon(
                    if (engine.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (engine.playing) "暂停" else "播放",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            IconButton(onClick = { engine.restart() }) {
                Icon(Icons.Filled.Replay, contentDescription = "重开")
            }

            Text(
                "速度 ${"%.1f".format(engine.speed)}x",
                style = MaterialTheme.typography.bodyMedium
            )
            Slider(
                value = engine.speed,
                onValueChange = { engine.updateSpeed(it) },
                valueRange = 0.5f..1.0f,
                steps = 4,
                modifier = Modifier.width(150.dp)
            )

            FilterChip(
                selected = engine.metronomeEnabled,
                onClick = { engine.setMetronome(!engine.metronomeEnabled) },
                label = { Text("节拍器") }
            )

            HandMode.entries.forEach { mode ->
                FilterChip(
                    selected = handMode == mode,
                    onClick = { onHandMode(mode) },
                    label = { Text(mode.label) }
                )
            }

            AudioSource.entries.forEach { source ->
                FilterChip(
                    selected = engine.audioSource == source,
                    onClick = { engine.switchAudioSource(source) },
                    label = { Text(source.label) }
                )
            }

            // AB 循环：A 从当前小节开始，B 取下一小节
            TextButton(onClick = {
                val a = engine.currentMeasureIndex
                val b = (a + 4).coerceAtMost(measureCount - 1)
                if (a < b) onLoopChange(a, b) else onLoopChange(null, null)
            }) {
                Text(
                    if (loopA != null && loopB != null) "AB ${loopA + 1}-${loopB + 1}" else "设 AB 循环"
                )
            }

            KeyboardRange.entries.forEach { mode ->
                FilterChip(
                    selected = rangeMode == mode,
                    onClick = { onRangeMode(mode) },
                    label = { Text(mode.label) }
                )
            }

            FilterChip(
                selected = fingeringVisible,
                onClick = { onFingering(!fingeringVisible) },
                label = { Text("指法") }
            )
            FilterChip(
                selected = pedalVisible,
                onClick = { onPedal(!pedalVisible) },
                label = { Text("踏板") }
            )
            FilterChip(
                selected = panelExpanded,
                onClick = onTogglePanel,
                label = { Text("谱面") }
            )
            TextButton(onClick = onOpenScore) { Text("五线谱") }

            IconButton(onClick = onToggleFullscreen) {
                Icon(
                    if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    contentDescription = "全屏"
                )
            }
        }
    }
}

@Composable
private fun FloatingPlayButton(
    playing: Boolean,
    onToggle: () -> Unit,
    onExitFullscreen: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onToggle) {
            Icon(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
        }
        Spacer(Modifier.width(16.dp))
        TextButton(onClick = onExitFullscreen) { Text("退出全屏") }
    }
}

@Composable
private fun FinishedOverlay(
    durationMs: Long,
    reachedMeasure: Int,
    onAgain: () -> Unit,
    onBack: () -> Unit
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
        ) {
            Column(
                Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("练习完成", style = MaterialTheme.typography.headlineMedium)
                Spacer(Modifier.height(8.dp))
                Text(
                    "练习时长 ${formatMs(durationMs)} · 到达第 $reachedMeasure 小节",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(20.dp))
                Row {
                    TextButton(onClick = onAgain) { Text("再练一次") }
                    Spacer(Modifier.width(12.dp))
                    TextButton(onClick = onBack) { Text("返回详情") }
                }
            }
        }
    }
}

@Composable
private fun PracticeErrorPane(message: String, onBack: () -> Unit, onOpenScore: () -> Unit) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("无法进入跟练", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(20.dp))
            Row {
                TextButton(onClick = onOpenScore) { Text("改看五线谱") }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onBack) { Text("返回") }
            }
        }
    }
}
