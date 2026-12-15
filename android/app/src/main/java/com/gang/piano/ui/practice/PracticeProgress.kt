package com.gang.piano.ui.practice

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.Space

private const val TRACK_HEIGHT_DP = 4
private const val TICK_INTERVAL = 4

/**
 * 练习进度条。
 *
 * - 显示 playheadMs / durationMs 进度
 * - 叠加小节刻度（每 4 小节一个 tick）
 * - 点击/拖拽 → seekTo
 * - 已练过的区间用浅色标出
 */
@Suppress("LongMethod", "LongParameterList")
@Composable
fun PracticeProgress(
    playheadMs: Long,
    durationMs: Long,
    totalMeasures: Int,
    lastPracticedMeasure: Int,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .height(TRACK_HEIGHT_DP.dp + Space.sm * 2)
            .pointerInput(durationMs) {
                detectTapGestures { offset ->
                    if (durationMs <= 0) return@detectTapGestures
                    val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                    onSeek((fraction * durationMs).toLong())
                }
            },
    ) {
        val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
        val progress = if (durationMs > 0) (playheadMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
        val practicedProgress =
            if (totalMeasures > 0) {
                (lastPracticedMeasure.toFloat() / totalMeasures).coerceIn(0f, 1f)
            } else {
                0f
            }

        // 轨道背景
        Box(
            Modifier
                .fillMaxWidth()
                .height(TRACK_HEIGHT_DP.dp)
                .background(
                    MaterialTheme.colorScheme.surfaceVariant,
                    MaterialTheme.shapes.small,
                ),
        )

        // 已练过区间
        if (practicedProgress > 0f) {
            val practicedDp = with(LocalDensity.current) { (practicedProgress * widthPx).toDp() }
            Box(
                Modifier
                    .width(practicedDp)
                    .height(TRACK_HEIGHT_DP.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.shapes.small,
                    ),
            )
        }

        // 当前进度
        val progressDp = with(LocalDensity.current) { (progress * widthPx).toDp() }
        Box(
            Modifier
                .width(progressDp)
                .height(TRACK_HEIGHT_DP.dp)
                .background(
                    MaterialTheme.colorScheme.primary,
                    MaterialTheme.shapes.small,
                ),
        )

        // 小节刻度
        if (totalMeasures > TICK_INTERVAL) {
            for (i in TICK_INTERVAL until totalMeasures step TICK_INTERVAL) {
                val tickX = (i.toFloat() / totalMeasures) * widthPx
                val tickDp = with(LocalDensity.current) { tickX.toDp() }
                Box(
                    Modifier
                        .offset(x = tickDp)
                        .width(1.dp)
                        .height(TRACK_HEIGHT_DP.dp)
                        .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)),
                )
            }
        }
    }
}
