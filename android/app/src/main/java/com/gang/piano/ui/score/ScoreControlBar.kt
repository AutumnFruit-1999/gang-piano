package com.gang.piano.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.ui.formatMs
import com.gang.piano.ui.theme.Space

/**
 * 五线谱页主控条：返回 / 播放 / 重开 / 小节进度 / 更多。
 */
@Suppress("LongParameterList")
@Composable
internal fun ScoreControlBar(
    playing: Boolean,
    currentMeasure: Int,
    totalMeasures: Int,
    playheadMs: Long,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onRestart: () -> Unit,
    onMoreClick: () -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp, shadowElevation = 2.dp) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Space.xs),
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
            }

            IconButton(onClick = onTogglePlay) {
                Icon(
                    if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = stringResource(R.string.cd_play_pause),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }

            IconButton(onClick = onRestart) {
                Icon(Icons.Filled.Replay, contentDescription = stringResource(R.string.cd_replay))
            }

            Text(
                "第 ${currentMeasure + 1} / $totalMeasures 小节 · ${formatMs(playheadMs)}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Spacer(Modifier.weight(1f))

            IconButton(onClick = onMoreClick) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.practice_more))
            }
        }
    }
}
