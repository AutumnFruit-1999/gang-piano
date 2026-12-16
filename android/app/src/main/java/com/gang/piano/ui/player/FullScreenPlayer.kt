package com.gang.piano.ui.player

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gang.piano.data.audio.PlaybackController
import com.gang.piano.data.audio.TrackInfo
import com.gang.piano.domain.audio.PlaybackState
import com.gang.piano.domain.audio.effectiveBpm
import com.gang.piano.domain.audio.speedForBpm
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.theme.Space
import java.util.Locale
import kotlin.math.roundToInt

private val COVER_ICON_SIZE = 96.dp
private val PLAY_BUTTON_SIZE = 64.dp
private val SECONDARY_BUTTON_SIZE = 40.dp
private const val MS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60

/**
 * 全屏播放页。
 *
 * 决策（B7-D1）：先只放播放/暂停（无队列）。
 * 包含 seek 滑块和变速控制。
 */
@Composable
fun FullScreenPlayer(
    controller: PlaybackController,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val trackInfo by controller.trackInfo.collectAsState()
    val state by controller.state.collectAsState()
    val playheadMs by controller.playheadMs.collectAsState()
    val speed by controller.speed.collectAsState()

    val info = trackInfo
    if (info == null) {
        onBack()
        return
    }

    val isPlaying = state is PlaybackState.Playing || state is PlaybackState.CountingIn
    val posMs = playheadMs.coerceIn(0, info.durationMs)

    Surface(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier.padding(Space.xl),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            PlayerTopBar(onBack)
            Spacer(Modifier.weight(1f))
            PlayerCoverAndTitle(info)
            Spacer(Modifier.height(Space.xxl))
            PlayerSeekBar(posMs, info.durationMs, onSeek = { controller.seekTo(it) })
            Spacer(Modifier.height(Space.xl))
            PlayerControls(
                isPlaying = isPlaying,
                onPlayPause = { if (isPlaying) controller.pause() else controller.play() },
                onRestart = { controller.seekTo(0) },
            )
            Spacer(Modifier.height(Space.xl))
            PlayerSpeedControl(
                bpm = effectiveBpm(info.bpm.toDouble(), speed),
                originalBpm = info.bpm,
                onBpmChange = { controller.setSpeed(speedForBpm(info.bpm.toDouble(), it)) },
            )
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun PlayerTopBar(onBack: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
        }
    }
}

@Composable
private fun PlayerCoverAndTitle(info: TrackInfo) {
    Icon(
        imageVector = Icons.Filled.MusicNote,
        contentDescription = null,
        modifier = Modifier.size(COVER_ICON_SIZE),
        tint = MaterialTheme.colorScheme.primary,
    )
    Spacer(Modifier.height(Space.xxl))
    Text(
        info.title,
        style = MaterialTheme.typography.headlineSmall,
        textAlign = TextAlign.Center,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
    if (info.composer.isNotBlank()) {
        Spacer(Modifier.height(Space.xs))
        Text(
            info.composer,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun PlayerSeekBar(
    posMs: Long,
    durationMs: Long,
    onSeek: (Long) -> Unit,
) {
    GangSlider(
        value = posMs.toFloat(),
        onValueChange = { onSeek(it.toLong()) },
        valueRange = 0f..durationMs.toFloat().coerceAtLeast(1f),
        modifier = Modifier.fillMaxWidth(),
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(formatMs(posMs), style = MaterialTheme.typography.labelSmall)
        Text(formatMs(durationMs), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PlayerControls(
    isPlaying: Boolean,
    onPlayPause: () -> Unit,
    onRestart: () -> Unit,
) {
    Row(
        horizontalArrangement =
            Arrangement.spacedBy(Space.xxl, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        IconButton(onClick = onRestart, modifier = Modifier.size(SECONDARY_BUTTON_SIZE)) {
            Icon(Icons.Filled.Replay, contentDescription = "重头播放")
        }
        IconButton(onClick = onPlayPause, modifier = Modifier.size(PLAY_BUTTON_SIZE)) {
            Icon(
                imageVector =
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                modifier = Modifier.size(PLAY_BUTTON_SIZE),
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Box(modifier = Modifier.size(SECONDARY_BUTTON_SIZE))
    }
}

/** 播放页调速比率范围（对应控制器倍率上下限 0.25–1.5）。 */
private const val PLAYER_MIN_SPEED_RATIO = 0.25
private const val PLAYER_MAX_SPEED_RATIO = 1.5

@Composable
private fun PlayerSpeedControl(
    bpm: Int,
    originalBpm: Int,
    onBpmChange: (Int) -> Unit,
) {
    val minBpm = (originalBpm * PLAYER_MIN_SPEED_RATIO).roundToInt().coerceAtLeast(1)
    val maxBpm = (originalBpm * PLAYER_MAX_SPEED_RATIO).roundToInt().coerceAtLeast(minBpm + 1)
    Text(
        "BPM $bpm / 原曲 $originalBpm",
        style = MaterialTheme.typography.labelMedium,
    )
    GangSlider(
        value = bpm.toFloat(),
        onValueChange = { onBpmChange(it.roundToInt()) },
        valueRange = minBpm.toFloat()..maxBpm.toFloat(),
        modifier = Modifier.fillMaxWidth(),
    )
}

private fun formatMs(ms: Long): String {
    val totalSec = ms / MS_PER_SECOND
    val min = totalSec / SECONDS_PER_MINUTE
    val sec = totalSec % SECONDS_PER_MINUTE
    return String.format(Locale.US, "%d:%02d", min, sec)
}
