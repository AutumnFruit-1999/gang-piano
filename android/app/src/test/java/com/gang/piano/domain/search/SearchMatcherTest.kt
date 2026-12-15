package com.gang.piano.domain.search

import com.gang.piano.data.ScoreMeta
import com.gang.piano.domain.Difficulty
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchMatcherTest {
    private fun score(
        title: String = "小星星",
        composer: String = "莫扎特",
        tags: List<String> = listOf("古典", "入门"),
    ): ScoreMeta =
        ScoreMeta(
            id = "test-1",
            title = title,
            composer = composer,
            difficulty = Difficulty.BEGINNER,
            bpm = 120,
            durationSec = 60,
            tags = tags,
            scorePath = "scores/test.musicxml",
        )

    // region parseKeywords

    @Test
    fun `parseKeywords - empty string returns empty list`() {
        assertEquals(emptyList<String>(), SearchMatcher.parseKeywords(""))
        assertEquals(emptyList<String>(), SearchMatcher.parseKeywords("   "))
    }

    @Test
    fun `parseKeywords - single keyword`() {
        assertEquals(listOf("hello"), SearchMatcher.parseKeywords("Hello"))
    }

    @Test
    fun `parseKeywords - multiple keywords split by spaces`() {
        assertEquals(listOf("小", "星"), SearchMatcher.parseKeywords("小 星"))
        assertEquals(listOf("a", "b", "c"), SearchMatcher.parseKeywords("  A  B  C  "))
    }

    // endregion

    // region matches

    @Test
    fun `matches - empty keywords match everything`() {
        assertTrue(SearchMatcher.matches(score(), emptyList(), "xxx"))
    }

    @Test
    fun `matches - single keyword in title`() {
        val kw = SearchMatcher.parseKeywords("星")
        assertTrue(SearchMatcher.matches(score(), kw, "xxx"))
    }

    @Test
    fun `matches - single keyword in composer`() {
        val kw = SearchMatcher.parseKeywords("莫扎特")
        assertTrue(SearchMatcher.matches(score(), kw, "xxx"))
    }

    @Test
    fun `matches - single keyword in tags`() {
        val kw = SearchMatcher.parseKeywords("古典")
        assertTrue(SearchMatcher.matches(score(), kw, "xxx"))
    }

    @Test
    fun `matches - pinyin initials`() {
        val kw = SearchMatcher.parseKeywords("xxx")
        val pinyin = PinyinIndex.initials("小星星").lowercase()
        assertTrue(SearchMatcher.matches(score(), kw, pinyin))
    }

    @Test
    fun `matches - multiple keywords AND logic`() {
        val kw = SearchMatcher.parseKeywords("小 莫扎特")
        assertTrue(SearchMatcher.matches(score(), kw, "xxx"))
    }

    @Test
    fun `matches - multiple keywords all must match`() {
        val kw = SearchMatcher.parseKeywords("小 贝多芬")
        assertFalse(SearchMatcher.matches(score(), kw, "xxx"))
    }

    @Test
    fun `matches - case insensitive`() {
        val s = score(title = "Moonlight Sonata", composer = "Beethoven")
        val kw = SearchMatcher.parseKeywords("moonlight beethoven")
        assertTrue(SearchMatcher.matches(s, kw, ""))
    }

    @Test
    fun `matches - no result`() {
        val kw = SearchMatcher.parseKeywords("不存在的曲目")
        assertFalse(SearchMatcher.matches(score(), kw, "xxx"))
    }

    // endregion

    // region findHighlightRanges

    @Test
    fun `findHighlightRanges - empty keywords returns empty`() {
        assertEquals(emptyList<IntRange>(), SearchMatcher.findHighlightRanges("hello", emptyList()))
    }

    @Test
    fun `findHighlightRanges - single match`() {
        val ranges = SearchMatcher.findHighlightRanges("小星星", listOf("星"))
        assertEquals(listOf(1..2), ranges)
    }

    @Test
    fun `findHighlightRanges - overlapping ranges merged`() {
        val ranges = SearchMatcher.findHighlightRanges("abcde", listOf("bc", "cd"))
        assertEquals(listOf(1..3), ranges)
    }

    @Test
    fun `findHighlightRanges - multiple non-overlapping`() {
        val ranges = SearchMatcher.findHighlightRanges("abc xyz", listOf("abc", "xyz"))
        assertEquals(listOf(0..2, 4..6), ranges)
    }

    // endregion
}
