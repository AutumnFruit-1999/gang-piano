package com.gang.piano.ui.practice

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gang.piano.R
import com.gang.piano.domain.PianoLayout
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.theme.Space

@Suppress("LongParameterList")
@Composable
internal fun TopStatusBar(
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

@Composable
internal fun FloatingPlayButton(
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
internal fun CountInOverlay(beat: Int) {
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
internal fun FinishedOverlay(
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
internal fun PracticeErrorPane(
    message: String,
    onBack: () -> Unit,
    onOpenScore: () -> Unit,
) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                Icons.Filled.Error,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.error,
            )
            Spacer(Modifier.height(Space.md))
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
internal fun PedalIndicator(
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

/** 钢琴最低键 MIDI 值 (A0) */
private const val PIANO_LOWEST_MIDI = 21

/**
 * 曲目音域模式的键盘下限：从最低音下面一个音开始，但必须落在白键上。
 * 否则键盘最左边就是一个黑键，它的基准白键被排除在范围外，会贴到屏幕边缘。
 */
internal fun autoLowestKey(lowestMidi: Int): Int {
    var low = lowestMidi - 1
    while (low > PIANO_LOWEST_MIDI && !PianoLayout.isWhiteKey(low)) low--
    return low
}
