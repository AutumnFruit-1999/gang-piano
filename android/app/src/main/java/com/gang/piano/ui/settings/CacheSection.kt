package com.gang.piano.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.gang.piano.ui.component.GangOutlinedButton
import com.gang.piano.ui.theme.Space

private const val BYTES_PER_MB = 1024.0 * 1024.0

/**
 * 缓存管理分组。
 *
 * 显示缓存大小 + 清理全部缓存（带确认弹窗）。
 */
@Composable
internal fun CacheSection(
    cacheSizeBytes: Long,
    onClearCache: () -> Unit,
) {
    var showConfirm by remember { mutableStateOf(false) }
    val sizeMb = String.format(java.util.Locale.US, "%.1f", cacheSizeBytes / BYTES_PER_MB)

    SettingsSection("缓存管理") {
        Column(verticalArrangement = Arrangement.spacedBy(Space.xs)) {
            Text(
                "已使用缓存：${sizeMb}MB",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "包括在线谱面与音频缓存；保留导入曲谱、练习记录和钢琴音色",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(Space.sm))
            GangOutlinedButton("清理全部缓存", onClick = { showConfirm = true })
        }
    }

    if (showConfirm) {
        AlertDialog(
            onDismissRequest = { showConfirm = false },
            title = { Text("确认清理缓存") },
            text = { Text("将清理在线谱面与音频缓存（${sizeMb}MB）。导入曲谱、练习记录和音色会保留。") },
            confirmButton = {
                TextButton(onClick = {
                    showConfirm = false
                    onClearCache()
                }) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirm = false }) { Text("取消") }
            },
        )
    }
}
