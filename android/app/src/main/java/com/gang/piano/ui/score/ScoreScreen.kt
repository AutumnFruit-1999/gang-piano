package com.gang.piano.ui.score

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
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
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("谱面无法渲染", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.width(Space.sm))
                Text(
                    libraryVm.parseErrorOf(score.id) ?: "解析失败",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = onBack) { Text("返回") }
            }
        }
        return
    }

    val audioResolver = remember(score.id) { LibraryAudioResolver(libraryVm, score) }
    LaunchedEffect(score.id) {
        practiceVm.loadForScore(score.id, timeline, audioResolver)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        practiceVm.observeLifecycle(lifecycleOwner)
    }

    val playbackState by practiceVm.controller.state.collectAsState()
    val playhead by practiceVm.controller.playheadMs.collectAsState()
    val speed by practiceVm.controller.speed.collectAsState()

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

        // 谱面
        Box(Modifier.weight(1f).fillMaxWidth()) {
            ScoreWebView(
                xml = libraryVm.scoreXmlOf(score),
                currentMeasure = currentMeasure,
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
            speed = speed,
            onSpeedChange = { practiceVm.controller.setSpeed(it) },
            onDismiss = { morePanelOpen = false },
        )
    }
}
