package com.gang.piano.domain.search

import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * 汉字 → 拼音首字母。用于"小星星"能被 "xxx" 搜到。
 *
 * 只需要首字母，不需要完整拼音，所以不引 pinyin4j / TinyPinyin 等大库。
 * 基于 GB2312 一级汉字（3755 个）按拼音排序的特性，将 Unicode 字符编码为
 * GB2312 后在编码空间做二分查找。生僻字（二级汉字）不在表里，返回 `'?'`。
 */
object PinyinIndex {
    private val GB2312: Charset = Charset.forName("GB2312")
    private const val UNKNOWN = '?'

    /**
     * 返回 [text] 中每个字符的拼音首字母。
     *
     * - ASCII 字母原样保留（大写化）
     * - ASCII 数字/标点保留
     * - 一级汉字 → 拼音首字母（A-Z）
     * - 其他字符（二级汉字、符号等）→ `'?'`
     */
    fun initials(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            sb.append(initialOf(ch))
        }
        return sb.toString()
    }

    /**
     * 单字符的拼音首字母。
     */
    @Suppress("ReturnCount") // 多条件快速返回比嵌套 if-else 更清晰
    fun initialOf(ch: Char): Char {
        if (ch in 'A'..'Z') return ch
        if (ch in 'a'..'z') return ch.uppercaseChar()
        if (ch in '0'..'9') return ch
        return lookupGb2312(ch)
    }

    @Suppress("ReturnCount") // 编码校验的多条件早返回
    private fun lookupGb2312(ch: Char): Char {
        val bytes =
            try {
                ch.toString().toByteArray(GB2312)
            } catch (
                @Suppress("SwallowedException") e: CharacterCodingException,
            ) {
                return UNKNOWN
            }
        if (bytes.size != 2) return UNKNOWN
        val code = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
        if (code !in GB2312_LEVEL1_START..GB2312_LEVEL1_END) return UNKNOWN
        return binarySearchLetter(code)
    }

    private fun binarySearchLetter(code: Int): Char {
        var lo = 0
        var hi = GB2312_BOUNDARIES.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (GB2312_BOUNDARIES[mid] <= code) {
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return if (hi >= 0) GB2312_LETTERS[hi] else UNKNOWN
    }
}
