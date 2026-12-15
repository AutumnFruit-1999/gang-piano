package com.gang.piano.ui.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gang.piano.domain.AudioSource
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.KeyboardRange
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.theme.Space

/**
 * 跟练页「更多面板」（ModalBottomSheet）。
 *
 * 收纳低频设置：音源、手、音域、指法、踏板、AB 循环、谱面、全屏、跳转五线谱页。
 */
@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun PracticeMorePanel(
    audioSource: AudioSource,
    onAudioSource: (AudioSource) -> Unit,
    handMode: HandMode,
    onHandMode: (HandMode) -> Unit,
    rangeMode: KeyboardRange,
    onRangeMode: (KeyboardRange) -> Unit,
    fingeringVisible: Boolean,
    onFingering: (Boolean) -> Unit,
    pedalVisible: Boolean,
    onPedal: (Boolean) -> Unit,
    panelExpanded: Boolean,
    onTogglePanel: () -> Unit,
    loopA: Int?,
    loopB: Int?,
    onLoopPickerToggle: () -> Unit,
    fullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onOpenScore: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(Modifier.padding(horizontal = Space.lg).padding(bottom = Space.xl)) {
            // 音源
            SectionLabel("音源")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                AudioSource.entries.forEach { source ->
                    FilterChip(
                        selected = audioSource == source,
                        onClick = { onAudioSource(source) },
                        label = { Text(source.label) },
                    )
                }
            }

            SectionDivider()

            // 手
            SectionLabel("分手模式")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                HandMode.entries.forEach { mode ->
                    FilterChip(
                        selected = handMode == mode,
                        onClick = { onHandMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }

            SectionDivider()

            // 音域
            SectionLabel("音域")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                KeyboardRange.entries.forEach { mode ->
                    FilterChip(
                        selected = rangeMode == mode,
                        onClick = { onRangeMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }

            SectionDivider()

            // 显示开关
            SwitchRow("指法", fingeringVisible) { onFingering(it) }
            SwitchRow("踏板", pedalVisible) { onPedal(it) }
            SwitchRow("谱面面板", panelExpanded) {
                onTogglePanel()
            }

            SectionDivider()

            // AB 循环
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    if (loopA != null && loopB != null) "AB 循环 ${loopA + 1}–${loopB + 1}" else "AB 循环",
                    style = MaterialTheme.typography.bodyMedium,
                )
                TextButton(onClick = onLoopPickerToggle) {
                    Text(if (loopA != null) "修改" else "设置")
                }
            }

            SectionDivider()

            // 全屏 / 跳转
            SwitchRow("全屏模式", fullscreen) { onToggleFullscreen() }
            Spacer(Modifier.height(Space.sm))
            TextButton(onClick = onOpenScore, modifier = Modifier.fillMaxWidth()) {
                Text("跳转五线谱页")
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = Space.xs),
    )
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(Modifier.padding(vertical = Space.sm))
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = Space.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
