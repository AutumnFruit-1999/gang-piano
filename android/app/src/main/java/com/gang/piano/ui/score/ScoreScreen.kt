package com.gang.piano.ui.score

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.effectiveBpm
import com.gang.piano.domain.audio.originalBpmInt
import com.gang.piano.domain.audio.speedForBpm
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
import com.gang.piano.ui.practice.LoopRangePicker
import com.gang.piano.ui.practice.PracticeTools
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.Space

@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun ScoreScreen(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    settingsVm: SettingsViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
) {
    val timeline = libraryVm.timelineOf(score.id)
    if (timeline == null) {
        ScoreErrorPane(message = libraryVm.parseErrorOf(score.id) ?: "解析失败", onBack = onBack)
        return
    }

    val audioResolver = remember(score.id) { LibraryAudioResolver(libraryVm, score) }
    LaunchedEffect(score.id) {
        practiceVm.loadForScore(score.id, score.title, score.composer, timeline, audioResolver)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val remove = practiceVm.observeLifecycle(lifecycleOwner)
        onDispose {
            practiceVm.persistLatestSnapshot()
            remove()
        }
    }

    val playbackState by practiceVm.controller.state.collectAsState()
    val playhead by practiceVm.controller.playheadMs.collectAsState()
    val speed by practiceVm.controller.speed.collectAsState()
    val audioSource by practiceVm.controller.audioSource.collectAsState()
    val metronome by practiceVm.controller.metronomeEnabled.collectAsState()

    val playing = playbackState is PlaybackState.Playing
    val currentMeasure = timeline.measureIndexAt(playhead)

    var dark by remember { mutableStateOf(false) }
    var zoom by remember { mutableFloatStateOf(0.9f) }
    val saved = remember(score.id) { practiceVm.practiceStateOf(score.id) }
    var fingeringVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.fingering else settingsVm.settings.fingeringDefault)
    }
    var pedalVisible by remember {
        mutableStateOf(if (saved.hasRecord) saved.pedal else settingsVm.settings.pedalDefault)
    }
    var handMode by remember { mutableStateOf(saved.handMode) }
    var loopA by remember { mutableStateOf(saved.loopStart.takeIf { it >= 0 }) }
    var loopB by remember { mutableStateOf(saved.loopEnd.takeIf { it >= 0 }) }
    var loopPickerOpen by remember { mutableStateOf(false) }
    LaunchedEffect(score.id) { practiceVm.setLoop(timeline, loopA, loopB) }
    LaunchedEffect(playhead, speed, audioSource, handMode, metronome, fingeringVisible, pedalVisible, loopA, loopB) {
        practiceVm.updateSnapshot(
            score.id,
            saved.copy(
                lastMeasure = currentMeasure,
                playheadMs = playhead,
                speed = speed,
                audioSource = audioSource,
                handMode = handMode,
                metronome = metronome,
                fingering = fingeringVisible,
                pedal = pedalVisible,
                loopStart = loopA ?: -1,
                loopEnd = loopB ?: -1,
            ),
        )
    }
    LaunchedEffect(playing) { if (!playing) practiceVm.persistLatestSnapshot() }
    LaunchedEffect(handMode) { practiceVm.controller.setHandMode(handMode) }
    LaunchedEffect(settingsVm.settings.audioOffsetMs, score.audio.offsetMs) {
        practiceVm.controller.setOffsets(settingsVm.settings.audioOffsetMs, score.audio.offsetMs)
    }

    var doublePage by remember { mutableStateOf(false) }
    var rendering by remember { mutableStateOf(true) }
    var renderError by remember { mutableStateOf<String?>(null) }
    var morePanelOpen by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        // 顶栏：标题 + 缩放 + 明暗
        ScoreTopBar(
            title = score.title,
            onZoomOut = { zoom = (zoom - 0.1f).coerceAtLeast(0.5f) },
            onZoomIn = { zoom = (zoom + 0.1f).coerceAtMost(2.0f) },
            dark = dark,
            onToggleDark = { dark = !dark },
        )

        PracticeTools(
            handMode,
            audioSource,
            metronome,
            loopA != null && loopB != null,
            onHand = { handMode = it },
            onSource = { practiceVm.controller.setAudioSource(it) },
            onMetronome = { practiceVm.controller.setMetronome(it) },
            onLoop = { loopPickerOpen = !loopPickerOpen },
        )
        if (loopPickerOpen) {
            LoopRangePicker(loopA, loopB, timeline.measures.size, onLoopChange = { a, b ->
                loopA = a
                loopB = b
                practiceVm.setLoop(timeline, a, b)
            })
        }
        if (playbackState is PlaybackState.Failed) {
            Text(
                "播放失败，请检查音轨或切换合成音色后重试。",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = Space.lg),
            )
        }

        // 谱面
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ScoreWebView(
                xml = libraryVm.scoreXmlOf(score),
                currentMeasure = currentMeasure,
                handMode = handMode,
                fingeringVisible = fingeringVisible,
                pedalVisible = pedalVisible,
                dark = dark,
                zoom = zoom,
                doublePage = doublePage,
                onReady = {
                    rendering = false
                    renderError = null
                },
                onError = {
                    rendering = false
                    renderError = it
                },
                modifier = Modifier.fillMaxSize(),
            )

            if (rendering) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
            renderError?.let {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    modifier = Modifier.fillMaxWidth().padding(Space.lg),
                ) {
                    Text(
                        "谱面渲染失败：$it",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(Space.md),
                    )
                }
            }
        }

        // 主控条
        ScoreControlBar(
            playing = playing,
            currentMeasure = currentMeasure,
            totalMeasures = timeline.measures.size,
            playheadMs = playhead,
            onBack = onBack,
            onTogglePlay = { practiceVm.togglePlay() },
            onRestart = { practiceVm.restart() },
            onMoreClick = { morePanelOpen = true },
        )
    }

    // 更多面板
    if (morePanelOpen) {
        ScoreMorePanel(
            handMode = handMode,
            onHandMode = { handMode = it },
            fingeringVisible = fingeringVisible,
            onFingering = {
                fingeringVisible = it
                practiceVm.saveViewPrefs(score.id, fingeringVisible, pedalVisible)
            },
            pedalVisible = pedalVisible,
            onPedal = {
                pedalVisible = it
                practiceVm.saveViewPrefs(score.id, fingeringVisible, pedalVisible)
            },
            zoom = zoom,
            onZoom = { zoom = it },
            doublePage = doublePage,
            onDoublePage = { doublePage = it },
            dark = dark,
            onDark = { dark = it },
            bpm = effectiveBpm(timeline.bpm, speed),
            originalBpm = originalBpmInt(timeline.bpm),
            onBpmChange = { practiceVm.controller.setSpeed(speedForBpm(timeline.bpm, it)) },
            onDismiss = { morePanelOpen = false },
        )
    }
}
