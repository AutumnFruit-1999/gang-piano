package com.gang.piano.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import coil3.compose.AsyncImage
import com.gang.piano.R
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.ui.PracticePreset
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatDuration
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.midiLabel
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.RightHandColor
import com.gang.piano.ui.theme.Space

@Composable
fun ScoreDetailScreen(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
    onPractice: () -> Unit,
    onScore: () -> Unit,
) {
    val context = LocalContext.current
    val preview = remember { ExoPlayer.Builder(context).build() }
    var playingKind by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) playingKind = null
                }
            }
        preview.addListener(listener)
        onDispose {
            preview.removeListener(listener)
            preview.release()
        }
    }

    var preset by remember { mutableStateOf(practiceVm.presetOf(score.id)) }
    val cacheTick = libraryVm.audioCacheTick

    fun playPreview(kind: String) {
        val uri = libraryVm.audioUriOf(score, kind)
        if (uri == null) return
        if (playingKind == kind) {
            preview.pause()
            playingKind = null
            return
        }
        preview.setMediaItem(MediaItem.fromUri(uri))
        preview.prepare()
        preview.play()
        playingKind = kind
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > com.gang.piano.ui.theme.WindowSize.MediumMax

        Column(Modifier.fillMaxSize()) {
            // 顶部栏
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
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { libraryVm.toggleFavorite(score.id) }) {
                        Icon(
                            if (libraryVm.isFavorite(
                                    score.id,
                                )
                            ) {
                                Icons.Filled.Favorite
                            } else {
                                Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = stringResource(R.string.cd_favorite),
                            tint =
                                if (libraryVm.isFavorite(score.id)) {
                                    Color(0xFFE23B3B)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                        )
                    }
                }
            }

            if (wide) {
                Row(Modifier.fillMaxSize()) {
                    InfoPane(
                        libraryVm = libraryVm,
                        practiceVm = practiceVm,
                        score = score,
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(Space.xxl),
                    )
                    ActionPane(
                        libraryVm = libraryVm,
                        score = score,
                        preset = preset,
                        onPresetChange = {
                            preset = it
                            practiceVm.savePreset(score.id, it)
                        },
                        playingKind = playingKind,
                        onPlayPreview = { playPreview(it) },
                        onPractice = onPractice,
                        onScore = onScore,
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .verticalScroll(rememberScrollState())
                                .padding(Space.xxl),
                    )
                }
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl),
                ) {
                    InfoPane(libraryVm, practiceVm, score, Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Space.xl))
                    ActionPane(
                        libraryVm = libraryVm,
                        score = score,
                        preset = preset,
                        onPresetChange = {
                            preset = it
                            practiceVm.savePreset(score.id, it)
                        },
                        playingKind = playingKind,
                        onPlayPreview = { playPreview(it) },
                        onPractice = onPractice,
                        onScore = onScore,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun InfoPane(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    score: ScoreMeta,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        val cover = libraryVm.coverUriOf(score)
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1.35f)
                .clip(RoundedCornerShape(20.dp)),
        ) {
            if (cover != null) {
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.linearGradient(
                            listOf(RightHandColor.copy(alpha = 0.4f), LeftHandColor.copy(alpha = 0.3f)),
                        ),
                    ),
                )
            }
        }

        Spacer(Modifier.height(Space.lg))
        Text(score.title, style = MaterialTheme.typography.displaySmall)
        Text(
            buildString {
                append(score.composer)
                if (score.arranger != null) append(" · 编曲 ${score.arranger}")
            },
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(Space.lg))
        FlowRowItems(
            listOf(
                stringResource(score.difficultyLabelRes),
                score.keySignature,
                score.timeSignature,
                "${score.bpm} BPM",
                formatDuration(score.durationSec),
                "音域 ${midiLabel(score.pitchLow)}–${midiLabel(score.pitchHigh)}",
            ),
        )

        Spacer(Modifier.height(Space.md))
        if (score.tags.isNotEmpty()) {
            FlowRowItems(score.tags.map { "#$it" })
            Spacer(Modifier.height(Space.md))
        }

        Row {
            if (score.hasFingering) Badge("含指法", RightHandColor)
            Spacer(Modifier.width(Space.sm))
            if (score.hasPedal) Badge("含踏板", LeftHandColor)
        }

        Spacer(Modifier.height(Space.lg))
        Text(
            "版权：${score.copyright}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun ActionPane(
    libraryVm: LibraryViewModel,
    score: ScoreMeta,
    preset: PracticePreset,
    onPresetChange: (PracticePreset) -> Unit,
    playingKind: String?,
    onPlayPreview: (String) -> Unit,
    onPractice: () -> Unit,
    onScore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cacheTick = libraryVm.audioCacheTick
    Column(modifier) {
        Row {
            EntryCard(
                title = "跟着练",
                subtitle = "下落音符 + 88 键 + 分手",
                icon = { Icon(Icons.Outlined.Piano, null, Modifier.size(30.dp)) },
                tint = RightHandColor,
                onClick = onPractice,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(Space.lg))
            EntryCard(
                title = "五线谱钢琴谱",
                subtitle = "阅谱、缩放、播放高亮",
                icon = { Icon(Icons.Outlined.GridOn, null, Modifier.size(30.dp)) },
                tint = LeftHandColor,
                onClick = onScore,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(Space.xxl))
        Text("试听", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Space.sm))

        if (!score.audio.hasAny) {
            Text(
                "暂无音频，使用节拍器",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Row {
                PreviewButton(
                    stringResource(R.string.detail_preview_demo),
                    "demo",
                    playingKind,
                    score,
                    libraryVm,
                    onPlayPreview,
                )
                Spacer(Modifier.width(Space.sm))
                PreviewButton(
                    stringResource(R.string.detail_preview_accompaniment),
                    "accompaniment",
                    playingKind,
                    score,
                    libraryVm,
                    onPlayPreview,
                )
                Spacer(Modifier.width(Space.sm))
                PreviewButton(
                    stringResource(R.string.detail_preview_metronome),
                    "metronome",
                    playingKind,
                    score,
                    libraryVm,
                    onPlayPreview,
                )
            }

            if (libraryVm.settings.audioOnDemand) {
                Spacer(Modifier.height(Space.sm))
                val kinds =
                    listOf(
                        "demo" to "示范",
                        "accompaniment" to "伴奏",
                        "metronome" to "节拍器",
                    ).filter { score.audioPath(it.first) != null }
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    for ((kind, label) in kinds) {
                        Button(
                            onClick = { libraryVm.downloadAudio(score, kind) },
                            enabled = !(cacheTick >= 0 && libraryVm.audioCached(score, kind)),
                        ) {
                            Text(
                                if (cacheTick >= 0 && libraryVm.audioCached(score, kind)) {
                                    "已下载 $label"
                                } else {
                                    "下载 $label"
                                },
                            )
                        }
                    }
                }
                Text(
                    "按需下载已开启：先下载音轨，再点上面的试听按钮。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        val record = libraryVm.practiceStateOf(score.id)
        Spacer(Modifier.height(Space.xxl))
        Text("最近练习", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Space.sm))
        if (record.hasPracticed) {
            val total = libraryVm.timelineOf(score.id)?.measures?.size ?: 0
            val where = if (total > 0) "第 ${record.lastMeasure + 1} / $total 小节" else "第 ${record.lastMeasure + 1} 小节"
            Text(
                "上次停在$where · 累计 ${formatSpan(record.practicedMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else {
            Text(
                "还没练过，点上面的入口开始",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(Space.xxl))
        Text("本次练习预设", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(Space.sm))

        Text("默认播放", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Space.sm))
        Row {
            val audioChoices =
                listOf(
                    AudioSource.DEMO to "示范",
                    AudioSource.ACCOMPANIMENT to "伴奏",
                    AudioSource.OFF to "仅节拍器",
                )
            audioChoices.forEach { (source, label) ->
                FilterChip(
                    selected = preset.audioSource == source,
                    onClick = { onPresetChange(preset.copy(audioSource = source)) },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = Space.sm),
                )
            }
        }

        Spacer(Modifier.height(Space.sm))
        Text("默认分手", style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(Space.sm))
        Row {
            listOf(
                HandMode.BOTH to stringResource(R.string.detail_hand_both),
                HandMode.LEFT to stringResource(R.string.detail_hand_left),
                HandMode.RIGHT to stringResource(R.string.detail_hand_right),
            ).forEach { (mode, label) ->
                FilterChip(
                    selected = preset.handMode == mode,
                    onClick = { onPresetChange(preset.copy(handMode = mode)) },
                    label = { Text(label) },
                    modifier = Modifier.padding(end = Space.sm),
                )
            }
        }

        Spacer(Modifier.height(Space.sm))
        GangSlider(
            value = preset.speed,
            onValueChange = { onPresetChange(preset.copy(speed = it.coerceIn(0.5f, 1.0f))) },
            label = stringResource(R.string.detail_initial_speed, "%.1f".format(preset.speed)),
            valueRange = 0.5f..1.0f,
            steps = 9,
        )
    }
}

@Composable
private fun PreviewButton(
    label: String,
    kind: String,
    playingKind: String?,
    score: ScoreMeta,
    libraryVm: LibraryViewModel,
    onPlay: (String) -> Unit,
) {
    val available = libraryVm.audioUriOf(score, kind) != null
    val active = playingKind == kind
    Surface(
        shape = RoundedCornerShape(14.dp),
        color =
            if (active) {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        modifier =
            Modifier
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = available) { onPlay(kind) },
    ) {
        Row(
            Modifier.padding(horizontal = Space.lg, vertical = Space.md),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                if (active) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                contentDescription = null,
                tint =
                    if (available) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                    },
            )
            Spacer(Modifier.width(Space.sm))
            Text(
                label,
                style = MaterialTheme.typography.bodyLarge,
                color =
                    if (available) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                    },
            )
        }
    }
}

@Composable
private fun EntryCard(
    title: String,
    subtitle: String,
    icon: @Composable () -> Unit,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "entryPress")

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = tint.copy(alpha = 0.10f),
        shadowElevation = if (pressed) 0.dp else 4.dp,
        modifier =
            modifier
                .height(132.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clip(RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                ),
    ) {
        Column(
            Modifier.fillMaxSize().padding(Space.lg),
            verticalArrangement = Arrangement.Center,
        ) {
            icon()
            Spacer(Modifier.height(Space.sm))
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowItems(items: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        items.forEach { Badge(it, MaterialTheme.colorScheme.primary) }
    }
}

@Composable
private fun Badge(
    text: String,
    color: Color,
) {
    Surface(color = color.copy(alpha = 0.12f), shape = RoundedCornerShape(8.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = color,
            modifier = Modifier.padding(horizontal = Space.sm, vertical = Space.xs),
        )
    }
}

/** 累计练习时长按人话显示：不到 1 分钟给秒，超过给"x 分 y 秒"。 */
private fun formatSpan(ms: Long): String {
    val totalSec = (ms / 1000).toInt()
    if (totalSec < 60) return "$totalSec 秒"
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (sec == 0) "$min 分钟" else "$min 分 $sec 秒"
}
