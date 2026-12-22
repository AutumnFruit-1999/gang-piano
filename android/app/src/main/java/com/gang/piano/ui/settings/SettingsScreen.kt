package com.gang.piano.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import com.gang.piano.R
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandColorScheme
import com.gang.piano.ui.library.LibraryViewModel
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun SettingsScreen(
    vm: SettingsViewModel,
    libraryVm: LibraryViewModel,
    onBack: () -> Unit,
) {
    val settings = vm.settings
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.refreshCacheSize() }
    val pickZip =
        rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            if (uri != null) vm.importPack(uri)
        }

    var selected by remember { mutableStateOf("播放偏好") }
    val sections = listOf("播放偏好", "显示偏好", "曲库与连接", "音色管理", "存储空间", "关于")
    Column(Modifier.fillMaxSize().padding(Space.xl)) {
        Text(
            "A ROOM OF YOUR OWN",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(Space.sm))
        androidx.compose.material3.TextButton(onClick = onBack) { Text("返回曲库") }
        Text("让琴房，合你心意。", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(Space.xl))
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            items(sections.size) { index ->
                FilterChip(
                    selected = selected == sections[index],
                    onClick = { selected = sections[index] },
                    label = { Text(sections[index]) },
                )
            }
        }
        Spacer(Modifier.height(Space.lg))
        androidx.compose.material3.OutlinedCard(
            modifier = Modifier.fillMaxWidth().weight(1f),
            colors =
                androidx.compose.material3.CardDefaults.outlinedCardColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
        ) {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(Space.xl),
                verticalArrangement = Arrangement.spacedBy(Space.xl),
            ) {
                when (selected) {
                    "播放偏好" -> PlaybackSection(settings, vm)
                    "显示偏好" -> DisplaySection(settings, vm)
                    "曲库与连接" -> {
                        LibrarySection(libraryVm, vm, pickZip = { pickZip.launch("application/zip") })
                        ServerSection(settings, vm, libraryVm)
                    }
                    "音色管理" -> SoundFontSection(vm, libraryVm)
                    "存储空间" -> CacheSection(vm.cacheSizeBytes, vm::clearCache)
                    else -> AboutSection()
                }
            }
        }
    }
}

@Composable
private fun PlaybackSection(
    settings: com.gang.piano.domain.Settings,
    vm: SettingsViewModel,
) {
    SettingsSection("播放") {
        SwitchRow("音频按需下载", settings.audioOnDemand) { vm.updateSettings { s -> s.copy(audioOnDemand = it) } }
        HintText("开启后音轨不直接播放，需要在曲目详情页点「下载音频」。")
        Spacer(Modifier.height(Space.sm))
        Text("默认播放类型", style = MaterialTheme.typography.bodyMedium)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            for (source in AudioSource.entries) {
                FilterChip(
                    selected = settings.defaultAudio == source,
                    onClick = { vm.updateSettings { it.copy(defaultAudio = source) } },
                    label = { Text(source.label) },
                )
            }
        }
        Spacer(Modifier.height(Space.sm))
        Text(stringResource(R.string.settings_audio_offset, settings.audioOffsetMs))
        androidx.compose.material3.Slider(
            value = settings.audioOffsetMs.toFloat(),
            onValueChange = { vm.updateSettings { s -> s.copy(audioOffsetMs = it.roundToInt()) } },
            valueRange = -300f..300f,
            steps = 11,
            modifier = Modifier.fillMaxWidth(),
        )
        HintText("下次进入五线谱页或跟练页生效。")
    }
}

@Composable
private fun DisplaySection(
    settings: com.gang.piano.domain.Settings,
    vm: SettingsViewModel,
) {
    SettingsSection("显示") {
        SwitchRow("指法默认开启", settings.fingeringDefault) { vm.updateSettings { s -> s.copy(fingeringDefault = it) } }
        SwitchRow("踏板默认开启", settings.pedalDefault) { vm.updateSettings { s -> s.copy(pedalDefault = it) } }
        HintText("没有练习记录的曲目按默认值显示；练过之后以练习记录为准。")
        Spacer(Modifier.height(Space.sm))
        Text("左右手配色", style = MaterialTheme.typography.bodyMedium)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
            val labels =
                mapOf(
                    "blue_orange" to stringResource(R.string.settings_color_blue_orange),
                    "green_purple" to stringResource(R.string.settings_color_green_purple),
                    "red_teal" to stringResource(R.string.settings_color_red_teal),
                )
            for ((key, label) in labels) {
                FilterChip(
                    selected = settings.handColorScheme.key == key,
                    onClick = { vm.updateSettings { s -> s.copy(handColorScheme = HandColorScheme.ofKey(key)) } },
                    label = { Text(label) },
                )
            }
        }
        HintText("三组配色都通过了色弱友好对比度测试，重新进入练习页面后生效。")
    }
}

@Composable
private fun ServerSection(
    settings: com.gang.piano.domain.Settings,
    vm: SettingsViewModel,
    libraryVm: LibraryViewModel,
) {
    SettingsSection("服务器") {
        OutlinedTextField(
            value = settings.updateUrl,
            onValueChange = { vm.updateSettings { s -> s.copy(updateUrl = it) } },
            label = { Text("服务器地址") },
            placeholder = { Text(stringResource(R.string.settings_server_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(Space.sm))
        OutlinedButton(onClick = { vm.testConnection() }, enabled = settings.updateUrl.isNotBlank()) {
            Text("测试连接")
        }
        val testResult = vm.connectionTestResult
        if (testResult != null) {
            Spacer(Modifier.height(Space.xs))
            Text(testResult, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        HintText(if (libraryVm.isOnlineMode) "在线模式已启用。" else "填写服务器地址后，曲目将从服务器在线获取。")
    }
}

@Composable
private fun HintText(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
