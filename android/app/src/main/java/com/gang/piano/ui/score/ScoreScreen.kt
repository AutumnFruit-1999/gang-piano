package com.gang.piano.ui.score

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.R
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.Space
import java.util.Locale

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

    // 加载曲目到 PlaybackController（同一首曲重复进入只切模式）
    val audioResolver = remember(score.id) { LibraryAudioResolver(libraryVm, score) }
    LaunchedEffect(score.id) {
        practiceVm.loadForScore(score.id, timeline, audioResolver)
    }

    // 注册生命周期观察者
    val lifecycleOwner = LocalLifecycleOwner.current
    LaunchedEffect(lifecycleOwner) {
        practiceVm.observeLifecycle(lifecycleOwner)
    }

    // 收集 PlaybackController 状态
    val playbackState by practiceVm.controller.state.collectAsState()
    val playhead by practiceVm.controller.playheadMs.collectAsState()
    val speed by practiceVm.controller.speed.collectAsState()
    val audioSource by practiceVm.controller.audioSource.collectAsState()
    val metronomeEnabled by practiceVm.controller.metronomeEnabled.collectAsState()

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

    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                }
                Text(
                    score.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.width(Space.lg))
                Text(
                    "第 ${currentMeasure + 1} / ${timeline.measures.size} 小节 · ${formatMs(playhead)}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { zoom = (zoom - 0.1f).coerceAtLeast(0.5f) }) {
                    Icon(Icons.Filled.ZoomOut, contentDescription = stringResource(R.string.cd_zoom_out))
                }
                IconButton(onClick = { zoom = (zoom + 0.1f).coerceAtMost(2.0f) }) {
                    Icon(Icons.Filled.ZoomIn, contentDescription = stringResource(R.string.cd_zoom_in))
                }
                IconButton(onClick = { dark = !dark }) {
                    Icon(
                        if (dark) Icons.Filled.LightMode else Icons.Filled.DarkMode,
                        contentDescription = stringResource(R.string.cd_toggle_dark),
                    )
                }
            }
        }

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

        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, shadowElevation = 2.dp) {
            val scrollState = rememberScrollState()
            Box(Modifier.fillMaxWidth()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(scrollState)
                        .padding(horizontal = Space.md, vertical = Space.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Space.sm),
                ) {
                    IconButton(onClick = { practiceVm.togglePlay() }) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = { practiceVm.restart() }) {
                        Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.cd_replay))
                    }

                    Text(
                        stringResource(R.string.score_speed_format, String.format(Locale.US, "%.1f", speed)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    GangSlider(
                        value = speed,
                        onValueChange = { practiceVm.controller.setSpeed(it) },
                        valueRange = 0.5f..1.0f,
                        steps = 9,
                        modifier = Modifier.width(150.dp),
                    )

                    FilterChip(
                        selected = metronomeEnabled,
                        onClick = { practiceVm.controller.setMetronome(!metronomeEnabled) },
                        label = { Text("节拍器") },
                    )

                    HandMode.entries.forEach { mode ->
                        FilterChip(
                            selected = handMode == mode,
                            onClick = { handMode = mode },
                            label = { Text(mode.label) },
                        )
                    }

                    AudioSource.entries.forEach { source ->
                        FilterChip(
                            selected = audioSource == source,
                            onClick = { practiceVm.controller.setAudioSource(source) },
                            label = { Text(source.label) },
                        )
                    }

                    FilterChip(
                        selected = fingeringVisible,
                        onClick = {
                            fingeringVisible = !fingeringVisible
                            practiceVm.saveViewPrefs(score.id, fingeringVisible, pedalVisible)
                        },
                        label = { Text("指法") },
                    )

                    FilterChip(
                        selected = pedalVisible,
                        onClick = {
                            pedalVisible = !pedalVisible
                            practiceVm.saveViewPrefs(score.id, fingeringVisible, pedalVisible)
                        },
                        label = { Text("踏板") },
                    )

                    FilterChip(
                        selected = doublePage,
                        onClick = { doublePage = !doublePage },
                        label = {
                            Text(
                                stringResource(
                                    if (doublePage) R.string.score_single_page else R.string.score_double_page,
                                ),
                            )
                        },
                    )

                    TextButton(onClick = {
                        val a = currentMeasure
                        val b = (a + 4).coerceAtMost(timeline.measures.lastIndex)
                        if (a < b) {
                            practiceVm.setLoop(timeline, a, b)
                        } else {
                            practiceVm.controller.setLoop(null, null)
                        }
                    }) {
                        Text(
                            stringResource(R.string.score_set_loop),
                        )
                    }
                }
                if (scrollState.maxValue > 0 && scrollState.value < scrollState.maxValue) {
                    Box(
                        Modifier
                            .align(Alignment.CenterEnd)
                            .fillMaxHeight()
                            .width(32.dp)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        Color.Transparent,
                                        MaterialTheme.colorScheme.surface,
                                    ),
                                ),
                            ),
                    )
                }
            }
        }
    }
}
