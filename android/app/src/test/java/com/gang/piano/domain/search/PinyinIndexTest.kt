package com.gang.piano.domain.search

import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

/**
 * 拼音首字母索引测试。
 *
 * 核心验证：读取 tools/pinyin_first_char.txt（3755 行），逐行断言每个一级汉字
 * 的首字母与脚本生成的结果一致。
 */
class PinyinIndexTest {
    /** 读取 tools/pinyin_first_char.txt 验证全部 3755 个一级汉字。 */
    @Test
    fun `all 3755 first-level chars match`() {
        val file = File(findProjectRoot(), "tools/pinyin_first_char.txt")
        assert(file.exists()) { "pinyin_first_char.txt not found at ${file.absolutePath}" }
        val lines = file.readLines().filter { it.isNotBlank() }
        assertEquals("GB2312 一级汉字应为 3755 个", 3755, lines.size)

        val failures = mutableListOf<String>()
        for ((idx, line) in lines.withIndex()) {
            val parts = line.split('\t')
            assertEquals("第 ${idx + 1} 行格式应为 字\\t字母", 2, parts.size)
            val ch = parts[0].single()
            val expected = parts[1].single()
            val actual = PinyinIndex.initialOf(ch)
            if (actual != expected) {
                failures.add("[$idx] '$ch'(U+${ch.code.toString(16).uppercase()}): expected=$expected actual=$actual")
            }
        }
        assert(failures.isEmpty()) {
            "拼音首字母不匹配（${failures.size} 个）:\n${failures.take(20).joinToString("\n")}"
        }
    }

    /** 边界字测试：每个字母区间的起始字。 */
    @Test
    fun `boundary chars`() {
        assertEquals('A', PinyinIndex.initialOf('啊')) // A 起始
        assertEquals('B', PinyinIndex.initialOf('芭')) // B 起始
        assertEquals('C', PinyinIndex.initialOf('擦')) // C 起始
        assertEquals('S', PinyinIndex.initialOf('撒')) // S 起始
        assertEquals('X', PinyinIndex.initialOf('昔')) // X 起始
        assertEquals('Z', PinyinIndex.initialOf('匝')) // Z 起始
    }

    /** 空字符串返回空字符串。 */
    @Test
    fun `empty string returns empty`() {
        assertEquals("", PinyinIndex.initials(""))
    }

    /** ASCII 字母保留大写。 */
    @Test
    fun `ascii letters preserved uppercase`() {
        assertEquals("HELLO", PinyinIndex.initials("Hello"))
        assertEquals("ABC123", PinyinIndex.initials("abc123"))
    }

    /** 混合中英文。 */
    @Test
    fun `mixed chinese and english`() {
        val result = PinyinIndex.initials("小A星")
        assertEquals("XAX", result)
    }

    /** 二级汉字返回 '?'。 */
    @Test
    fun `second-level chars return question mark`() {
        // 〇 (U+3007) 不是 GB2312 一级汉字
        assertEquals('?', PinyinIndex.initialOf('〇'))
    }

    /** 常用字快速验证。 */
    @Test
    fun `common chars spot check`() {
        assertEquals('X', PinyinIndex.initialOf('小'))
        assertEquals('X', PinyinIndex.initialOf('星'))
        assertEquals('X', PinyinIndex.initialOf('星'))
        assertEquals('Z', PinyinIndex.initialOf('中'))
        assertEquals('G', PinyinIndex.initialOf('国'))
        assertEquals('R', PinyinIndex.initialOf('人'))
        assertEquals('M', PinyinIndex.initialOf('民'))
    }

    /**
     * 向上搜索项目根目录（含 tools/ 的那层）。
     */
    private fun findProjectRoot(): File {
        var dir = File(System.getProperty("user.dir"))
        while (dir.parentFile != null) {
            if (File(dir, "tools/pinyin_first_char.txt").exists()) return dir
            dir = dir.parentFile
        }
        error("Cannot find project root with tools/pinyin_first_char.txt")
    }
}
