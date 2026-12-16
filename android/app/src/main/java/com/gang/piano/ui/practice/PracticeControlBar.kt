package com.gang.piano.ui.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

/** 跟练调速下限：原曲 BPM 的 50%。 */
private const val PRACTICE_MIN_SPEED_RATIO = 0.5

/**
 * 跟练页主控条：常驻 4 个控件，窄屏（360dp）也放得下。
 *
 * 1. 播放/暂停（56dp 主按钮）
 * 2. 重开
 * 3. 速度（真实 BPM 滑块：原曲 BPM 的 50%–100%，达原速时标注）
 * 4. 更多（⋯ 按钮）
 */
@Suppress("LongParameterList")
@Composable
internal fun PracticeControlBar(
    playing: Boolean,
    bpm: Int,
    originalBpm: Int,
    onTogglePlay: () -> Unit,
    onRestart: () -> Unit,
    onBpmChange: (Int) -> Unit,
    onMoreClick: () -> Unit,
) {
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

            val minBpm = (originalBpm * PRACTICE_MIN_SPEED_RATIO).roundToInt().coerceAtLeast(1)
            GangSlider(
                value = bpm.toFloat(),
                onValueChange = { onBpmChange(it.roundToInt()) },
                label =
                    stringResource(R.string.practice_speed_format, bpm) +
                        if (bpm >= originalBpm) " · 原速" else "",
                valueRange = minBpm.toFloat()..originalBpm.coerceAtLeast(minBpm + 1).toFloat(),
                modifier = Modifier.width(130.dp),
            )

            Spacer(Modifier.weight(1f))

            IconButton(onClick = onMoreClick) {
                Icon(
                    Icons.Filled.MoreVert,
                    contentDescription = stringResource(R.string.practice_more),
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}
