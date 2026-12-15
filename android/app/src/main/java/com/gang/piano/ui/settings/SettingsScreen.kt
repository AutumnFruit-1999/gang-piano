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
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gang.piano.R
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandColorScheme
import com.gang.piano.ui.ImportState
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    libraryVm: LibraryViewModel,
    onBack: () -> Unit,
) {
    val library = libraryVm.library
    val settings = vm.settings
    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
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
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }

        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.lg),
            verticalArrangement = Arrangement.spacedBy(Space.xl),
        ) {
            Section("曲库") {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(Space.lg), verticalArrangement = Arrangement.spacedBy(Space.sm)) {
                        Text(
                            stringResource(R.string.settings_source_label, libraryVm.sourceLabel),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        if (library != null) {
                            Text(
                                stringResource(
                                    R.string.settings_version_label,
                                    library.manifest.versionName,
                                    library.manifest.versionCode,
                                ),
                            )
                            Text(stringResource(R.string.settings_scores_count, library.catalog.scores.size))
                            Text(
                                stringResource(
                                    R.string.settings_verified_files,
                                    library.verifiedFiles,
                                    library.manifest.fileCount,
                                ),
                            )
                            Text(stringResource(R.string.settings_load_elapsed, library.elapsedMs))
                        }
                    }
                }

                when (val state = vm.importState) {
                    ImportState.Running -> {
                        LinearProgressIndicator(Modifier.fillMaxWidth().height(4.dp))
                        Spacer(Modifier.height(Space.xs))
                        Text("正在校验并导入曲库包…", style = MaterialTheme.typography.bodySmall)
                    }
                    is ImportState.Success ->
                        Text(
                            stringResource(R.string.settings_import_success, state.version, state.scoreCount),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    is ImportState.Failed ->
                        Column {
                            Text("导入失败：", color = MaterialTheme.colorScheme.error)
                            for (reason in state.reasons) {
                                Text(
                                    "· $reason",
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                )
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
                    stringResource(R.string.settings_import_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("播放") {
                SwitchRow("音频按需下载", settings.audioOnDemand) {
                    vm.updateSettings { s -> s.copy(audioOnDemand = it) }
                }
                Text(
                    "开启后音轨不直接播放，需要在曲目详情页点「下载音频」；已下载的会保留在本机。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.sm))
                Text("默认播放类型", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val options =
                        listOf(
                            "demo" to stringResource(R.string.settings_audio_source_demo),
                            "accompaniment" to stringResource(R.string.settings_audio_source_accompaniment),
                            "off" to stringResource(R.string.settings_audio_source_off),
                        )
                    for ((key, label) in options) {
                        FilterChip(
                            selected = settings.defaultAudio.key == key,
                            onClick = { vm.updateSettings { it.copy(defaultAudio = AudioSource.ofKey(key)) } },
                            label = { Text(label) },
                        )
                    }
                }
                Spacer(Modifier.height(Space.sm))
                Text(
                    stringResource(R.string.settings_audio_offset, settings.audioOffsetMs),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = settings.audioOffsetMs.toFloat(),
                    onValueChange = { vm.updateSettings { s -> s.copy(audioOffsetMs = it.roundToInt()) } },
                    valueRange = -300f..300f,
                    steps = 11,
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "下次进入五线谱页或跟练页生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(Space.sm))
                Text("左右手配色", style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                    val colorLabels =
                        mapOf(
                            "blue_orange" to stringResource(R.string.settings_color_blue_orange),
                            "green_purple" to stringResource(R.string.settings_color_green_purple),
                            "red_teal" to stringResource(R.string.settings_color_red_teal),
                        )
                    for ((key, label) in colorLabels) {
                        FilterChip(
                            selected = settings.handColorScheme.key == key,
                            onClick = {
                                vm.updateSettings { s -> s.copy(handColorScheme = HandColorScheme.ofKey(key)) }
                            },
                            label = { Text(label) },
                        )
                    }
                }
                Text(
                    "三组配色都通过了色弱友好对比度测试，重新进入练习页面后生效。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Section("服务器") {
                OutlinedTextField(
                    value = settings.updateUrl,
                    onValueChange = { vm.updateSettings { s -> s.copy(updateUrl = it) } },
                    label = { Text("服务器地址") },
                    placeholder = { Text(stringResource(R.string.settings_server_placeholder)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(Space.sm))
                OutlinedButton(
                    onClick = { vm.testConnection() },
                    enabled = settings.updateUrl.isNotBlank(),
                ) { Text("测试连接") }
                // 显示连接测试结果
                val testResult = vm.connectionTestResult
                if (testResult != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        testResult,
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            when {
                                testResult.startsWith("✅") -> MaterialTheme.colorScheme.primary
                                testResult.startsWith("⏳") -> MaterialTheme.colorScheme.onSurfaceVariant
                                else -> MaterialTheme.colorScheme.error
                            },
                    )
                }
                Spacer(Modifier.height(Space.xs))
                // 显示连接状态
                val onlineError = libraryVm.onlineSource?.lastError
                val errText = libraryVm.error
                if (libraryVm.isOnlineMode && (onlineError != null || errText != null)) {
                    Text(
                        "❌ ${onlineError ?: errText}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                } else {
                    Text(
                        if (libraryVm.isOnlineMode) {
                            "✅ 在线模式已启用。返回曲库页下拉刷新获取最新曲目。"
                        } else {
                            "填写服务器地址后，曲目将从服务器在线获取。"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color =
                            if (libraryVm.isOnlineMode) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                    )
                }
            }

            Section("钢琴音色") {
                val sf2 = vm.soundFontSynth

                // 加法合成（内置，始终可用）
                val useSynth = !sf2.sf2Loaded
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(
                        selected = useSynth,
                        onClick = { /* 加法合成是默认后备 */ },
                    )
                    Column(Modifier.weight(1f).padding(start = Space.xs)) {
                        Text("加法合成（内置）", style = MaterialTheme.typography.bodyMedium)
                        Text(
                            "数学合成钢琴音色，无需下载，音质较简单",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                // 服务器上的 SF2 音色列表
                val fonts = vm.availableSoundFonts
                val downloading = vm.sf2DownloadingFile
                for (font in fonts) {
                    val isCurrent = sf2.sf2Loaded && sf2.currentSf2 == font.filename
                    val isDownloading = downloading == font.filename
                    val cached = sf2.isCached(font.filename)
                    val sizeMb = "%.1f".format(font.size / (1024.0 * 1024.0))
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = isCurrent,
                            onClick = {
                                if (!isCurrent && downloading == null) {
                                    vm.switchSoundFont(font.filename)
                                }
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
                                LinearProgressIndicator(
                                    Modifier.fillMaxWidth().height(2.dp).padding(top = 2.dp),
                                )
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

                // 显示错误信息
                val err = vm.sf2Error
                if (err != null) {
                    Spacer(Modifier.height(Space.xs))
                    Text(
                        "❌ $err",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                if (fonts.isEmpty() && libraryVm.isOnlineMode) {
                    OutlinedButton(onClick = { vm.refreshSoundFontList() }) {
                        Text("刷新音色列表")
                    }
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

            Section("关于") {
                Text(stringResource(R.string.settings_about), style = MaterialTheme.typography.bodyMedium)
                Text(
                    "曲谱版权归原作者所有，导入的曲库包与曲谱请自行确认版权，仅限个人使用。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Section(
    title: String,
    content: @Composable () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.sm)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        content()
    }
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onChange)
    }
}
