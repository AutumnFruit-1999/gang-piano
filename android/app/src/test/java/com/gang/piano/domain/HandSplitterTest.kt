package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HandSplitterTest {
    private fun melody(
        pitches: List<Int>,
        step: Int = 4,
        dur: Int = 4,
    ): List<SplitNote> = pitches.mapIndexed { i, p -> SplitNote(i * step, dur, p) }

    @Test
    fun `低音区双手按分布切分而不是固定中央C`() {
        // 左手 40-52、右手 55-64，同时发声。
        // 固定阈值 60 会把 55-59 错分到左手，这里应该切在 52 之后
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 8) {
            notes.add(SplitNote(i * 4, 4, 40 + i)) // 40..47
            notes.add(SplitNote(i * 4, 4, 52))
            notes.add(SplitNote(i * 4, 4, 55 + (i % 6))) // 55..60
            notes.add(SplitNote(i * 4, 4, 64))
        }
        val hand = HandSplitter.decide(notes)
        assertTrue("应当识别为双手：$hand", hand is HandSplit.Split)
        val threshold = (hand as HandSplit.Split).threshold
        assertTrue("切分点应在 52 之后、55 之前，实际 $threshold", threshold in 53..55)
    }

    @Test
    fun `单声部旋律不拆成两行谱`() {
        val hand = HandSplitter.decide(melody(listOf(60, 62, 64, 65, 67, 69, 71, 72)))
        assertEquals(HandSplit.Single(1), hand)
    }

    @Test
    fun `低音单声部整首放左手`() {
        val hand = HandSplitter.decide(melody(listOf(36, 38, 40, 41, 43, 45, 47, 48)))
        assertEquals(HandSplit.Single(2), hand)
    }

    @Test
    fun `连奏轻微重叠的旋律仍算单手`() {
        // 每个音比步长大一点（连奏），重叠率 1/4，不该被当成和弦
        val hand = HandSplitter.decide(melody(listOf(60, 62, 64, 65, 67, 69, 71, 72), dur = 5))
        assertEquals(HandSplit.Single(1), hand)
    }

    @Test
    fun `左手长音铺底右手跑动也能识别为双手`() {
        // 起音几乎不重叠：左手每小节按一个八度全音符，右手跑十六分音符
        val notes = mutableListOf<SplitNote>()
        for (bar in 0 until 4) {
            notes.add(SplitNote(bar * 16, 16, 36 + bar))
            notes.add(SplitNote(bar * 16, 16, 48 + bar))
            for (i in 0 until 16) {
                notes.add(SplitNote(bar * 16 + i, 1, 72 + (i % 5)))
            }
        }
        val hand = HandSplitter.decide(notes)
        assertTrue("应当识别为双手：$hand", hand is HandSplit.Split)
        val threshold = (hand as HandSplit.Split).threshold
        assertTrue("切分点应把低音留在左手，实际 $threshold", threshold in 40..72)
    }

    @Test
    fun `和弦伴奏加高音旋律能分开`() {
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 8) {
            // 左手三和弦
            notes.add(SplitNote(i * 4, 4, 48))
            notes.add(SplitNote(i * 4, 4, 52))
            notes.add(SplitNote(i * 4, 4, 55))
            // 右手旋律
            notes.add(SplitNote(i * 4, 4, 72 + (i % 3)))
        }
        val hand = HandSplitter.decide(notes)
        assertTrue(hand is HandSplit.Split)
        val threshold = (hand as HandSplit.Split).threshold
        assertTrue("切分点应落在 55 与 72 之间，实际 $threshold", threshold in 56..72)
    }

    @Test
    fun `离群低音不会把切分点带跑`() {
        // 一堆和弦 + 两个极低音：比例校验会把切分点拉回默认值
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 20) {
            notes.add(SplitNote(i * 4, 4, 64))
            notes.add(SplitNote(i * 4, 4, 67))
            notes.add(SplitNote(i * 4, 4, 71))
        }
        notes.add(SplitNote(0, 4, 24))
        notes.add(SplitNote(4, 4, 36))
        val hand = HandSplitter.decide(notes)
        assertTrue("应当仍然按双手处理：$hand", hand is HandSplit.Split)
        assertEquals(HandSplitter.DEFAULT_THRESHOLD, (hand as HandSplit.Split).threshold)
    }

    @Test
    fun `空输入给默认阈值`() {
        assertEquals(HandSplit.Split(60), HandSplitter.decide(emptyList()))
    }
}
