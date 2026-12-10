package com.gang.piano.ui.library

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 侧栏计数回归测试。
 *
 * 起因：侧栏「我的收藏」显示 1，点进去 0 首——收藏表里留着一个已经不在曲库的 id。
 * 规则：侧栏数字必须等于点进去能看到的曲目数。
 */
class LibraryCountsTest {

    private val library = setOf("beethoven-ode", "twinkle-user", "lowreg-user")

    @Test
    fun `全部都在曲库里时等于收藏数`() {
        val favs = listOf("beethoven-ode", "twinkle-user")
        assertEquals(2, countInLibrary(favs, library))
    }

    @Test
    fun `收藏里有已删除曲目的脏 id 时不计入`() {
        // practice/收藏里躺着上一版导入、后来被删掉的 user-xxx
        val favs = listOf("beethoven-ode", "user-deleted-1234")
        assertEquals(1, countInLibrary(favs, library))
    }

    @Test
    fun `收藏全脏时显示 0`() {
        val favs = listOf("user-gone-1", "user-gone-2")
        assertEquals(0, countInLibrary(favs, library))
    }

    @Test
    fun `空收藏返回 0`() {
        assertEquals(0, countInLibrary(emptyList(), library))
    }

    @Test
    fun `曲库还没加载时返回 0 而不是虚高`() {
        assertEquals(0, countInLibrary(listOf("beethoven-ode"), emptySet()))
    }

    @Test
    fun `重复 id 只数一次`() {
        val favs = listOf("twinkle-user", "twinkle-user", "beethoven-ode")
        assertEquals(2, countInLibrary(favs, library))
    }
}
