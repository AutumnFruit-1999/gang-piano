package com.gang.piano.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * 更新状态的一行文案。设置页、曲库页、错误页共用，避免三处各写一遍 when。
 * [idleHint] 为 null 时 Idle 状态不占位。
 */
@Composable
fun UpdateStatusText(
    state: UpdateState,
    modifier: Modifier = Modifier,
    idleHint: String? = "填好局域网地址后，启动 App 会自动检查；电脑没开机不会阻塞使用。"
) {
    when (state) {
        UpdateState.Idle -> if (idleHint != null) {
            Text(
                idleHint,
                modifier = modifier,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        UpdateState.Checking -> Text(
            "正在检查更新…",
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        is UpdateState.Downloading -> Column(modifier) {
            LinearProgressIndicator(
                progress = { state.progress / 100f },
                modifier = Modifier.fillMaxWidth().height(4.dp)
            )
            Text(
                "正在下载更新包：${state.progress}%",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        is UpdateState.Updated -> Text(
            "已更新到 ${state.versionName}（${state.version}），${state.scoreCount} 首曲目" +
                if (state.note.isEmpty()) "" else " · ${state.note}",
            modifier = modifier,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.primary
        )

        is UpdateState.NoUpdate -> Text(
            state.reason ?: "已是最新版本",
            modifier = modifier,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
