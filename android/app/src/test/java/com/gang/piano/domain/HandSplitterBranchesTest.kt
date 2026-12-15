package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [HandSplitter] 里「切点不达标就退回默认阈值」的每一条校验。
 *
 * 分手切错的后果很隐蔽：谱面看着完整，但左右手全反了。校验退回默认值是有意的
 * 保守行为（宁可按中央 C 切，也不要被一两个离群音带跑），所以每一条退回路径
 * 都要有测试固定住。
 */
class HandSplitterBranchesTest {
    private fun chord(
        start: Int,
        pitches: List<Int>,
        dur: Int = 4,
    ): List<SplitNote> = pitches.map { SplitNote(start, dur, it) }

    @Test
    fun `音高全在中位线之上时切点两侧没有低音`() {
        // 全部 64：otsu 找不到切点，保留默认阈值 60，校验时 below 为 0
        val notes = (0 until 8).flatMap { chord(it * 4, listOf(64, 64, 64)) }

        assertEquals(HandSplit.Split(HandSplitter.DEFAULT_THRESHOLD), HandSplitter.decide(notes))
    }

    @Test
    fun `音高全在中位线之下时切点两侧没有高音`() {
        // 全部 40：默认阈值 60 之下全是低音，below 等于全部
        val notes = (0 until 8).flatMap { chord(it * 4, listOf(40, 40, 40)) }

        assertEquals(HandSplit.Split(HandSplitter.DEFAULT_THRESHOLD), HandSplitter.decide(notes))
    }

    @Test
    fun `低音占比过小时退回默认阈值`() {
        // 20 个和弦在 64 附近，只有 2 个低音：切点两侧比例 2/22 低于 0.15
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 10) {
            notes.addAll(chord(i * 4, listOf(64, 67, 71)))
        }
        notes.add(SplitNote(0, 4, 40))
        notes.add(SplitNote(4, 4, 41))

        assertEquals(HandSplit.Split(HandSplitter.DEFAULT_THRESHOLD), HandSplitter.decide(notes))
    }

    @Test
    fun `低音占比过大时退回默认阈值`() {
        // 反过来：20 个低音和弦，只有 2 个高音，切点两侧比例 20/22 高于 0.85
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 10) {
            notes.addAll(chord(i * 4, listOf(40, 43, 47)))
        }
        notes.add(SplitNote(0, 4, 88))
        notes.add(SplitNote(4, 4, 89))

        assertEquals(HandSplit.Split(HandSplitter.DEFAULT_THRESHOLD), HandSplitter.decide(notes))
    }

    @Test
    fun `两侧音域贴在一起时退回默认阈值`() {
        // 60 与 61 只差一个半音：切在连续音阶中间没有意义
        val notes = (0 until 8).flatMap { chord(it * 4, listOf(60, 61)) }

        assertEquals(HandSplit.Split(HandSplitter.DEFAULT_THRESHOLD), HandSplitter.decide(notes))
    }

    @Test
    fun `起音不重叠但持续发声密集时算双手`() {
        // 起音全错开（和弦比例 0），靠「平均同时响着几个音」这条线索识别
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 16) {
            notes.add(SplitNote(i, 16, 40))
            notes.add(SplitNote(i, 16, 52))
            notes.add(SplitNote(i, 16, 76))
        }

        val hand = HandSplitter.decide(notes)

        assertTrue("应当识别为双手：$hand", hand is HandSplit.Split)
    }

    @Test
    fun `起音不重叠且发声稀疏时算单手`() {
        // 每个音只占自己那一格，平均同时响着 1 个音
        val notes = (0 until 8).map { SplitNote(it * 4, 4, 60 + it) }

        assertEquals(HandSplit.Single(1), HandSplitter.decide(notes))
    }

    @Test
    fun `音高超出 0 到 127 时按边界计入分布`() {
        // otsu 用 128 长的计数数组，越界音高夹到边界上，不能让数组越界
        val notes = (0 until 8).flatMap { chord(it * 4, listOf(-5, 200)) }

        val hand = HandSplitter.decide(notes)

        assertTrue("应当识别为双手：$hand", hand is HandSplit.Split)
    }

    @Test
    fun `只有一个音时按单手处理`() {
        assertEquals(HandSplit.Single(1), HandSplitter.decide(listOf(SplitNote(0, 4, 72))))
        assertEquals(HandSplit.Single(2), HandSplitter.decide(listOf(SplitNote(0, 4, 36))))
    }

    @Test
    fun `时值为 0 的音也按 1 个单位计入跨度`() {
        // dur 为 0 会让跨度算成 0，除法直接崩；实现里 coerceAtLeast(1) 守着
        val notes = (0 until 8).map { SplitNote(it, 0, 60 + it) }

        assertEquals(HandSplit.Single(1), HandSplitter.decide(notes))
    }

    @Test
    fun `切点正好把两侧分开时采用 otsu 的结果`() {
        // 低音 40..47、高音 72..79，音域隔得很开，比例均衡
        val notes = mutableListOf<SplitNote>()
        for (i in 0 until 8) {
            notes.addAll(chord(i * 4, listOf(40 + i, 72 + i)))
        }

        val threshold = (HandSplitter.decide(notes) as HandSplit.Split).threshold

        assertTrue("切点应落在 47 与 72 之间，实际 $threshold", threshold in 48..72)
    }
}
