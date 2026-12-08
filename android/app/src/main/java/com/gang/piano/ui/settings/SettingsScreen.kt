package com.gang.piano.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.AppViewModel
import com.gang.piano.ui.ImportState
import com.gang.piano.ui.UpdateState
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val library = vm.library
    val settings = vm.settings
    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importPack(uri)
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onBack) { Text("返回") }
                Spacer(Modifier.weight(1f))
                Text("设置", style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.weight(1f))
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Section("曲库") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text("来源：${vm.sourceLabel}", style = MaterialTheme.typography.titleMedium)
                        if (library != null) {
                            Text("版本：${library.manifest.versionName}（${library.manifest.versionCode}）")
                            Text("曲目：${library.catalog.scores.size} 首")
                            Text("校验：${library.verifiedFiles}/${library.manifest.fileCount} 个文件")
                            Text("读取耗时：${library.elapsedMs} ms")
                        }
                    }
                }

                when (val state = vm.importState) {
                    ImportState.Running -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                        Spacer(Modifier.height(2.dp))
                        Text("正在校验并导入曲库包…", style = MaterialTheme.typography.bodySmall)
                    }
                    is ImportState.Success -> Text(
                        "导入成功：v${state.version}，${state.scoreCount} 首曲目已生效",
                        color = MaterialTheme.colorScheme.primary,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    is ImportState.Failed -> Column {
                        Text("导入失败：", color = MaterialTheme.colorScheme.error)
                        for (reason in state.reasons) {
                            Text("· $reason", color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    ImportState.Idle -> Unit
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { pickZip.launch("application/zip") }) {
                        Text("手动导入曲库包")
                    }
                    if (settings.importedVersion > 0) {
                        OutlinedButton(onClick = { vm.useBuiltinLibrary() }) {
                            Text("恢复内置曲库")
                        }
                    }
                }
                Text(
                    "导入包需为 full 全量包，逐文件 SHA-256 校验失败会保留当前曲库。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Section("播放") {
                Text("默认播放类型", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val options = listOf("demo" to "示范音频", "accompaniment" to "伴奏", "off" to "仅节拍器")
                    for ((key, label) in options) {
                        FilterChip(
                            selected = settings.defaultAudio == key,
                            onClick = { vm.updateSettings { it.copy(defaultAudio = key) } },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text("音频延迟校准：${settings.audioOffsetMs} ms", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = settings.audioOffsetMs.toFloat(),
                    onValueChange = { vm.updateSettings { s -> s.copy(audioOffsetMs = it.roundToInt()) } },
                    valueRange = -300f..300f,
                    steps = 11,
                    modifier = Modifier.fillMaxWidth()
                )
                Text(
                    "下次进入五线谱页或跟练页生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Section("显示") {
                SwitchRow("指法默认开启", settings.fingeringDefault) {
                    vm.updateSettings { s -> s.copy(fingeringDefault = it) }
                }
                SwitchRow("踏板默认开启", settings.pedalDefault) {
                    vm.updateSettings { s -> s.copy(pedalDefault = it) }
                }
                Text(
                    "没有练习记录的曲目按这里的默认值显示；练过之后以练习记录为准。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Section("更新") {
                OutlinedTextField(
                    value = settings.updateUrl,
                    onValueChange = { vm.updateSettings { s -> s.copy(updateUrl = it) } },
                    label = { Text("曲库更新地址") },
                    placeholder = { Text("http://192.168.1.10:8000") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                val busy = vm.updateState is UpdateState.Checking || vm.updateState is UpdateState.Downloading
                OutlinedButton(
                    onClick = { vm.checkUpdate() },
                    enabled = settings.updateUrl.isNotBlank() && !busy
                ) { Text("立即检查更新") }

                when (val state = vm.updateState) {
                    UpdateState.Checking -> Text(
                        "正在检查更新…",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    is UpdateState.Downloading -> Column {
                        LinearProgressIndicator(
                            progress = { state.progress / 100f },
                            modifier = Modifier.fillMaxWidth().height(4.dp)
                        )
                        Text("正在下载更新包：${state.progress}%", style = MaterialTheme.typography.bodySmall)
                    }
                    is UpdateState.Updated -> Text(
                        "已更新到 ${state.versionName}（${state.version}），${state.scoreCount} 首曲目" +
                            if (state.note.isEmpty()) "" else " · ${state.note}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    is UpdateState.NoUpdate -> Text(
                        state.reason ?: "已是最新版本",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    UpdateState.Idle -> Text(
                        "填好局域网地址后，启动 App 会自动检查；电脑没开机不会阻塞使用。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Section("关于") {
                Text("钢琴谱收录与跟练 App · 0.1.0（切片 2）", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "内置曲谱仅作演示。导入的曲库包与曲谱请自行确认版权，仅限个人使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
