package com.gang.piano.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PianoLayoutTest {
    @Test
    fun `黑键对齐到下方白键的右边界`() {
        // 43..70 从 G2 开始，44(G#2) 的基准白键是 43
        val layout = PianoLayout(43, 70, 1600f)
        val expected = layout.whiteLeft(43) + layout.whiteWidth - layout.blackWidth / 2f
        assertEquals(expected, layout.blackLeft(44), 0.01f)
    }

    @Test
    fun `起始音是黑键时它不该被画在最左边缘`() {
        // 曲目最低音 43 时键盘下限取 42，而 42 是 F#2（黑键），
        // 它的基准白键 41 不在键盘范围内。以前这种情况会返回 0，
        // 结果键盘最左边多出一个贴边的黑键。
        val layout = PianoLayout(42, 70, 1600f)
        assertTrue("42 应落在可视范围外，实际 ${layout.blackLeft(42)}", layout.blackLeft(42) < 0f)
        // 同一键盘里其余黑键不受影响
        val expected = layout.whiteLeft(43) + layout.whiteWidth - layout.blackWidth / 2f
        assertEquals(expected, layout.blackLeft(44), 0.01f)
    }

    @Test
    fun `白键宽度按白键个数均分`() {
        val layout = PianoLayout(42, 70, 1610f)
        // 42..70 里白键 16 个
        assertEquals(16, layout.whiteKeys.size)
        assertEquals(1610f / 16f, layout.whiteWidth, 0.01f)
    }

    @Test
    fun `音符中心落在对应白键或黑键中间`() {
        val layout = PianoLayout(43, 70, 1600f)
        assertEquals(layout.whiteLeft(48) + layout.whiteWidth / 2f, layout.centerX(48), 0.01f)
        assertEquals(layout.blackLeft(49) + layout.blackWidth / 2f, layout.centerX(49), 0.01f)
    }

    @Test
    fun `键宽封顶时键盘收窄并居中`() {
        val layout = PianoLayout(43, 70, 4000f, maxWhiteWidth = 80f)
        assertEquals(80f, layout.whiteWidth, 0.01f)
        assertEquals(80f * layout.whiteKeys.size, layout.contentWidth, 0.01f)
        assertEquals((4000f - layout.contentWidth) / 2f, layout.originX, 0.01f)
    }

    @Test
    fun `白键坐标对范围内的每个白键都正确`() {
        val layout = PianoLayout(21, 108, 1600f)
        // 预计算索引必须和逐个 indexOf 的结果一致
        layout.whiteKeys.forEachIndexed { index, midi ->
            assertEquals(originPlus(layout, index), layout.whiteLeft(midi), 0.01f)
        }
    }

    private fun originPlus(
        layout: PianoLayout,
        index: Int,
    ): Float = layout.originX + index * layout.whiteWidth

    @Test(expected = IllegalArgumentException::class)
    fun `向白键坐标传黑键直接失败`() {
        PianoLayout(43, 70, 1600f).whiteLeft(44)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `向白键坐标传范围外的键直接失败`() {
        PianoLayout(43, 70, 1600f).whiteLeft(100)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `向黑键坐标传白键直接失败`() {
        PianoLayout(43, 70, 1600f).blackLeft(43)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `向黑键坐标传范围外的键直接失败`() {
        PianoLayout(43, 70, 1600f).blackLeft(100)
    }

    @Test(expected = IllegalArgumentException::class)
    fun `范围里一个白键都没有时构造失败`() {
        // 42 是 F#2，42..42 里没有白键
        PianoLayout(42, 42, 1600f)
    }

    @Test
    fun `暴露键盘范围与尺寸`() {
        val layout = PianoLayout(43, 70, 1600f)

        assertEquals(43, layout.low)
        assertEquals(70, layout.high)
        assertEquals(1600f, layout.width, 0.01f)
        assertEquals(0.62f, layout.blackHeightRatio, 0.001f)

        assertTrue(layout.contains(43))
        assertTrue(layout.contains(70))
        assertTrue(!layout.contains(42))
        assertTrue(!layout.contains(71))
    }
}
