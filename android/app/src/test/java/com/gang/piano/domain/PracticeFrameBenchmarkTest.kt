package com.gang.piano.domain

import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

/**
 * 模拟 FallingNotes 每帧调用 `notesInWindow`，断言 P99 耗时 < 4ms。
 *
 * 场景：2000 个音符的曲子，播放头从头走到尾模拟 600 帧。
 * 本测试不涉及 Canvas 渲染，只衡量纯 domain 层的窗口查询性能。
 */
class PracticeFrameBenchmarkTest {
    companion object {
        private const val NOTE_COUNT = 2000
        private const val FRAME_COUNT = 600
        private const val P99_THRESHOLD_NS = 4_000_000L // 4ms
        private const val LOOK_AHEAD_MS = 2000L
        private const val WARMUP_FRAMES = 50
    }

    private fun buildTimeline(): ScoreTimeline {
        val rng = Random(42)
        val notes =
            (0 until NOTE_COUNT).map { i ->
                val startMs = (i * 50L) + rng.nextLong(0, 20)
                NoteEvent(
                    startMs = startMs,
                    durationMs = rng.nextLong(200, 1200),
                    midi = rng.nextInt(21, 109),
                    hand = if (rng.nextBoolean()) Hand.LEFT else Hand.RIGHT,
                    fingering = null,
                    measureIndex = (startMs / 2000).toInt(),
                    voice = 1,
                )
            }
        val durationMs = notes.maxOf { it.endMs } + 1000
        val measureCount = (durationMs / 2000).toInt() + 1
        val measures =
            (0 until measureCount).map { i ->
                MeasureInfo(index = i, startMs = i * 2000L, durationMs = 2000L, beats = 4)
            }
        return ScoreTimeline(
            notes = notes.sortedBy { it.startMs },
            measures = measures,
            bpm = 120.0,
            durationMs = durationMs,
            hasFingering = false,
            hasPedal = false,
        )
    }

    @Test
    fun notesInWindowP99UnderThreshold() {
        val timeline = buildTimeline()
        val stepMs = timeline.durationMs / FRAME_COUNT

        // 预热 JIT
        repeat(WARMUP_FRAMES) { i ->
            val playhead = i * stepMs
            timeline.notesInWindow(playhead - (LOOK_AHEAD_MS / 10), playhead + LOOK_AHEAD_MS)
        }

        val durations = LongArray(FRAME_COUNT)
        for (i in 0 until FRAME_COUNT) {
            val playhead = i * stepMs
            val fromMs = playhead - (LOOK_AHEAD_MS / 10)
            val toMs = playhead + LOOK_AHEAD_MS
            val start = System.nanoTime()
            timeline.notesInWindow(fromMs, toMs)
            durations[i] = System.nanoTime() - start
        }

        durations.sort()
        val p99Index = (FRAME_COUNT * 0.99).toInt().coerceAtMost(FRAME_COUNT - 1)
        val p99Ns = durations[p99Index]
        val medianNs = durations[FRAME_COUNT / 2]

        println("notesInWindow benchmark: median=${medianNs / 1000}μs  P99=${p99Ns / 1000}μs")
        assertTrue(
            "P99 耗时 ${p99Ns / 1_000_000.0}ms 超过 4ms 阈值",
            p99Ns < P99_THRESHOLD_NS,
        )
    }
}
