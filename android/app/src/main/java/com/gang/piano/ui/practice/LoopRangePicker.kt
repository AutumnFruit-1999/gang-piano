package com.gang.piano.ui.practice

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.gang.piano.ui.theme.BrandRedAccent
import com.gang.piano.ui.theme.Space
import kotlin.math.roundToInt

private const val HANDLE_SIZE_DP = 24
private const val TRACK_HEIGHT_DP = 6
private const val HIGHLIGHT_ALPHA = 0.2f

/**
 * AB 循环进度条拖拽手柄。两个可拖拽手柄（A / B），中间区域高亮。
 *
 * - 手柄吸附到小节边界
 * - A ≥ B 时松手弹回原位 + 提示（零兜底）
 * - 保留"清除循环"按钮
 */
@Suppress("LongMethod", "CyclomaticComplexMethod")
@Composable
fun LoopRangePicker(
    loopA: Int?,
    loopB: Int?,
    measureCount: Int,
    onLoopChange: (Int?, Int?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val a = loopA ?: 0
    val b = loopB ?: (measureCount - 1).coerceAtLeast(1)
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(modifier.padding(horizontal = Space.lg, vertical = Space.sm)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text =
                    if (loopA != null && loopB != null) {
                        "循环第 ${loopA + 1}–${loopB + 1} 小节"
                    } else {
                        "拖动 A/B 手柄设置循环范围"
                    },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.weight(1f))
            if (loopA != null && loopB != null) {
                TextButton(onClick = { onLoopChange(null, null) }) {
                    Text("清除循环", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        errorMessage?.let {
            Text(
                text = it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
            )
        }

        Spacer(Modifier.height(Space.xs))

        BoxWithConstraints(Modifier.fillMaxWidth().height(HANDLE_SIZE_DP.dp)) {
            val widthPx = with(LocalDensity.current) { maxWidth.toPx() }
            val handlePx = with(LocalDensity.current) { HANDLE_SIZE_DP.dp.toPx() }
            val trackRange = widthPx - handlePx

            fun measureToX(measure: Int): Float =
                if (measureCount <= 1) {
                    0f
                } else {
                    (measure.toFloat() / (measureCount - 1)) * trackRange
                }

            fun xToMeasure(x: Float): Int =
                if (measureCount <= 1) {
                    0
                } else {
                    ((x / trackRange) * (measureCount - 1)).roundToInt().coerceIn(0, measureCount - 1)
                }

            var dragA by remember(a) { mutableFloatStateOf(measureToX(a)) }
            var dragB by remember(b) { mutableFloatStateOf(measureToX(b)) }
            var draggingA by remember { mutableStateOf(false) }
            var draggingB by remember { mutableStateOf(false) }
            val savedA = remember { mutableFloatStateOf(dragA) }
            val savedB = remember { mutableFloatStateOf(dragB) }

            val trackTop = (HANDLE_SIZE_DP.dp - TRACK_HEIGHT_DP.dp) / 2

            // 轨道背景
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(TRACK_HEIGHT_DP.dp)
                    .offset(y = trackTop)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        MaterialTheme.shapes.small,
                    ),
            )

            // 高亮区域
            val highlightStart = minOf(dragA, dragB) + handlePx / 2
            val highlightEnd = maxOf(dragA, dragB) + handlePx / 2
            if (highlightEnd > highlightStart) {
                val startDp = with(LocalDensity.current) { highlightStart.toDp() }
                val widthDp = with(LocalDensity.current) { (highlightEnd - highlightStart).toDp() }
                Box(
                    Modifier
                        .offset(x = startDp, y = trackTop)
                        .width(widthDp)
                        .height(TRACK_HEIGHT_DP.dp)
                        .background(BrandRedAccent.copy(alpha = HIGHLIGHT_ALPHA)),
                )
            }

            // A 手柄
            HandleDot(
                label = "A",
                offsetX = dragA,
                onDragStart = {
                    savedA.floatValue = dragA
                    draggingA = true
                    errorMessage = null
                },
                onDrag = { delta ->
                    dragA = (dragA + delta).coerceIn(0f, trackRange)
                },
                onDragEnd = {
                    draggingA = false
                    val newA = xToMeasure(dragA)
                    val newB = xToMeasure(dragB)
                    if (newA >= newB) {
                        errorMessage = "A 必须早于 B"
                        dragA = savedA.floatValue
                    } else {
                        errorMessage = null
                        dragA = measureToX(newA)
                        onLoopChange(newA, newB)
                    }
                },
            )

            // B 手柄
            HandleDot(
                label = "B",
                offsetX = dragB,
                onDragStart = {
                    savedB.floatValue = dragB
                    draggingB = true
                    errorMessage = null
                },
                onDrag = { delta ->
                    dragB = (dragB + delta).coerceIn(0f, trackRange)
                },
                onDragEnd = {
                    draggingB = false
                    val newA = xToMeasure(dragA)
                    val newB = xToMeasure(dragB)
                    if (newB <= newA) {
                        errorMessage = "A 必须早于 B"
                        dragB = savedB.floatValue
                    } else {
                        errorMessage = null
                        dragB = measureToX(newB)
                        onLoopChange(newA, newB)
                    }
                },
            )
        }
    }
}

@Composable
private fun HandleDot(
    label: String,
    offsetX: Float,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    Surface(
        color = BrandRedAccent,
        shape = CircleShape,
        modifier =
            Modifier
                .size(HANDLE_SIZE_DP.dp)
                .offset { IntOffset(offsetX.roundToInt(), 0) }
                .pointerInput(Unit) {
                    detectDragGestures(
                        onDragStart = { onDragStart() },
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd,
                    ) { change, dragAmount ->
                        change.consume()
                        onDrag(dragAmount.x)
                    }
                },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(HANDLE_SIZE_DP.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
    }
}
