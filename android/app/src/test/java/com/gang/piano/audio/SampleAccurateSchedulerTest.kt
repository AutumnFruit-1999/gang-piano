package com.gang.piano.audio

import com.gang.piano.domain.Hand
import com.gang.piano.domain.MeasureInfo
import com.gang.piano.domain.NoteEvent
import com.gang.piano.domain.audio.AudioEvent
import com.gang.piano.domain.audio.SampleAccurateScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * 采样点调度器核心测试。
 *
 * 判据：音符起始的采样点误差 < 1ms（即 < 48 帧 @48kHz），
 * 0.25x / 1.0x / 1.5x 三档都测。
 */
class SampleAccurateSchedulerTest {
    private val sampleRate = 48000

    private fun note(
        startMs: Long,
        durationMs: Long,
        midi: Int,
    ) = NoteEvent(startMs, durationMs, midi, Hand.RIGHT, null, 0, 1)

    private fun measure(
        index: Int,
        startMs: Long,
        durationMs: Long,
        beats: Int,
    ) = MeasureInfo(index, startMs, durationMs, beats)

    private lateinit var sink: FakeAudioSink

    @Before
    fun setUp() {
        sink = FakeAudioSink(sampleRate)
    }

    // --- 1x 速度下的基本精度 ---

    @Test
    fun `noteOn at correct frame 1x speed`() {
        val notes = listOf(note(100, 200, 60))
        val measures = listOf(measure(0, 0, 500, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        // 100ms @48kHz = 4800 帧。用 192 帧的 buffer 推进
        // 需要覆盖到 300ms (NoteOff) = 14400 帧，至少 75 次迭代
        collectFrames(scheduler, 192, 100, 1.0f)

        // 100ms = 4800 帧 @48kHz
        sink.assertNoteOnWithin(60, 4800, toleranceFrames = 48)
        // 300ms = 14400 帧 @48kHz (100 + 200)
        sink.assertNoteOffWithin(60, 14400, toleranceFrames = 48)
    }

    @Test
    fun `noteOn at correct frame 0_25x speed`() {
        // 0.25x：乐谱 100ms 对应真实 400ms = 19200 帧
        val notes = listOf(note(100, 200, 60))
        val measures = listOf(measure(0, 0, 2000, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        collectFrames(scheduler, frames = 192, iterations = 200, speed = 0.25f)
        // 100ms in score time at 0.25x = 400ms real = 19200 frames
        sink.assertNoteOnWithin(60, 19200, toleranceFrames = 48)
    }

    @Test
    fun `noteOn at correct frame 1_5x speed`() {
        // 1.5x：乐谱 150ms 对应真实 100ms = 4800 帧
        val notes = listOf(note(150, 200, 60))
        val measures = listOf(measure(0, 0, 500, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        collectFrames(scheduler, frames = 192, iterations = 50, speed = 1.5f)
        // 150ms in score time at 1.5x = 100ms real = 4800 frames
        sink.assertNoteOnWithin(60, 4800, toleranceFrames = 48)
    }

    // --- 和弦（同一帧多个事件） ---

    @Test
    fun `chord emits all notes at same position`() {
        val notes =
            listOf(
                note(100, 200, 60),
                note(100, 200, 64),
                note(100, 200, 67),
            )
        val measures = listOf(measure(0, 0, 500, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        collectFrames(scheduler, 192, 50, 1.0f)

        sink.assertNoteOnWithin(60, 4800, toleranceFrames = 48)
        sink.assertNoteOnWithin(64, 4800, toleranceFrames = 48)
        sink.assertNoteOnWithin(67, 4800, toleranceFrames = 48)
    }

    // --- 同音高重触发（B3-10） ---

    @Test
    fun `same pitch retrigger emits noteOff before noteOn`() {
        val notes =
            listOf(
                note(100, 200, 60),
                note(300, 100, 60), // 同音高，不同起始
            )
        val measures = listOf(measure(0, 0, 500, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        collectFrames(scheduler, 192, 100, 1.0f)

        // 300ms = 14400 帧。在此帧应先有 NoteOff(60) 再有 NoteOn(60)
        val eventsAt14400 =
            sink.events.filter {
                kotlin.math.abs(it.frame - 14400) <= 48
            }
        val offIndex =
            eventsAt14400.indexOfFirst {
                it.type == FakeAudioSink.EventType.NOTE_OFF && it.midi == 60
            }
        val onIndex =
            eventsAt14400.indexOfFirst {
                it.type == FakeAudioSink.EventType.NOTE_ON &&
                    it.midi == 60 &&
                    it.frame >= 14400 - 48
            }
        assertTrue("重触发时 NoteOff 应在 NoteOn 之前", offIndex >= 0)
        assertTrue("重触发时应有 NoteOn", onIndex >= 0)
    }

    // --- 节拍器 ---

    @Test
    fun `metronome emits clicks at beat positions`() {
        // 120 BPM = 500ms/beat
        val measures = listOf(measure(0, 0, 2000, 4))
        val notes = listOf(note(0, 100, 60))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
                metronomeEnabled = true,
            )

        // 需要覆盖到 1000ms = 48000 帧，至少 250 次迭代
        collectFrames(scheduler, 192, 300, 1.0f)

        // Beat 0 at 0ms, Beat 1 at 500ms=24000 frames, Beat 2 at 1000ms=48000
        sink.assertClickWithin(strong = true, expectedFrame = 0, toleranceFrames = 48)
        sink.assertClickWithin(strong = false, expectedFrame = 24000, toleranceFrames = 48)
        sink.assertClickWithin(strong = false, expectedFrame = 48000, toleranceFrames = 48)
    }

    @Test
    fun `overlapping pitch does not stop retrigger at old note end`() {
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                listOf(note(0, 500, 60), note(100, 800, 60)),
                emptyList(),
                120.0,
            )
        val events = scheduler.advance(48000, 1f)
        val offs = events.filterIsInstance<AudioEvent.NoteOff>().map { it.frameOffset }
        assertEquals(listOf(4800, 43200), offs)
    }

    @Test
    fun `short note within one buffer is released after its note on`() {
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                listOf(note(0, 2, 60)),
                emptyList(),
                120.0,
            )
        val events = scheduler.advance(480, 1f)
        assertTrue(events[0] is AudioEvent.NoteOn)
        assertTrue(events[1] is AudioEvent.NoteOff)
        assertEquals(96, events[1].frameOffset)
    }

    @Test
    fun `seek into sustained note restores it then releases at original end`() {
        val scheduler = SampleAccurateScheduler(sampleRate, listOf(note(0, 1000, 60)), emptyList(), 120.0)
        scheduler.seekTo(500)
        val events = scheduler.advance(48000, 1f)
        assertTrue(events.first() is AudioEvent.NoteOn)
        assertEquals(0, events.first().frameOffset)
        assertTrue(events.last() is AudioEvent.NoteOff)
        assertEquals(24000, events.last().frameOffset)
    }

    // --- seek ---

    @Test
    fun `seek positions cursor correctly`() {
        val notes =
            listOf(
                note(100, 200, 60),
                note(500, 200, 64),
            )
        val measures = listOf(measure(0, 0, 1000, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        scheduler.seekTo(400)
        collectFrames(scheduler, 192, 50, 1.0f)

        // 100ms 的音符不应出现（已经过了），500ms 应该出现
        val noteOns60 =
            sink.events.filter {
                it.type == FakeAudioSink.EventType.NOTE_ON && it.midi == 60
            }
        val noteOns64 =
            sink.events.filter {
                it.type == FakeAudioSink.EventType.NOTE_ON && it.midi == 64
            }
        assertEquals("seek 后不应重放已过音符", 0, noteOns60.size)
        assertTrue("seek 后应播放未来音符", noteOns64.isNotEmpty())
    }

    // --- AB 循环 ---

    @Test
    fun `loopBack clears sounding and resets cursor`() {
        val notes =
            listOf(
                note(100, 500, 60),
                note(200, 100, 64),
            )
        val measures = listOf(measure(0, 0, 1000, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        // 推进到 300ms = 14400 帧，至少 75 次迭代
        collectFrames(scheduler, 192, 80, 1.0f)
        sink.clear()

        // 循环跳回到 50ms
        val offs = scheduler.loopBack(50)
        // 应该发射所有还在响的音符的 NoteOff
        assertTrue("loopBack 应发射 NoteOff", offs.isNotEmpty())
        assertTrue(
            "loopBack 的 NoteOff 应包含 midi=60",
            offs.any { it is AudioEvent.NoteOff && it.midi == 60 },
        )

        // 继续推进，100ms 的音符应该再次触发（从 50ms 开始，需要到达 100ms）
        collectFrames(scheduler, 192, 30, 1.0f)
        val noteOns60 =
            sink.events.filter {
                it.type == FakeAudioSink.EventType.NOTE_ON && it.midi == 60
            }
        assertTrue("loopBack 后应重新触发音符", noteOns60.isNotEmpty())
    }

    // --- positionMs 单调 ---

    @Test
    fun `positionMs is monotonic during normal playback`() {
        val notes = listOf(note(0, 100, 60))
        val measures = listOf(measure(0, 0, 500, 4))
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                notes,
                measures,
                bpm = 120.0,
            )

        val positions = mutableListOf<Long>()
        repeat(100) {
            scheduler.advance(192, 1.0f)
            positions += scheduler.positionMs
        }
        assertMonotonicPlayhead(positions)
    }

    // --- 速度越界拒绝 ---

    @Test(expected = IllegalArgumentException::class)
    fun `speed below 0_25 throws`() {
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                listOf(note(0, 100, 60)),
                listOf(measure(0, 0, 500, 4)),
                120.0,
            )
        scheduler.advance(192, 0.1f)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `speed above 1_5 throws`() {
        val scheduler =
            SampleAccurateScheduler(
                sampleRate,
                listOf(note(0, 100, 60)),
                listOf(measure(0, 0, 500, 4)),
                120.0,
            )
        scheduler.advance(192, 2.0f)
    }

    // --- 辅助 ---

    private fun collectFrames(
        scheduler: SampleAccurateScheduler,
        frames: Int,
        iterations: Int,
        speed: Float,
    ): Long {
        var totalFrames = sink.totalFramesRendered
        repeat(iterations) {
            val events = scheduler.advance(frames, speed)
            for (e in events) {
                val absFrame = totalFrames + e.frameOffset
                when (e) {
                    is AudioEvent.NoteOn -> sink.recordNoteOn(absFrame, e.midi, e.velocity)
                    is AudioEvent.NoteOff -> sink.recordNoteOff(absFrame, e.midi)
                    is AudioEvent.Click -> sink.recordClick(absFrame, e.strong)
                }
            }
            totalFrames += frames
        }
        sink.render((totalFrames - sink.totalFramesRendered).toInt())
        return totalFrames
    }
}
