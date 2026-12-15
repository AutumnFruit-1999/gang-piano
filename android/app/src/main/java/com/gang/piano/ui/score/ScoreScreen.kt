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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.R
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.PlaybackEngine
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.settings.SettingsViewModel
import com.gang.piano.ui.theme.Space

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

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val engine =
        remember(score.id) {
            PlaybackEngine(
                context = context,
                timeline = timeline,
                uriForKind = { kind -> libraryVm.audioUriOf(score, kind) },
                scope = scope,
                soundFontSynth = settingsVm.soundFontSynth,
            )
        }
    DisposableEffect(engine) { onDispose { engine.release() } }

    // 应用进后台自动暂停（需求 6.4.3）
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, engine) {
        val observer =
            LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_STOP && engine.playing) {
                    engine.pause()
                }
            }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(engine) { engine.applyAudioOffset(settingsVm.settings.audioOffsetMs) }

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
                    "第 ${engine.currentMeasureIndex + 1} / ${timeline.measures.size} 小节 · ${formatMs(
                        engine.playheadMs,
                    )}",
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
                currentMeasure = engine.currentMeasureIndex,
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
                    IconButton(onClick = { engine.togglePlay() }) {
                        Icon(
                            if (engine.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MaterialTheme.colorScheme.primary,
                        )
                    }
                    IconButton(onClick = { engine.restart() }) {
                        Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.cd_replay))
                    }

                    Text(
                        stringResource(R.string.score_speed_format, "%.1f".format(engine.speed)),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    GangSlider(
                        value = engine.speed,
                        onValueChange = { engine.updateSpeed(it) },
                        valueRange = 0.5f..1.0f,
                        steps = 9,
                        modifier = Modifier.width(150.dp),
                    )

                    FilterChip(
                        selected = engine.metronomeEnabled,
                        onClick = { engine.setMetronome(!engine.metronomeEnabled) },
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
                            selected = engine.audioSource == source,
                            onClick = { engine.switchAudioSource(source) },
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
                        val a = engine.currentMeasureIndex
                        val b = (a + 4).coerceAtMost(timeline.measures.lastIndex)
                        if (a < b) engine.setLoop(a, b) else engine.setLoop(null, null)
                    }) {
                        Text(
                            stringResource(
                                if (engine.loopStartMs !=
                                    null
                                ) {
                                    R.string.score_cancel_loop
                                } else {
                                    R.string.score_set_loop
                                },
                            ),
                        )
                    }
                }
                // 右侧渐隐指示器：提示可横向滚动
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
