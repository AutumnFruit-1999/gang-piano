package com.gang.piano.audio

import com.gang.piano.domain.Hand
import com.gang.piano.domain.MeasureInfo
import com.gang.piano.domain.NoteEvent
import com.gang.piano.domain.audio.SampleAccurateScheduler
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * 验证连续推进 100 万帧后，累计 playhead 误差 < 1ms。
 *
 * 完成判据：0.25x / 1.0x / 1.5x 三档都过。
 */
class SchedulerNoDriftTest {
    private val sampleRate = 48000

    private fun note(
        startMs: Long,
        durationMs: Long,
        midi: Int,
    ) = NoteEvent(startMs, durationMs, midi, Hand.RIGHT, null, 0, 1)

    private fun assertNoDrift(speed: Float) {
        val notes = listOf(note(0, 100, 60))
        val measures = listOf(MeasureInfo(0, 0, 100000, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        val framesPerBuffer = 192
        val totalFrames = 1_000_000L
        val iterations = (totalFrames / framesPerBuffer).toInt()

        repeat(iterations) {
            scheduler.advance(framesPerBuffer, speed)
        }

        val actualRenderedFrames = iterations.toLong() * framesPerBuffer
        // 期望的乐谱毫秒 = 渲染帧数 × speed / sampleRate × 1000
        val expectedMs = actualRenderedFrames * speed.toDouble() / sampleRate * 1000.0
        val actualMs = scheduler.positionMs
        val errorMs = abs(expectedMs - actualMs)

        assertTrue(
            "speed=$speed 下渲染 $actualRenderedFrames 帧后，" +
                "期望 ${expectedMs}ms 实际 ${actualMs}ms 误差 ${errorMs}ms > 1ms",
            errorMs < 1.0,
        )
    }

    @Test
    fun `no drift at 1x speed after 1M frames`() = assertNoDrift(1.0f)

    @Test
    fun `no drift at 0_25x speed after 1M frames`() = assertNoDrift(0.25f)

    @Test
    fun `no drift at 1_5x speed after 1M frames`() = assertNoDrift(1.5f)

    @Test
    fun `no drift at 0_5x speed after 1M frames`() = assertNoDrift(0.5f)

    @Test
    fun `no drift at 0_75x speed after 1M frames`() = assertNoDrift(0.75f)
}
