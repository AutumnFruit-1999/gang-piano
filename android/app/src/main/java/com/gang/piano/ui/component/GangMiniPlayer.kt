package com.gang.piano.ui.component

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.Elevation
import com.gang.piano.ui.theme.GangPianoTheme
import com.gang.piano.ui.theme.Radius

/**
 * 迷你播放条占位。
 *
 * B4 只建骨架，B7 实装完整功能（播放进度、曲名、播放/暂停按钮）。
 */
@Composable
fun GangMiniPlayer(modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape =
            androidx.compose.foundation.shape
                .RoundedCornerShape(topStart = Radius.lg, topEnd = Radius.lg),
        shadowElevation = Elevation.md,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Box(
            modifier = Modifier.height(MINI_PLAYER_HEIGHT),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "迷你播放条（B7 实装）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private val MINI_PLAYER_HEIGHT = 56.dp

@Preview(name = "GangMiniPlayer 明")
@Composable
private fun GangMiniPlayerLightPreview() {
    GangPianoTheme(darkTheme = false) {
        GangMiniPlayer()
    }
}

@Preview(name = "GangMiniPlayer 暗")
@Composable
private fun GangMiniPlayerDarkPreview() {
    GangPianoTheme(darkTheme = true) {
        GangMiniPlayer()
    }
}
