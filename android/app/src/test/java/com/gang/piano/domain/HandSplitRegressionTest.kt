package com.gang.piano.domain

import com.gang.piano.domain.midi.MidiParser
import com.gang.piano.domain.midi.MidiToMusicXml
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 用一段真实导出的 MIDI（右手旋律在 55-64，整体低音区）回归分手判定。
 * 固定阈值中央 C 会把 55-59 判给左手，按分布切分应把它们留在右手。
 */
class HandSplitRegressionTest {
    private fun loadResource(name: String): ByteArray =
        javaClass.classLoader!!.getResourceAsStream(name)!!.use { it.readBytes() }

    /** 从转换结果里抽出「音高 → 谱表」，同一个音高只记第一次出现的。 */
    private fun staffByMidi(xml: String): Map<Int, Int> {
        val steps = mapOf("C" to 0, "D" to 2, "E" to 4, "F" to 5, "G" to 7, "A" to 9, "B" to 11)
        val out = mutableMapOf<Int, Int>()
        for (block in xml.split("<note>").drop(1)) {
            val head = block.substringBefore("</note>")
            if (!head.contains("<pitch>")) continue
            val step = Regex("<step>([A-G])</step>").find(head)?.groupValues?.get(1) ?: continue
            val alter =
                Regex("<alter>(-?\\d+)</alter>")
                    .find(head)
                    ?.groupValues
                    ?.get(1)
                    ?.toInt() ?: 0
            val octave = Regex("<octave>(-?\\d+)</octave>").find(head)!!.groupValues[1].toInt()
            val staff = Regex("<staff>(\\d)</staff>").find(head)!!.groupValues[1].toInt()
            val midi = (octave + 1) * 12 + steps.getValue(step) + alter
            out.putIfAbsent(midi, staff)
        }
        return out
    }

    @Test
    fun `低音区真实MIDI按分布分手`() {
        val song = MidiParser.parse(loadResource("low-register.mid")).getOrFail()
        val xml = MidiToMusicXml.convert(song, "低音区分手测试").getOrFail().xml
        val staff = staffByMidi(xml)

        // 左手和弦 36/43/48 归第二谱表
        for (midi in listOf(36, 43, 48)) {
            assertEquals("音高 $midi 应在左手", 2, staff[midi])
        }
        // 右手旋律 55-64 即使低于中央 C 也留在第一谱表
        for (midi in listOf(55, 57, 59, 60, 62, 64)) {
            assertTrue("音高 $midi 应当出现在谱面里，实际 $staff", staff.containsKey(midi))
            assertEquals("音高 $midi 应在右手", 1, staff[midi])
        }
    }

    @Test
    fun `旋律加点缀低音的MIDI能分成双手`() {
        // 小星星：旋律 60-69，另有 43/48 的低音点在部分起音上同时按下。
        // 起音重叠率约 30%（超过 25% 的线），足以认定是双手织体：
        // 低音下探到 43/48，按分布会切在这之上，而不是挤在一行里当下加线。
        val song = MidiParser.parse(loadResource("xiao-xing-xing.mid")).getOrFail()
        val xml = MidiToMusicXml.convert(song, "小星星").getOrFail().xml
        val staff = staffByMidi(xml)

        assertEquals("低音 43/48 应在左手", mapOf(43 to 2, 48 to 2), staff.filterKeys { it < 50 })
        for (midi in listOf(60, 62, 64, 65, 67, 69)) {
            assertEquals("音高 $midi 应在右手，实际 $staff", 1, staff[midi])
        }
    }
}
