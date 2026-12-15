package com.gang.piano.domain.search

import com.gang.piano.data.ScoreMeta

/**
 * 多关键词搜索匹配器。
 *
 * 匹配规则：空格分隔的多个关键词全部命中才算匹配（AND）。
 * 每个关键词在以下任一字段命中即算：title、composer、tags、标题的拼音首字母。
 * 大小写不敏感。
 */
object SearchMatcher {
    /**
     * 将查询字符串拆分为小写关键词列表。
     * 空字符串返回空列表（表示不过滤）。
     */
    fun parseKeywords(query: String): List<String> =
        query
            .trim()
            .lowercase()
            .split("\\s+".toRegex())
            .filter { it.isNotEmpty() }

    /**
     * 判断 [score] 是否匹配所有 [keywords]。
     *
     * @param pinyinInitials 预计算的标题拼音首字母（小写），由调用方缓存。
     */
    fun matches(
        score: ScoreMeta,
        keywords: List<String>,
        pinyinInitials: String,
    ): Boolean {
        if (keywords.isEmpty()) return true
        val titleLower = score.title.lowercase()
        val composerLower = score.composer.lowercase()
        val tagsLower = score.tags.joinToString(" ") { it.lowercase() }
        val pinyinLower = pinyinInitials.lowercase()
        return keywords.all { kw ->
            titleLower.contains(kw) ||
                composerLower.contains(kw) ||
                tagsLower.contains(kw) ||
                pinyinLower.contains(kw)
        }
    }

    /**
     * 在 [text] 中查找所有 [keywords] 的命中区间（用于高亮）。
     * 返回 (startIndex, endIndex) 列表，按 startIndex 排序且不重叠。
     */
    fun findHighlightRanges(
        text: String,
        keywords: List<String>,
    ): List<IntRange> {
        if (keywords.isEmpty() || text.isEmpty()) return emptyList()
        val textLower = text.lowercase()
        val ranges = mutableListOf<IntRange>()
        for (kw in keywords) {
            var start = 0
            while (true) {
                val idx = textLower.indexOf(kw, start)
                if (idx < 0) break
                ranges.add(idx until idx + kw.length)
                start = idx + 1
            }
        }
        return mergeOverlapping(ranges.sortedBy { it.first })
    }

    private fun mergeOverlapping(sorted: List<IntRange>): List<IntRange> {
        if (sorted.isEmpty()) return emptyList()
        val merged = mutableListOf(sorted.first())
        for (range in sorted.drop(1)) {
            val last = merged.last()
            if (range.first <= last.last + 1) {
                merged[merged.size - 1] = last.first..maxOf(last.last, range.last)
            } else {
                merged.add(range)
            }
        }
        return merged
    }
}
