package com.gang.piano.ui.practice

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.gang.piano.domain.Hand
import com.gang.piano.domain.HandMode
import com.gang.piano.domain.PianoLayout
import com.gang.piano.domain.ScoreTimeline
import com.gang.piano.ui.theme.HandColors
import com.gang.piano.ui.theme.LeftHandColor
import com.gang.piano.ui.theme.PracticeMetrics
import com.gang.piano.ui.theme.RightHandColor

/** 基准下落速度：300dp 的高度走完 2.8 秒。区域变高时按同速度延长时间，块的视觉长度才不会跟着变粗。 */
private const val BASE_TRAVEL_DP = 300f
private const val BASE_LOOK_AHEAD_MS = 2800f

private const val HIT_LINE_BOTTOM_OFFSET = 10f
private const val HIT_LINE_STROKE = 3f
private const val HIT_LINE_TOP_MARGIN = 8f
private const val MIN_NOTE_HEIGHT = 6f
private const val HALF_MIN_NOTE_HEIGHT = 3f
private const val MIN_NOTE_HEIGHT_CLAMP = 4f
private const val WHITE_KEY_WIDTH_RATIO = 0.66f
private const val BLACK_KEY_WIDTH_RATIO = 0.9f
private const val NOTE_CORNER_RADIUS = 6f
private const val NOTE_HEAD_HEIGHT = 7f
private const val NOTE_HEAD_CORNER_RADIUS = 3f
private const val FINGERING_MIN_HEIGHT = 22f
private const val NOTE_HEAD_MIN_HEIGHT = 14f
private const val DIM_ALPHA = 0.2f
private const val ACTIVE_ALPHA = 0.92f
private const val LOOK_AHEAD_MIN_SCALE = 0.8f
private const val LOOK_AHEAD_MAX_SCALE = 2.2f
private const val FINGERING_TEXT_SIZE = 22f
private const val FINGERING_OFFSET_Y = 16f

/**
 * 下落音符区。不做任何判定，纯粹是视觉引导：
 * 音符落到键盘上方的参考线，就是该按下的时刻。
 *
 * 性能关键：
 * - [PianoLayout] + [Paint] 通过 [remember] 复用，不每帧重建
 * - [ScoreTimeline.notesInWindow] 二分查询替代全表扫描
 */
@Suppress("LongMethod", "CyclomaticComplexMethod", "LongParameterList", "ComplexCondition")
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
        remember {
            Paint().apply {
                color = android.graphics.Color.WHITE
                textSize = FINGERING_TEXT_SIZE
                isAntiAlias = true
                textAlign = Paint.Align.CENTER
                isFakeBoldText = true
            }
        }

    val maxKeyWidth = with(LocalDensity.current) { PracticeMetrics.KeyMaxWidth.toPx() }
    val baseTravelPx = with(LocalDensity.current) { BASE_TRAVEL_DP.dp.toPx() }
    val layout =
        remember(keyboardLow, keyboardHigh, maxKeyWidth) {
            PianoLayoutHolder(keyboardLow, keyboardHigh, maxKeyWidth)
        }
    val noteCorner = remember { CornerRadius(NOTE_CORNER_RADIUS, NOTE_CORNER_RADIUS) }
    val headCorner = remember { CornerRadius(NOTE_HEAD_CORNER_RADIUS, NOTE_HEAD_CORNER_RADIUS) }

    Canvas(modifier) {
        val h = size.height
        val hitLineY = h - HIT_LINE_BOTTOM_OFFSET
        val travel = hitLineY - HIT_LINE_TOP_MARGIN

        val pianoLayout = layout.resolve(size.width)

        drawLine(
            color = Color(0xFF9AA0AA),
            start = Offset(0f, hitLineY),
            end = Offset(size.width, hitLineY),
            strokeWidth = HIT_LINE_STROKE,
        )

        val lookAheadMs =
            BASE_LOOK_AHEAD_MS *
                (travel / baseTravelPx).coerceIn(LOOK_AHEAD_MIN_SCALE, LOOK_AHEAD_MAX_SCALE)

        val fromMs = playheadMs - (lookAheadMs * 0.1f).toLong()
        val toMs = playheadMs + lookAheadMs.toLong()
        val visible = timeline.notesInWindow(fromMs, toMs)

        for (note in visible) {
            if (note.midi < keyboardLow || note.midi > keyboardHigh) continue

            val startOffset = (note.startMs - playheadMs).toFloat()
            if (startOffset > lookAheadMs) continue
            if (note.endMs - playheadMs <= 0L) continue

            val yStart = hitLineY - (startOffset / lookAheadMs) * travel
            val yEnd = hitLineY - (((note.endMs - playheadMs).toFloat()) / lookAheadMs) * travel

            var bottom = minOf(yStart, hitLineY)
            var top = maxOf(yEnd, 0f)
            if (bottom - top < MIN_NOTE_HEIGHT) {
                val center = (top + bottom) / 2f
                top = center - HALF_MIN_NOTE_HEIGHT
                bottom = center + HALF_MIN_NOTE_HEIGHT
            }
            if (bottom < 0f || top > hitLineY) continue

            val dim =
                handMode != HandMode.BOTH &&
                    (
                        (handMode == HandMode.LEFT && note.hand == Hand.RIGHT) ||
                            (handMode == HandMode.RIGHT && note.hand == Hand.LEFT)
                    )

            val baseColor = if (note.hand == Hand.RIGHT) rightColor else leftColor
            val color = baseColor.copy(alpha = if (dim) DIM_ALPHA else ACTIVE_ALPHA)

            val centerX = pianoLayout.centerX(note.midi)
            val width =
                if (pianoLayout.isWhite(note.midi)) {
                    pianoLayout.whiteWidth * WHITE_KEY_WIDTH_RATIO
                } else {
                    pianoLayout.blackWidth * BLACK_KEY_WIDTH_RATIO
                }
            val left = centerX - width / 2f

            drawRoundRect(
                color = color,
                topLeft = Offset(left, top),
                size = Size(width, (bottom - top).coerceAtLeast(MIN_NOTE_HEIGHT_CLAMP)),
                cornerRadius = noteCorner,
            )

            if (!dim && bottom - top > NOTE_HEAD_MIN_HEIGHT) {
                drawRoundRect(
                    color = baseColor,
                    topLeft = Offset(left, bottom - NOTE_HEAD_HEIGHT),
                    size = Size(width, NOTE_HEAD_HEIGHT),
                    cornerRadius = headCorner,
                )
            }

            if (fingeringVisible && !dim && note.fingering != null && bottom - top > FINGERING_MIN_HEIGHT) {
                drawFingering(textPaint, note.fingering, centerX, bottom - MIN_NOTE_HEIGHT)
            }
        }
    }
}

/**
 * PianoLayout 的缓存持有者。键盘范围和键宽上限不变时复用同一个实例，
 * Canvas 宽度变化时重建（窗口 resize 时）。
 */
private class PianoLayoutHolder(
    private val low: Int,
    private val high: Int,
    private val maxKeyWidth: Float,
) {
    private var cachedWidth: Float = 0f
    private var layout: PianoLayout? = null

    fun resolve(width: Float): PianoLayout {
        val cached = layout
        if (width == cachedWidth && cached != null) return cached
        cachedWidth = width
        return PianoLayout(low, high, width, maxKeyWidth).also { layout = it }
    }
}

private fun DrawScope.drawFingering(
    paint: Paint,
    fingering: Int,
    x: Float,
    y: Float,
) {
    drawContext.canvas.nativeCanvas.drawText(fingering.toString(), x, y + FINGERING_OFFSET_Y, paint)
}
