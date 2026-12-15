package com.gang.piano.ui.component

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.ui.theme.Elevation
import com.gang.piano.ui.theme.Radius
import com.gang.piano.ui.theme.Space

private val MINI_PLAYER_HEIGHT = 56.dp
private val ICON_SIZE = 36.dp
private val PROGRESS_HEIGHT = 2.dp

/**
 * 迷你播放条：显示当前曲目、播放/暂停、进度线。
 *
 * 只在有曲目加载时显示（AnimatedVisibility），
 * 决策：跟练页 / 五线谱页隐藏。
 */
@Composable
fun GangMiniPlayer(
    controller: PlaybackController,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackInfo by controller.trackInfo.collectAsState()
    val state by controller.state.collectAsState()
    val playheadMs by controller.playheadMs.collectAsState()

    val visible = trackInfo != null && state !is PlaybackState.Idle

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) {
        val info = trackInfo ?: return@AnimatedVisibility
        val isPlaying = state is PlaybackState.Playing || state is PlaybackState.CountingIn
        val progress =
            if (info.durationMs > 0) {
                (playheadMs.toFloat() / info.durationMs).coerceIn(0f, 1f)
            } else {
                0f
            }

        MiniPlayerContent(
            title = info.title,
            composer = info.composer,
            isPlaying = isPlaying,
            progress = progress,
            onPlayPause = { if (isPlaying) controller.pause() else controller.play() },
            onClick = onClick,
        )
    }
}

@Suppress("LongParameterList")
@Composable
private fun MiniPlayerContent(
    title: String,
    composer: String,
    isPlaying: Boolean,
    progress: Float,
    onPlayPause: () -> Unit,
    onClick: () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = Radius.lg, topEnd = Radius.lg),
        shadowElevation = Elevation.md,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            GangLinearProgress(
                progress = { progress },
                modifier = Modifier.height(PROGRESS_HEIGHT),
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(MINI_PLAYER_HEIGHT)
                        .clickable(onClick = onClick)
                        .padding(horizontal = Space.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (composer.isNotBlank()) {
                        Text(
                            composer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(Space.sm))
                IconButton(onClick = onPlayPause) {
                    Icon(
                        imageVector =
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "暂停" else "播放",
                        modifier = Modifier.size(ICON_SIZE),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** 无状态占位版本，仅供截图测试使用。 */
@Composable
internal fun GangMiniPlayerPreview(
    title: String = "曲目标题",
    composer: String = "作曲家",
    isPlaying: Boolean = false,
    progress: Float = 0.3f,
    modifier: Modifier = Modifier,
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(topStart = Radius.lg, topEnd = Radius.lg),
        shadowElevation = Elevation.md,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            GangLinearProgress(
                progress = { progress },
                modifier = Modifier.height(PROGRESS_HEIGHT),
            )
            Row(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .height(MINI_PLAYER_HEIGHT)
                        .padding(horizontal = Space.lg),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodyMedium)
                    if (composer.isNotBlank()) {
                        Text(
                            composer,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.width(Space.sm))
                Box(modifier = Modifier.size(ICON_SIZE), contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector =
                            if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(ICON_SIZE),
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}
