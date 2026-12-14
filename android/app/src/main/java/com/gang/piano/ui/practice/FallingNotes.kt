package com.gang.piano.ui.practice

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.dp
import com.gang.piano.domain.Hand
import com.gang.piano.domain.PianoLayout
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.ui.playback.HandMode
import com.gang.piano.ui.theme.HandColors
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.RightHandColor

/** 基准下落速度：300dp 的高度走完 2.8 秒。区域变高时按同速度延长时间，块的视觉长度才不会跟着变粗。 */
private const val BASE_TRAVEL_DP = 300f
private const val BASE_LOOK_AHEAD_MS = 2800f

/**
 * 下落音符区。不做任何判定，纯粹是视觉引导：
 * 音符落到键盘上方的参考线，就是该按下的时刻。
 */
@Composable
fun FallingNotes(
    timeline: ScoreTimeline,
    playheadMs: Long,
    keyboardLow: Int,
    keyboardHigh: Int,
    handMode: HandMode,
    fingeringVisible: Boolean,
    handColors: HandColors? = null,
    modifier: Modifier = Modifier,
) {
    val rightColor = handColors?.right ?: RightHandColor
    val leftColor = handColors?.left ?: LeftHandColor
    val textPaint =
        android.graphics.Paint().apply {
            color = android.graphics.Color.WHITE
            textSize = 22f
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            isFakeBoldText = true
        }

    Canvas(modifier) {
        val h = size.height
        val hitLineY = h - 10f
        val travel = hitLineY - 8f
        // 必须和键盘用同一套坐标系（含键宽上限与居中偏移），否则音符会落到琴键之外
        val layout =
            PianoLayout(
                keyboardLow,
                keyboardHigh,
                size.width,
                PracticeMetrics.KeyMaxWidth.toPx(),
            )

        // 参考线
        drawLine(
            color = Color(0xFF9AA0AA),
            start = Offset(0f, hitLineY),
            end = Offset(size.width, hitLineY),
            strokeWidth = 3f,
        )

        // 保持恒定下落速度：区域越高看得越远，但音符块的像素长度不随之拉长
        val lookAheadMs =
            BASE_LOOK_AHEAD_MS *
                (travel / BASE_TRAVEL_DP.dp.toPx()).coerceIn(0.8f, 2.2f)

        for (note in timeline.notes) {
            if (note.midi < keyboardLow || note.midi > keyboardHigh) continue

            val startOffset = (note.startMs - playheadMs).toFloat()
            if (startOffset > lookAheadMs) continue
            if (note.endMs - playheadMs <= 0L) continue

            val yStart = hitLineY - (startOffset / lookAheadMs) * travel
            val yEnd = hitLineY - (((note.endMs - playheadMs).toFloat()) / lookAheadMs) * travel

            var bottom = minOf(yStart, hitLineY)
            var top = maxOf(yEnd, 0f)
            if (bottom - top < 6f) {
                // 长音已经过去大半时，保留一条最短可见高度，避免视觉断裂
                val center = (top + bottom) / 2f
                top = center - 3f
                bottom = center + 3f
            }
            if (bottom < 0f || top > hitLineY) continue

            val dim =
                handMode != HandMode.BOTH &&
                    (
                        (handMode == HandMode.LEFT && note.hand == Hand.RIGHT) ||
                            (handMode == HandMode.RIGHT && note.hand == Hand.LEFT)
                    )

            val baseColor = if (note.hand == Hand.RIGHT) rightColor else leftColor
            val color = baseColor.copy(alpha = if (dim) 0.2f else 0.92f)

            val centerX = layout.centerX(note.midi)
            val width =
                if (layout.isWhite(note.midi)) {
                    layout.whiteWidth * 0.66f
                } else {
                    layout.blackWidth * 0.9f
                }
            val left = centerX - width / 2f

            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(width, (bottom - top).coerceAtLeast(4f)),
                cornerRadius =
                    androidx.compose.ui.geometry
                        .CornerRadius(6f, 6f),
            )

            // 音头：靠近参考线的一端加深，视觉上更好跟
            if (!dim && bottom - top > 14f) {
                drawRoundRect(
                    color = baseColor,
                    topLeft = Offset(left, bottom - 7f),
                    size = Size(width, 7f),
                    cornerRadius =
                        androidx.compose.ui.geometry
                            .CornerRadius(3f, 3f),
                )
            }

            if (fingeringVisible && !dim && note.fingering != null && bottom - top > 22f) {
                drawFingering(textPaint, note.fingering, centerX, bottom - 6f)
            }
        }
    }
}

private fun DrawScope.drawFingering(
    paint: Paint,
    fingering: Int,
    x: Float,
    y: Float,
) {
    drawContext.canvas.nativeCanvas.drawText(fingering.toString(), x, y + 16f, paint)
}
