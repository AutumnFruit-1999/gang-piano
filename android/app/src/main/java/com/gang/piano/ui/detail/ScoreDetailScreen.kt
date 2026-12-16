package com.gang.piano.ui.detail

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Piano
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.gang.piano.R
import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.audio.effectiveBpm
import com.gang.piano.domain.audio.speedForBpm
import com.gang.piano.ui.PracticePreset
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatDuration
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.midiLabel
import com.gang.piano.ui.practice.PracticeViewModel
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.RightHandColor
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

/** 练习预设的初始速度下限倍率（与跟练控制条一致：原曲 BPM 的 50%）。 */
private const val DETAIL_MIN_SPEED_RATIO = 0.5

/** 练习预设的初始速度倍率范围。 */
private const val DETAIL_MIN_SPEED = 0.5f
private const val DETAIL_MAX_SPEED = 1.0f

@Composable
fun ScoreDetailScreen(
    libraryVm: LibraryViewModel,
    practiceVm: PracticeViewModel,
    score: ScoreMeta,
    onBack: () -> Unit,
    onPractice: () -> Unit,
    onScore: () -> Unit,
) {
    // B5: 旧 ExoPlayer 试听已移除；B6 接入 PlaybackController.PREVIEW 模式。
    var playingKind by remember { mutableStateOf<String?>(null) }
    var preset by remember { mutableStateOf(practiceVm.presetOf(score.id)) }
    val cacheTick = libraryVm.audioCacheTick

    fun playPreview(kind: String) {
        // B5 过渡：试听按钮保持 UI 不变但不播放音频，B6 通过 PlaybackController 实现
        playingKind = if (playingKind == kind) null else kind
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > com.gang.piano.ui.theme.WindowSize.MediumMax

        Column(Modifier.fillMaxSize()) {
            // 沉浸式 Hero
            DetailHero(
                coverUri = libraryVm.coverUriOf(score),
                title = score.title,
                composer = score.composer,
                favorite = libraryVm.isFavorite(score.id),
                onToggleFavorite = { libraryVm.toggleFavorite(score.id) },
                onBack = onBack,
            )

            if (wide) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = Space.xxl, vertical = Space.lg),
                ) {
                    Row {
                        CoverSquare(libraryVm.coverUriOf(score), Modifier.size(248.dp))
                        Spacer(Modifier.width(Space.xl))
                        Column(Modifier.weight(1f)) {
                            InfoPane(score, Modifier.fillMaxWidth())
                            Spacer(Modifier.height(Space.lg))
                            Row(horizontalArrangement = Arrangement.spacedBy(Space.md)) {
                                Button(
                                    onClick = onPractice,
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                    Spacer(Modifier.width(Space.sm))
                                    Text("跟着练")
                                }
                                androidx.compose.material3.OutlinedButton(
                                    onClick = onScore,
                                    shape = RoundedCornerShape(24.dp),
                                    modifier = Modifier.height(48.dp),
                                ) {
                                    Icon(Icons.Outlined.GridOn, contentDescription = null)
                                    Spacer(Modifier.width(Space.sm))
                                    Text("五线谱钢琴谱")
                                }
                            }
                        }
                    }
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
                        showEntries = false,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            } else {
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(
                            rememberScrollState(),
                        ).padding(horizontal = Space.xl, vertical = Space.lg),
                ) {
                    CoverSquare(libraryVm.coverUriOf(score), Modifier.fillMaxWidth())
                    Spacer(Modifier.height(Space.lg))
                    InfoPane(score, Modifier.fillMaxWidth())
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

/** 方形封面（网易云式左图布局）：有原图显示原图，没有时暖中性渐变加钢琴图标占位。 */
@Composable
private fun CoverSquare(
    coverUri: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp)),
    ) {
        if (coverUri != null) {
            AsyncImage(
                model = coverUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                                MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Piano,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    modifier = Modifier.size(72.dp),
                )
            }
        }
    }
}

