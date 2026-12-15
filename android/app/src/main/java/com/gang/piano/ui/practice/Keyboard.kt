package com.gang.piano.ui.practice

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import com.gang.piano.domain.PianoLayout
import com.gang.piano.ui.midiLabel
import com.gang.piano.ui.theme.HandColors
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.RightHandColor

/**
 * 88 键参考键盘。按当前音域裁剪，当前音符对应琴键高亮。
 * 左右手用不同颜色，和下落区保持一致。
 */
@Composable
fun PianoKeyboard(
    low: Int,
    high: Int,
    activeLeft: Set<Int>,
    activeRight: Set<Int>,
    handColors: HandColors? = null,
    modifier: Modifier = Modifier,
    onKeyTap: (Int) -> Unit = {},
) {
    val rightColor = handColors?.right ?: RightHandColor
    val leftColor = handColors?.left ?: LeftHandColor
    val labelPaint =
        android.graphics.Paint().apply {
            color = android.graphics.Color.parseColor("#7A7A85")
            textSize = 24f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }

    val maxKeyWidth = with(LocalDensity.current) { PracticeMetrics.KeyMaxWidth.toPx() }

    Canvas(
        modifier =
            modifier.pointerInput(low, high, maxKeyWidth) {
                detectTapGestures { offset ->
                    val layout = PianoLayout(low, high, size.width.toFloat(), maxKeyWidth)
                    val midi = findKeyAt(layout, offset, size.height.toFloat())
                    if (midi != null) onKeyTap(midi)
                }
            },
    ) {
        val w = size.width
        val h = size.height
        val layout = PianoLayout(low, high, w, maxKeyWidth)

        // 白键
        for (midi in layout.whiteKeys) {
            val left = layout.whiteLeft(midi)
            val isActive = midi in activeLeft || midi in activeRight
            val tint =
                when {
                    midi in activeRight -> rightColor
                    midi in activeLeft -> leftColor
                    else -> Color.White
                }
            drawRect(
                color = if (isActive) tint.copy(alpha = 0.85f) else Color.White,
                topLeft = Offset(left, 0f),
                size = Size(layout.whiteWidth - 1.2f, h),
            )
            drawRect(
                color = Color(0xFFD8D4CC),
                topLeft = Offset(left, 0f),
                size = Size(layout.whiteWidth - 1.2f, h),
                style = Stroke(width = 1.2f),
            )
            // C 键标个音名，方便定位
            if (((midi % 12) + 12) % 12 == 0) {
                drawContext.canvas.nativeCanvas.drawText(
                    midiLabel(midi),
                    left + layout.whiteWidth / 2f,
                    h - 10f,
                    labelPaint,
                )
            }
        }

        // 黑键
        for (midi in low..high) {
            if (layout.isWhite(midi)) continue
            val left = layout.blackLeft(midi)
            val isActive = midi in activeLeft || midi in activeRight
            val tint =
                when {
                    midi in activeRight -> rightColor
                    midi in activeLeft -> leftColor
                    else -> Color(0xFF23252B)
                }
            drawRect(
                color = if (isActive) tint else Color(0xFF23252B),
                topLeft = Offset(left, 0f),
                size = Size(layout.blackWidth, h * layout.blackHeightRatio),
            )
            if (isActive) {
                drawRect(
                    color = Color.White.copy(alpha = 0.35f),
                    topLeft = Offset(left, 0f),
                    size = Size(layout.blackWidth, h * layout.blackHeightRatio),
                    style = Stroke(width = 1.5f),
                )
            }
        }
    }
}

/** 点击落在哪个键上：先判黑键（它压在白键上面）。 */
private fun findKeyAt(
    layout: PianoLayout,
    offset: Offset,
    height: Float,
): Int? {
    val blackHeight = height * layout.blackHeightRatio
    if (offset.y <= blackHeight) {
        for (midi in layout.low..layout.high) {
            if (layout.isWhite(midi)) continue
            val left = layout.blackLeft(midi)
            if (offset.x >= left && offset.x <= left + layout.blackWidth) return midi
        }
    }
    for (midi in layout.whiteKeys) {
        val left = layout.whiteLeft(midi)
        if (offset.x >= left && offset.x <= left + layout.whiteWidth) return midi
    }
    return null
}

val KeyboardHeight = PracticeMetrics.Keyboard
