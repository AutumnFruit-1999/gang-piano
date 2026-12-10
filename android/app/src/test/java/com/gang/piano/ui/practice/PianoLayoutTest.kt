package com.gang.piano.ui.practice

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
}