@Composable
private fun InfoPane(
    score: ScoreMeta,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        SectionCard(title = "曲目信息") {
            if (!score.arranger.isNullOrBlank()) {
                Text(
                    "编曲 ${score.arranger}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.md))
            }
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
}

/** 详情页分区卡片：统一圆角、内边距与标题样式，避免信息散落在白底上。 */
@Composable
private fun SectionCard(
    title: String,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = 2.dp,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(Space.lg)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(Space.md))
            content()
        }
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
    showEntries: Boolean = true,
) {
    val cacheTick = libraryVm.audioCacheTick
    Column(modifier) {
        if (showEntries) {
            Row {
                EntryCard(
                    title = "跟着练",
                    subtitle = "下落音符 + 88 键 + 分手",
                    icon = { Icon(Icons.Outlined.Piano, null, Modifier.size(30.dp)) },
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onPractice,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.lg))
                EntryCard(
                    title = "五线谱钢琴谱",
                    subtitle = "阅谱、缩放、播放高亮",
                    icon = { Icon(Icons.Outlined.GridOn, null, Modifier.size(30.dp)) },
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = onScore,
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Spacer(Modifier.height(Space.xl))
        SectionCard(title = "试听") {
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
        }
        val record = libraryVm.practiceStateOf(score.id)
        Spacer(Modifier.height(Space.xl))
        SectionCard(title = "最近练习") {
            if (record.hasPracticed) {
                val total = libraryVm.timelineOf(score.id)?.measures?.size ?: 0
                val where =
                    if (total >
                        0
                    ) {
                        "第 ${record.lastMeasure + 1} / $total 小节"
                    } else {
                        "第 ${record.lastMeasure + 1} 小节"
                    }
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
        }
        Spacer(Modifier.height(Space.xl))
        SectionCard(title = "本次练习预设") {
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
            val originalBpm = score.bpm.coerceAtLeast(1)
            val presetBpm = effectiveBpm(originalBpm.toDouble(), preset.speed)
            val minBpm = (originalBpm * DETAIL_MIN_SPEED_RATIO).roundToInt().coerceAtLeast(1)
            GangSlider(
                value = presetBpm.toFloat(),
                onValueChange = {
                    onPresetChange(
                        preset.copy(
                            speed =
                                speedForBpm(originalBpm.toDouble(), it.roundToInt())
                                    .coerceIn(DETAIL_MIN_SPEED, DETAIL_MAX_SPEED),
                        ),
                    )
                },
                label = stringResource(R.string.detail_initial_speed, presetBpm),
                valueRange = minBpm.toFloat()..originalBpm.coerceAtLeast(minBpm + 1).toFloat(),
            )
        }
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
        color = Color.Transparent,
        modifier =
            modifier
                .height(150.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }.clip(RoundedCornerShape(20.dp))
                .border(1.dp, tint.copy(alpha = 0.16f), RoundedCornerShape(20.dp))
                .clickable(
                    interactionSource = interactionSource,
                    indication = androidx.compose.material3.ripple(),
                    onClick = onClick,
                ),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.linearGradient(
                        listOf(tint.copy(alpha = 0.10f), tint.copy(alpha = 0.03f)),
                    ),
                ).padding(Space.lg),
        ) {
            Icon(
                Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = null,
                tint = tint.copy(alpha = 0.65f),
                modifier = Modifier.align(Alignment.TopEnd),
            )
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
            ) {
                Surface(
                    shape = androidx.compose.foundation.shape.CircleShape,
                    color = Color.White.copy(alpha = 0.75f),
                    modifier = Modifier.size(46.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) { icon() }
                }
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
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowItems(items: List<String>) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(Space.sm),
        verticalArrangement = Arrangement.spacedBy(Space.sm),
    ) {
        items.forEach {
            Badge(
                it,
                MaterialTheme.colorScheme.surfaceVariant,
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun Badge(
    text: String,
    color: Color,
    contentColor: Color = color,
) {
    Surface(color = color.copy(alpha = if (contentColor == color) 0.12f else 1f), shape = RoundedCornerShape(8.dp)) {
        Text(
            text,
            style = MaterialTheme.typography.bodyMedium,
            color = contentColor,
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
