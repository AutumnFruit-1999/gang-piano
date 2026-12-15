package com.gang.piano.audio

import org.junit.Assert.assertTrue
import org.junit.Assert.fail

// 调度器断言工具函数，配合 [FakeAudioSink] 使用。

/** 断言在 [expectedFrame] 附近（±[toleranceFrames]）有一个指定 midi 的 NoteOn。 */
fun FakeAudioSink.assertNoteOnWithin(
    midi: Int,
    expectedFrame: Long,
    toleranceFrames: Long = 48,
) {
    val match =
        events.firstOrNull { e ->
            e.type == FakeAudioSink.EventType.NOTE_ON &&
                e.midi == midi &&
                kotlin.math.abs(e.frame - expectedFrame) <= toleranceFrames
        }
    if (match == null) {
        val noteOns =
            events.filter {
                it.type == FakeAudioSink.EventType.NOTE_ON && it.midi == midi
            }
        fail(
            "未找到 NoteOn(midi=$midi) 在 frame=$expectedFrame ±$toleranceFrames 范围内。" +
                "已有 NoteOn(midi=$midi): ${noteOns.map { it.frame }}",
        )
    }
}

/** 断言在 [expectedFrame] 附近（±[toleranceFrames]）有一个指定 midi 的 NoteOff。 */
fun FakeAudioSink.assertNoteOffWithin(
    midi: Int,
    expectedFrame: Long,
    toleranceFrames: Long = 48,
) {
    val match =
        events.firstOrNull { e ->
            e.type == FakeAudioSink.EventType.NOTE_OFF &&
                e.midi == midi &&
                kotlin.math.abs(e.frame - expectedFrame) <= toleranceFrames
        }
    if (match == null) {
        val noteOffs =
            events.filter {
                it.type == FakeAudioSink.EventType.NOTE_OFF && it.midi == midi
            }
        fail(
            "未找到 NoteOff(midi=$midi) 在 frame=$expectedFrame ±$toleranceFrames 范围内。" +
                "已有 NoteOff(midi=$midi): ${noteOffs.map { it.frame }}",
        )
    }
}

/** 断言在 [expectedFrame] 附近有一个 Click 事件。 */
fun FakeAudioSink.assertClickWithin(
    strong: Boolean,
    expectedFrame: Long,
    toleranceFrames: Long = 48,
) {
    val match =
        events.firstOrNull { e ->
            e.type == FakeAudioSink.EventType.CLICK &&
                e.strong == strong &&
                kotlin.math.abs(e.frame - expectedFrame) <= toleranceFrames
        }
    if (match == null) {
        val clicks =
            events.filter {
                it.type == FakeAudioSink.EventType.CLICK && it.strong == strong
            }
        fail(
            "未找到 Click(strong=$strong) 在 frame=$expectedFrame ±$toleranceFrames。" +
                "已有: ${clicks.map { it.frame }}",
        )
    }
}

/** 断言 playhead（由累计帧计算的毫秒数）单调不减。 */
fun assertMonotonicPlayhead(playheadSnapshots: List<Long>) {
    playheadSnapshots.zipWithNext().forEachIndexed { i, (a, b) ->
        assertTrue(
            "playhead 在第 $i→${i + 1} 步从 ${a}ms 降到 ${b}ms（非 seek/loop 场景下不应发生）",
            b >= a,
        )
    }
}
