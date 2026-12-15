package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class ScoreTimelineTest {
    private fun note(
        startMs: Long,
        durationMs: Long,
        midi: Int = 60,
        measure: Int = 0,
    ) = NoteEvent(
        startMs = startMs,
        durationMs = durationMs,
        midi = midi,
        hand = Hand.RIGHT,
        fingering = null,
        measureIndex = measure,
        voice = 1,
    )

    private fun measure(
        index: Int,
        startMs: Long,
        durationMs: Long = 1000L,
    ) = MeasureInfo(index = index, startMs = startMs, durationMs = durationMs, beats = 4)

    private fun timeline(
        notes: List<NoteEvent>,
        measures: List<MeasureInfo> = listOf(measure(0, 0)),
        pedal: List<PedalSegment> = emptyList(),
    ) = ScoreTimeline(
        notes = notes,
        measures = measures,
        bpm = 120.0,
        durationMs = notes.maxOfOrNull { it.endMs } ?: 0L,
        hasFingering = false,
        hasPedal = pedal.isNotEmpty(),
        pedalSegments = pedal,
    )

    // ---------- notesSoundingAt ----------

    /**
     * 二分 + 提前终止的实现必须和「老老实实扫一遍」结果完全一致。
     * 逐毫秒扫 0..3000，任何边界错位都会在这里暴露。
     */
    @Test
    fun notesSoundingAtMatchesBruteForceFilter() {
        val notes =
            listOf(
                note(startMs = 0, durationMs = 500, midi = 60),
                note(startMs = 100, durationMs = 2000, midi = 64),
                note(startMs = 1000, durationMs = 100, midi = 67),
                note(startMs = 1500, durationMs = 1500, midi = 72),
                note(startMs = 2000, durationMs = 50, midi = 76),
            )
        val subject = timeline(notes)

        for (ms in 0L..3000L) {
            val expected = notes.filter { it.isSoundingAt(ms) }
            assertEquals("ms=$ms 时结果不一致", expected, subject.notesSoundingAt(ms))
        }
    }

    /** 提前终止依赖 longestNoteMs：长音还在响时，早得多的短音也必须被找到。 */
    @Test
    fun notesSoundingAtFindsShortNoteUnderLongNote() {
        val notes =
            listOf(
                note(startMs = 0, durationMs = 50, midi = 48),
                note(startMs = 100, durationMs = 5000, midi = 60),
                note(startMs = 200, durationMs = 20, midi = 72),
            )
        val subject = timeline(notes)

        assertEquals(listOf(60, 72), subject.notesSoundingAt(210).map { it.midi })
    }

    @Test
    fun notesSoundingAtIsEmptyBeforeFirstNote() {
        val subject = timeline(listOf(note(startMs = 500, durationMs = 100)))
        assertEquals(emptyList<NoteEvent>(), subject.notesSoundingAt(0))
        assertEquals(emptyList<NoteEvent>(), subject.notesSoundingAt(499))
    }

    @Test
    fun notesSoundingAtIsEmptyAfterLastNote() {
        val subject = timeline(listOf(note(startMs = 500, durationMs = 100)))
        assertEquals(emptyList<NoteEvent>(), subject.notesSoundingAt(600))
        assertEquals(emptyList<NoteEvent>(), subject.notesSoundingAt(10_000))
    }

    /** 结束时刻不算在响：区间是左闭右开。 */
    @Test
    fun notesSoundingAtExcludesEndBoundary() {
        val subject = timeline(listOf(note(startMs = 100, durationMs = 200)))
        assertEquals(1, subject.notesSoundingAt(100).size)
        assertEquals(1, subject.notesSoundingAt(299).size)
        assertEquals(0, subject.notesSoundingAt(300).size)
    }

    // ---------- notesInMeasure ----------

    @Test
    fun notesInMeasureGroupsByMeasureIndex() {
        val notes =
            listOf(
                note(startMs = 0, durationMs = 100, measure = 0),
                note(startMs = 500, durationMs = 100, measure = 0),
                note(startMs = 1000, durationMs = 100, measure = 1),
            )
        val subject =
            timeline(
                notes = notes,
                measures = listOf(measure(0, 0), measure(1, 1000)),
            )

        assertEquals(2, subject.notesInMeasure(0).size)
        assertEquals(1, subject.notesInMeasure(1).size)
        assertEquals(emptyList<NoteEvent>(), subject.notesInMeasure(99))
    }

    // ---------- measureIndexAt ----------

    @Test
    fun measureIndexAtFindsContainingMeasure() {
        val subject =
            timeline(
                notes = listOf(note(startMs = 0, durationMs = 10)),
                measures = listOf(measure(0, 0, 1000), measure(1, 1000, 1000), measure(2, 2000, 1000)),
            )

        assertEquals(0, subject.measureIndexAt(0))
        assertEquals(0, subject.measureIndexAt(999))
        assertEquals(1, subject.measureIndexAt(1000))
        assertEquals(2, subject.measureIndexAt(2000))
    }

    /** 超出末尾时停在最后一小节，而不是越界或返回 -1。 */
    @Test
    fun measureIndexAtClampsToLastMeasure() {
        val subject =
            timeline(
                notes = listOf(note(startMs = 0, durationMs = 10)),
                measures = listOf(measure(0, 0, 1000), measure(1, 1000, 1000)),
            )

        assertEquals(1, subject.measureIndexAt(999_999))
    }

    // ---------- 踏板 ----------

    @Test
    fun pedalLookupRespectsHalfOpenInterval() {
        val subject =
            timeline(
                notes = listOf(note(startMs = 0, durationMs = 10)),
                pedal = listOf(PedalSegment(100, 500), PedalSegment(800, 900)),
            )

        assertTrue(subject.isPedalDown(100))
        assertTrue(subject.isPedalDown(499))
        assertTrue(!subject.isPedalDown(500))
        assertTrue(!subject.isPedalDown(600))

        assertEquals(PedalSegment(100, 500), subject.pedalSegmentAt(200))
        assertEquals(null, subject.pedalSegmentAt(600))
    }

    // ---------- notesInWindow ----------

    /**
     * 1000 个随机窗口对拍：notesInWindow 的结果必须和全表 filter 完全一致。
     * 覆盖长曲子（2000 音符）上二分定位和回扫边界的正确性。
     */
    @Test
    fun notesInWindowMatchesBruteForceFilterWith1000RandomWindows() {
        val rng = Random(42)
        val noteCount = 2000
        val durationMs = 60_000L
        val notes =
            (0 until noteCount).map { i ->
                val startMs = (durationMs * i / noteCount)
                val dur = rng.nextLong(50, 2000)
                note(startMs = startMs, durationMs = dur, midi = 48 + (i % 40))
            }
        val subject =
            timeline(
                notes = notes,
                measures = listOf(measure(0, 0, durationMs)),
            )

        repeat(1000) { trial ->
            val from = rng.nextLong(0, durationMs + 1000)
            val to = from + rng.nextLong(100, 5000)

            val expected = notes.filter { it.startMs < to && it.endMs > from }
            val actual = subject.notesInWindow(from, to)
            assertEquals("trial=$trial from=$from to=$to", expected, actual)
        }
    }

    @Test
    fun notesInWindowEmptyRange() {
        val subject = timeline(listOf(note(startMs = 0, durationMs = 100)))
        assertEquals(emptyList<NoteEvent>(), subject.notesInWindow(50, 50))
        assertEquals(emptyList<NoteEvent>(), subject.notesInWindow(100, 50))
    }

    @Test
    fun notesInWindowIncludesNoteStartedBeforeWindow() {
        val subject = timeline(listOf(note(startMs = 0, durationMs = 500)))
        val result = subject.notesInWindow(200, 400)
        assertEquals(1, result.size)
    }

    @Test
    fun notesInWindowExcludesFullyPastNotes() {
        val subject = timeline(listOf(note(startMs = 0, durationMs = 100)))
        assertEquals(emptyList<NoteEvent>(), subject.notesInWindow(200, 400))
    }

    @Test
    fun notesInWindowExcludesFutureNotes() {
        val subject = timeline(listOf(note(startMs = 500, durationMs = 100)))
        assertEquals(emptyList<NoteEvent>(), subject.notesInWindow(0, 400))
    }

    // ---------- 不变量 ----------

    @Test
    fun rejectsEmptyNotes() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                timeline(emptyList())
            }
        assertTrue(error.message!!.contains("空音符"))
    }

    @Test
    fun rejectsEmptyMeasures() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                timeline(listOf(note(startMs = 0, durationMs = 10)), measures = emptyList())
            }
        assertTrue(error.message!!.contains("空小节"))
    }

    @Test
    fun rejectsUnsortedNotes() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                timeline(listOf(note(startMs = 500, durationMs = 10), note(startMs = 100, durationMs = 10)))
            }
        assertTrue(error.message!!.contains("startMs 升序"))
    }

    @Test
    fun rejectsUnsortedMeasures() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                timeline(
                    notes = listOf(note(startMs = 0, durationMs = 10)),
                    measures = listOf(measure(1, 1000), measure(0, 0)),
                )
            }
        assertTrue(error.message!!.contains("startMs 升序"))
    }

    @Test
    fun rejectsUnsortedPedalSegments() {
        val error =
            assertThrows(IllegalArgumentException::class.java) {
                timeline(
                    notes = listOf(note(startMs = 0, durationMs = 10)),
                    pedal = listOf(PedalSegment(800, 900), PedalSegment(100, 500)),
                )
            }
        assertTrue(error.message!!.contains("startMs 升序"))
    }

    // ---------- 音域 ----------

    @Test
    fun exposesPitchRange() {
        val subject =
            timeline(
                listOf(
                    note(startMs = 0, durationMs = 10, midi = 45),
                    note(startMs = 100, durationMs = 10, midi = 88),
                    note(startMs = 200, durationMs = 10, midi = 60),
                ),
            )

        assertEquals(45, subject.lowestMidi)
        assertEquals(88, subject.highestMidi)
    }

    // ---------- 值对象自身的字段 ----------

    @Test
    fun `音符与小节暴露自己的字段`() {
        val n = note(startMs = 100, durationMs = 250, midi = 61, measure = 2)

        assertEquals(100L, n.startMs)
        assertEquals(250L, n.durationMs)
        assertEquals(61, n.midi)
        assertEquals(Hand.RIGHT, n.hand)
        assertEquals(null, n.fingering)
        assertEquals(2, n.measureIndex)
        assertEquals(1, n.voice)
        assertEquals(350L, n.endMs)
        assertTrue(n.isSoundingAt(100))
        assertTrue(!n.isSoundingAt(350))

        val m = measure(index = 2, startMs = 100, durationMs = 250)

        assertEquals(2, m.index)
        assertEquals(100L, m.startMs)
        assertEquals(250L, m.durationMs)
        assertEquals(4, m.beats)
        assertEquals(350L, m.endMs)
    }

    @Test
    fun `音名按八度换算`() {
        assertEquals("A0", NoteEvent.pitchName(21))
        assertEquals("C4", NoteEvent.pitchName(60))
        assertEquals("C#4", NoteEvent.pitchName(61))
        assertEquals("B4", NoteEvent.pitchName(71))
        assertEquals("C8", NoteEvent.pitchName(108))
    }

    @Test
    fun `不传踏板区间时为空`() {
        val subject =
            ScoreTimeline(
                notes = listOf(note(startMs = 0, durationMs = 10)),
                measures = listOf(measure(0, 0)),
                bpm = 120.0,
                durationMs = 10L,
                hasFingering = false,
                hasPedal = false,
            )

        assertEquals(emptyList<PedalSegment>(), subject.pedalSegments)
        assertTrue(!subject.isPedalDown(0))
        assertEquals(null, subject.pedalSegmentAt(0))
    }
}
