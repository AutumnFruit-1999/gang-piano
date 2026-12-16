package com.gang.piano.ui.score

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import com.gang.piano.domain.HandMode
import com.gang.piano.ui.component.GangSlider
import com.gang.piano.ui.playback.label
import com.gang.piano.ui.theme.Space
import java.util.Locale
import kotlin.math.roundToInt

private const val ZOOM_PERCENT_FACTOR = 100

/** 谱面页调速下限：原曲 BPM 的 50%。 */
private const val SCORE_MIN_SPEED_RATIO = 0.5

/**
 * 五线谱页「更多面板」。
 *
 * 收纳：手 / 指法 / 踏板 / 缩放 / 双页 / 明暗 / 速度 / 跳转跟练页。
 */
@Suppress("LongParameterList", "LongMethod")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ScoreMorePanel(
    handMode: HandMode,
    onHandMode: (HandMode) -> Unit,
    fingeringVisible: Boolean,
    onFingering: (Boolean) -> Unit,
    pedalVisible: Boolean,
    onPedal: (Boolean) -> Unit,
    zoom: Float,
    onZoom: (Float) -> Unit,
    doublePage: Boolean,
    onDoublePage: (Boolean) -> Unit,
    dark: Boolean,
    onDark: (Boolean) -> Unit,
    bpm: Int,
    originalBpm: Int,
    onBpmChange: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(Modifier.padding(horizontal = com.gang.piano.ui.theme.Space.lg).padding(bottom = Space.xl)) {
            // 手
            SectionLabel("分手模式")
            Row(horizontalArrangement = Arrangement.spacedBy(Space.sm)) {
                HandMode.entries.forEach { mode ->
                    androidx.compose.material3.FilterChip(
                        selected = handMode == mode,
                        onClick = { onHandMode(mode) },
                        label = { Text(mode.label) },
                    )
                }
            }

            SectionDivider()

            SwitchRow("指法", fingeringVisible) { onFingering(it) }
            SwitchRow("踏板", pedalVisible) { onPedal(it) }

            SectionDivider()

            // 缩放
            Text("缩放", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                GangSlider(
                    value = zoom,
                    onValueChange = onZoom,
                    valueRange = 0.5f..2.0f,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.sm))
                Text(
                    String.format(Locale.US, "%.0f%%", zoom * ZOOM_PERCENT_FACTOR),
                    style = MaterialTheme.typography.bodySmall,
                )
            }

            SectionDivider()

            SwitchRow("双页模式", doublePage) { onDoublePage(it) }
            SwitchRow("深色模式", dark) { onDark(it) }

            SectionDivider()

            // 速度（真实 BPM：原曲 BPM 的 50%–100%）
            Text("速度", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically) {
                val minBpm = (originalBpm * SCORE_MIN_SPEED_RATIO).roundToInt().coerceAtLeast(1)
                GangSlider(
                    value = bpm.toFloat(),
                    onValueChange = { onBpmChange(it.roundToInt()) },
                    valueRange = minBpm.toFloat()..originalBpm.coerceAtLeast(minBpm + 1).toFloat(),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(Space.sm))
                Text(
                    "BPM $bpm" + if (bpm >= originalBpm) " · 原速" else "",
                    style = MaterialTheme.typography.bodySmall,
                )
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
        modifier =
            androidx.compose.ui.Modifier
                .padding(vertical = Space.xs),
    )
}

@Composable
private fun SectionDivider() {
    HorizontalDivider(
        androidx.compose.ui.Modifier
            .padding(vertical = Space.sm),
    )
}

@Composable
private fun SwitchRow(
    label: String,
    checked: Boolean,
    onToggle: (Boolean) -> Unit,
) {
    Row(
        androidx.compose.ui.Modifier
            .fillMaxWidth()
            .padding(vertical = Space.xs),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium)
        Switch(checked = checked, onCheckedChange = onToggle)
    }
}
