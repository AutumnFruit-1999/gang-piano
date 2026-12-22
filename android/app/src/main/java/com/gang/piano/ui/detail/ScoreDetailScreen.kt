package com.gang.piano.ui.detail

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.MenuBook
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.ui.component.QuietScoreCover
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.LibraryAudioResolver
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.theme.Space

/** 曲目信息与练习准备共享同一真实播放器，不维护假的试听状态。 */
@OptIn(ExperimentalLayoutApi::class)
@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList", "MagicNumber") // Compose screen layout.
@Composable
fun ScoreDetailScreen(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
    onPractice: () -> Unit,
    onScore: () -> Unit,
) {
    val initial = remember(score.id) { practiceVm.presetOf(score.id) }
    var preset by remember(score.id) { mutableStateOf(initial) }
    var audioMenu by remember { mutableStateOf(false) }
    val playback by practiceVm.controller.state.collectAsState()
    val info by practiceVm.controller.trackInfo.collectAsState()
    val playing = info?.scoreId == score.id && playback is PlaybackState.Playing
    val timeline = libraryVm.timelineOf(score.id)
    val resolver = remember(score.id) { LibraryAudioResolver(libraryVm, score) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val remove = practiceVm.observeLifecycle(owner)
        onDispose { remove() }
    }

    fun save() {
        practiceVm.savePreset(score.id, preset)
    }

    fun preview() {
        if (timeline == null) return
        if (playing) {
            practiceVm.controller.pause()
        } else {
            practiceVm.loadForScore(score.id, score.title, score.composer, timeline, resolver)
            practiceVm.controller.setMode(com.gang.piano.domain.audio.PlaybackMode.PREVIEW)
            practiceVm.controller.setHandMode(preset.handMode)
            practiceVm.controller.setAudioSource(preset.audioSource)
            practiceVm.controller.setSpeed(preset.speed)
            practiceVm.controller.setCountIn(false)
            practiceVm.controller.play()
        }
    }
    Column(Modifier.fillMaxSize().padding(Space.xl)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回曲库") }
            Text("曲目详情", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { libraryVm.toggleFavorite(score.id) }) {
                Icon(
                    if (libraryVm.isFavorite(score.id)) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder,
                    "收藏曲目",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
        BoxWithConstraints(Modifier.weight(1f)) {
            val wide = maxWidth >= 720.dp
            val art: @Composable () -> Unit = {
                Column {
                    QuietScoreCover(
                        libraryVm.coverUriOf(score),
                        score.id,
                        score.title,
                        Modifier.fillMaxWidth().aspectRatio(if (wide) 1f else 1.8f),
                    )
                    Spacer(Modifier.height(Space.lg))
                    OutlinedButton(onClick = ::preview, modifier = Modifier.fillMaxWidth()) {
                        Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null)
                        Text(if (playing) "暂停试听" else "先听听这段旋律")
                    }
                }
            }
            val details: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(Space.lg)) {
                    Text(
                        "${score.keySignature} / ${score.timeSignature}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(score.title, style = MaterialTheme.typography.displaySmall)
                    Text(score.composer, style = MaterialTheme.typography.bodyLarge)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("${score.bpm} BPM", style = MaterialTheme.typography.titleLarge)
                        Text(
                            com.gang.piano.ui
                                .formatDuration(score.durationSec),
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text("${timeline?.measures?.size ?: 0} 小节", style = MaterialTheme.typography.bodyMedium)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("按你的节奏开始", style = MaterialTheme.typography.titleMedium)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        HandMode.entries.forEach { hand ->
                            FilterChip(selected = preset.handMode == hand, onClick = {
                                preset =
                                    preset.copy(handMode = hand)
                                ; save()
                            }, label = { Text(hand.label) })
                        }
                    }
                    Text("起始速度 ${(score.bpm * preset.speed).toInt()} BPM", style = MaterialTheme.typography.bodyMedium)
                    Slider(
                        value = preset.speed,
                        onValueChange = { preset = preset.copy(speed = it) },
                        onValueChangeFinished = ::save,
                        valueRange = .5f..1f,
                    )
                    Box {
                        OutlinedButton(onClick = { audioMenu = true }) {
                            Icon(Icons.Outlined.Headphones, null)
                            Spacer(Modifier.width(Space.sm))
                            Text(preset.audioSource.label)
                        }
                        DropdownMenu(expanded = audioMenu, onDismissRequest = { audioMenu = false }) {
                            AudioSource.entries.forEach { source ->
                                DropdownMenuItem(text = { Text(source.label) }, onClick = {
                                    preset = preset.copy(audioSource = source)
                                    save()
                                    audioMenu = false
                                })
                            }
                        }
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(Space.md),
                        verticalArrangement = Arrangement.spacedBy(Space.sm),
                    ) {
                        Button(onClick = {
                            save()
                            onPractice()
                        }, enabled = timeline != null, modifier = Modifier.heightIn(min = 52.dp)) {
                            Icon(Icons.Filled.PlayArrow, null)
                            Text("开始跟练")
                        }
                        OutlinedButton(onClick = {
                            save()
                            onScore()
                        }, enabled = timeline != null, modifier = Modifier.heightIn(min = 52.dp)) {
                            Icon(Icons.Outlined.MenuBook, null)
                            Spacer(Modifier.width(Space.sm))
                            Text("五线谱阅谱")
                        }
                    }
                    Text("下载后，离线也能练习。", style = MaterialTheme.typography.bodyMedium)
                    val cacheTick = libraryVm.audioCacheTick
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                        listOf("demo", "accompaniment").filter { score.audioPath(it) != null }.forEach { kind ->
                            val cached = remember(cacheTick, score.id, kind) { libraryVm.audioCached(score, kind) }
                            OutlinedButton(onClick = { libraryVm.downloadAudio(score, kind) }, enabled = !cached) {
                                Text((if (kind == "demo") "示范音频" else "伴奏") + if (cached) " · 已下载" else " · 下载")
                            }
                        }
                    }
                    if (playback is PlaybackState.Failed && info?.scoreId == score.id) {
                        Text(
                            "音频暂不可用，请检查音轨下载或切换合成音色。",
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
            if (wide) {
                Row(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = Space.xl),
                    horizontalArrangement = Arrangement.spacedBy(48.dp),
                ) {
                    Box(Modifier.weight(.8f)) { art() }
                    Box(Modifier.weight(1.2f)) { details() }
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(Space.xl),
                ) {
                    art()
                    details()
                }
            }
        }
    }
}
