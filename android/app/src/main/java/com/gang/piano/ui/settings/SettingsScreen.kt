package com.gang.piano.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val library = vm.library
    val settings = vm.settings
    val pickZip = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.importPack(uri)
    }

    Column(Modifier.fillMaxSize()) {
        Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 1.dp, shadowElevation = 2.dp) {
            Box(Modifier.fillMaxWidth().padding(horizontal = Space.sm, vertical = Space.sm)) {
                TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterStart)) {
                    Text("返回")
                }
                Text(
                    "设置",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.align(Alignment.Center)
                )
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.xl)
        ) {
            Section("曲库") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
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
                        Spacer(Modifier.height(Space.xs))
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

                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    Button(onClick = { pickZip.launch("application/zip") }) {
                        Text("手动导入曲库包")
                    }
                    if (settings.importedVersion > 0) {
                        OutlinedButton(onClick = { vm.resetToOnlineSource() }) {
                            Text("恢复在线模式")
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
                SwitchRow("音频按需下载", settings.audioOnDemand) {
                    vm.updateSettings { s -> s.copy(audioOnDemand = it) }
                }
                Text(
                    "开启后音轨不直接播放，需要在曲目详情页点「下载音频」；已下载的会保留在本机。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(Space.sm))
                Text("默认播放类型", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val options = listOf("demo" to "示范音频", "accompaniment" to "伴奏", "off" to "仅节拍器")
                    for ((key, label) in options) {
                        FilterChip(
                            selected = settings.defaultAudio == key,
                            onClick = { vm.updateSettings { it.copy(defaultAudio = key) } },
                            label = { Text(label) }
                        )
                    }
                }
                Spacer(Modifier.height(Space.sm))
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
                Spacer(Modifier.height(Space.sm))
                Text("左右手配色", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val colorLabels = mapOf(
                        "blue_orange" to "蓝/橙",
                        "green_purple" to "绿/紫",
                        "red_teal" to "红/青"
                    )
                    for ((key, label) in colorLabels) {
                        FilterChip(
                            selected = settings.handColorScheme == key,
                            onClick = { vm.updateSettings { s -> s.copy(handColorScheme = key) } },
                            label = { Text(label) }
                        )
                    }
                }
                Text(
                    "三组配色都通过了色弱友好对比度测试，重新进入练习页面后生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Section("服务器") {
                OutlinedTextField(
                    value = settings.updateUrl,
                    onValueChange = { vm.updateSettings { s -> s.copy(updateUrl = it) } },
                    label = { Text("服务器地址") },
                    placeholder = { Text("http://192.168.1.10:9999") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(Space.sm))
                OutlinedButton(
                    onClick = { vm.testConnection() },
                    enabled = settings.updateUrl.isNotBlank()
                ) { Text("测试连接") }
                // 显示连接测试结果
                val testResult = vm.connectionTestResult
                if (testResult != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        testResult,
                        style = MaterialTheme.typography.bodySmall,
                        color = when {
                            testResult.startsWith("✅") -> MaterialTheme.colorScheme.primary
                            testResult.startsWith("⏳") -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.error
                        }
                    )
                }
                Spacer(Modifier.height(Space.xs))
                // 显示连接状态
                val onlineError = vm.onlineSource?.lastError
                val errText = vm.error
                if (vm.isOnlineMode && (onlineError != null || errText != null)) {
                    Text(
                        "❌ ${onlineError ?: errText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Text(
                        if (vm.isOnlineMode)
                            "✅ 在线模式已启用。返回曲库页下拉刷新获取最新曲目。"
                        else
                            "填写服务器地址后，曲目将从服务器在线获取。",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (vm.isOnlineMode)
                            MaterialTheme.colorScheme.primary
                        else
                            MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Section("钢琴音色") {
                val sf2 = vm.soundFontSynth
                val statusColor = when {
                    sf2.sf2Loaded -> MaterialTheme.colorScheme.primary
                    sf2.loadStatus.contains("下载") -> MaterialTheme.colorScheme.onSurfaceVariant
                    else -> MaterialTheme.colorScheme.error
                }
                Text(
                    "状态：${sf2.loadStatus}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = statusColor
                )
                if (sf2.sf2Loaded) {
                    Text(
                        "✅ 当前音色：${sf2.currentSf2}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Text(
                        "⚠️ 未加载音色，合成模式使用加法合成（电子音）。配置服务器后自动下载。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // 可用音色列表
                val fonts = vm.availableSoundFonts
                if (fonts.isNotEmpty()) {
                    Spacer(Modifier.height(Space.sm))
                    Text("可用音色：", style = MaterialTheme.typography.bodyMedium)
                    for (font in fonts) {
                        val isCurrent = sf2.currentSf2 == font.filename
                        val cached = sf2.isCached(font.filename)
                        val sizeMb = "%.1f".format(font.size / (1024.0 * 1024.0))
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    font.label + if (isCurrent) " ✓" else "",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (isCurrent) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface,
                                    fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                )
                                Text(
                                    "${sizeMb}MB" + if (font.description.isNotEmpty()) " · ${font.description}" else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!isCurrent) {
                                OutlinedButton(
                                    onClick = { vm.switchSoundFont(font.filename) },
                                    enabled = !vm.sf2Downloading
                                ) {
                                    Text(if (cached) "切换" else "下载")
                                }
                            }
                        }
                    }
                    if (vm.sf2Downloading) {
                        Spacer(Modifier.height(Space.xs))
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp))
                    }
                } else if (vm.isOnlineMode) {
                    OutlinedButton(onClick = { vm.refreshSoundFontList() }) {
                        Text("刷新音色列表")
                    }
                }
            }

            Section("关于") {
                Text("钢琴谱收录与跟练 App · 0.1.0（切片 8）", style = MaterialTheme.typography.bodyMedium)
                Text(
                    "曲谱版权归原作者所有，导入的曲库包与曲谱请自行确认版权，仅限个人使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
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
