package com.gang.piano.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.theme.Space

private const val BYTES_PER_MB = 1024.0 * 1024.0

/**
 * 钢琴音色分组：合成音色 + SF2 音色列表（并列可选）。
 *
 * 语义修正：删除假控件 `RadioButton(onClick = { /* 加法合成是默认后备 */ })`，
 * 改成两个真正并列可选的音源选项。
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
internal fun SoundFontSection(
    vm: SettingsViewModel,
    libraryVm: LibraryViewModel,
) {
    val sf2 = vm.soundFontSynth
    val fonts = vm.availableSoundFonts
    val downloading = vm.sf2DownloadingFile

    SettingsSection("钢琴音色") {
        // 合成音色（内置，始终可用）
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = !sf2.sf2Loaded,
                onClick = { vm.switchToSynth() },
            )
            Column(Modifier.weight(1f).padding(start = Space.xs)) {
                Text("合成音色（内置）", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "数学合成钢琴音色，无需下载，音质较简单",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // 服务器上的 SF2 音色列表
        for (font in fonts) {
            val isCurrent = sf2.sf2Loaded && sf2.currentSf2 == font.filename
            val isDownloading = downloading == font.filename
            val cached = sf2.isCached(font.filename)
            val sizeMb = String.format(java.util.Locale.US, "%.1f", font.size / BYTES_PER_MB)

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                RadioButton(
                    selected = isCurrent,
                    onClick = {
                        if (!isCurrent && downloading == null) vm.switchSoundFont(font.filename)
                    },
                    enabled = downloading == null,
                )
                Column(Modifier.weight(1f).padding(start = Space.xs)) {
                    Text(
                        font.label,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color =
                            if (isCurrent) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                    )
                    if (isDownloading) {
                        Text(
                            sf2.loadStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary,
                        )
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp).padding(top = 2.dp))
                    } else {
                        Text(
                            buildString {
                                append("${sizeMb}MB")
                                if (!cached && !isCurrent) append(" · 需下载")
                                if (font.description.isNotEmpty()) append(" · ${font.description}")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // 错误信息
        val err = vm.sf2Error
        if (err != null) {
            Spacer(Modifier.height(Space.xs))
            Text("❌ $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        if (fonts.isEmpty() && libraryVm.isOnlineMode) {
            OutlinedButton(onClick = { vm.refreshSoundFontList() }) { Text("刷新音色列表") }
        }
        if (fonts.isEmpty() && !libraryVm.isOnlineMode) {
            Text(
                "配置服务器地址后，可从服务器下载高品质钢琴音色",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Text(
            "管理员可在后台上传更多 SF2 音色文件到服务器",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
