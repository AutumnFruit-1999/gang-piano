package com.gang.piano.domain.midi

import com.gang.piano.domain.AppError
import com.gang.piano.domain.ParseReason
import com.gang.piano.domain.failureOrFail
import com.gang.piano.domain.getOrFail
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * [MidiToMusicXml] 的输入校验、时值类型与谱面排布。
 *
 * 这里直接构造 [MidiSong] 而不是走 [MidiParser]：解析器会把一部分非法输入挡在前面，
 * 转换器自己的校验就测不到了。转换器是最后一道闸，它漏了就是坏谱进库。
 */
class MidiToMusicXmlBranchesTest {
    private fun song(
        ppq: Int = 480,
        notes: List<MidiNote> = listOf(MidiNote(60, 0, 480, 0, 0)),
        bpm: Double = 120.0,
        beats: Int = 4,
        beatType: Int = 4,
    ) = MidiSong(ppq, notes, bpm, beats, beatType, null)

    private fun xmlOf(song: MidiSong) = MidiToMusicXml.convert(song, "标题").getOrFail().xml

    /** 480 ppq 下 1 个十六分单位 = 120 tick。 */
    private fun note(
        units: Int,
        startUnits: Int = 0,
        midi: Int = 60,
    ) = MidiNote(midi, startUnits * 120L, units * 120L, 0, 0)

    // ---------------------------------------------------------------- 输入校验

    @Test
    fun `时间分辨率不为正时拒绝转换`() {
        assertEquals(
            AppError.Parse(ParseReason.OutOfRange("MIDI 时间分辨率", "0", "大于 0")),
            MidiToMusicXml.convert(song(ppq = 0), "t").failureOrFail(),
        )
    }

    @Test
    fun `拍号分子越界时拒绝转换`() {
        listOf(0, 33).forEach { beats ->
            assertEquals(
                "beats=$beats",
                AppError.Parse(ParseReason.OutOfRange("拍号分子", beats.toString(), "1 到 32")),
                MidiToMusicXml.convert(song(beats = beats), "t").failureOrFail(),
            )
        }
    }

    @Test
    fun `拍号分母越界时拒绝转换`() {
        listOf(0, 32).forEach { beatType ->
            assertEquals(
                "beatType=$beatType",
                AppError.Parse(ParseReason.OutOfRange("拍号分母", beatType.toString(), "1 到 16")),
                MidiToMusicXml.convert(song(beatType = beatType), "t").failureOrFail(),
            )
        }
    }

    @Test
    fun `速度越界时拒绝转换`() {
        listOf(10.0, 400.0).forEach { bpm ->
            assertEquals(
                "bpm=$bpm",
                AppError.Parse(ParseReason.OutOfRange("速度", bpm.toInt().toString(), "20 到 300")),
                MidiToMusicXml.convert(song(bpm = bpm), "t").failureOrFail(),
            )
        }
    }

    @Test
    fun `速度与拍号在边界值上通过`() {
        // 边界值本身合法：20 / 300 BPM、1 / 32 拍、1 / 16 分母
        assertTrue(xmlOf(song(bpm = 20.0, beats = 1, beatType = 1)).isNotEmpty())
        assertTrue(xmlOf(song(bpm = 300.0, beats = 32, beatType = 16)).isNotEmpty())
    }

    @Test
    fun `音高越界时拒绝转换`() {
        listOf(11, 121).forEach { midi ->
            assertEquals(
                "midi=$midi",
                AppError.Parse(ParseReason.OutOfRange("音高", midi.toString(), "12 到 120")),
                MidiToMusicXml.convert(song(notes = listOf(MidiNote(midi, 0, 480, 0, 0))), "t").failureOrFail(),
            )
        }
    }

    @Test
    fun `校验按固定顺序报第一处问题`() {
        // ppq 与拍号同时越界时报 ppq：顺序固定，错误信息才可预期
        assertEquals(
            AppError.Parse(ParseReason.OutOfRange("MIDI 时间分辨率", "0", "大于 0")),
            MidiToMusicXml.convert(song(ppq = 0, beats = 0, beatType = 0, bpm = 1.0), "t").failureOrFail(),
        )
    }

    // ---------------------------------------------------------------- 时值类型

    @Test
    fun `八种时值各自写出正确的音符类型`() {
        val expectations =
            listOf(
                16 to "<type>whole</type>",
                12 to "<type>half</type>",
                8 to "<type>half</type>",
                6 to "<type>quarter</type>",
                4 to "<type>quarter</type>",
                3 to "<type>eighth</type>",
                2 to "<type>eighth</type>",
                1 to "<type>16th</type>",
            )

        expectations.forEach { (units, type) ->
            val xml = xmlOf(song(notes = listOf(note(units))))
            assertTrue("units=$units 应写出 $type", xml.contains("        $type"))
        }
    }

    @Test
    fun `附点时值写出 dot 标记`() {
        // 12 = 附点二分，6 = 附点四分，3 = 附点八分
        listOf(12, 6, 3).forEach { units ->
            assertTrue("units=$units 应带附点", xmlOf(song(notes = listOf(note(units)))).contains("<dot/>"))
        }
        // 16 / 8 / 4 / 2 / 1 不带附点
        listOf(16, 8, 4, 2, 1).forEach { units ->
            assertFalse("units=$units 不该带附点", xmlOf(song(notes = listOf(note(units)))).contains("<dot/>"))
        }
    }

    @Test
    fun `一个时值放不下时拆成多段并用连音线接上`() {
        // 5 个单位只能拆成 4 + 1
        val xml = xmlOf(song(notes = listOf(note(5))))

        assertTrue(xml.contains("""<tie type="start"/>"""))
        assertTrue(xml.contains("""<tie type="stop"/>"""))
        assertTrue(xml.contains("""<tied type="start"/>"""))
        assertTrue(xml.contains("""<tied type="stop"/>"""))
    }

    // ---------------------------------------------------------------- 谱面排布

    @Test
    fun `跨小节的音用连音线接上`() {
        // 4/4 一个小节 16 个单位，32 个单位的音要横跨两小节
        val xml = xmlOf(song(notes = listOf(note(32))))

        assertTrue(xml.contains("""<measure number="2">"""))
        assertTrue(xml.contains("""<tie type="start"/>"""))
        assertTrue(xml.contains("""<tie type="stop"/>"""))
    }

    @Test
    fun `音符之间有空隙时补 forward`() {
        // 第一个音占 0..4，第二个音从 8 开始，中间空 4 个单位
        val xml = xmlOf(song(notes = listOf(note(4, startUnits = 0), note(4, startUnits = 8))))

        assertTrue(xml.contains("<forward><duration>4</duration></forward>"))
    }

    @Test
    fun `小节末尾没写满时补 forward`() {
        // 一个 4 拍的音之后小节还剩 12 个单位
        val xml = xmlOf(song(notes = listOf(note(4))))

        assertTrue(xml.contains("<forward><duration>12</duration></forward>"))
    }

    @Test
    fun `同一时刻的音组成和弦`() {
        val chord = listOf(note(4, midi = 60), note(4, midi = 64), note(4, midi = 67), note(4, midi = 72))

        val xml = xmlOf(song(notes = chord))

        assertTrue("同一时刻的多个音应写成和弦", xml.contains("<chord/>"))
    }

    @Test
    fun `黑键写成升号`() {
        val xml = xmlOf(song(notes = listOf(note(4, midi = 61))))

        assertTrue(xml.contains("<step>C</step><alter>1</alter>"))
    }

    @Test
    fun `白键不写 alter`() {
        val xml = xmlOf(song(notes = listOf(note(4, midi = 60))))

        assertFalse(xml.contains("<alter>"))
    }

    @Test
    fun `没有音符时生成一个全休止的小节`() {
        val converted = MidiToMusicXml.convert(song(notes = emptyList()), "空").getOrFail()

        assertEquals(0, converted.droppedNotes)
        assertTrue(converted.xml.contains("""<measure number="1">"""))
        assertFalse(converted.xml.contains("""<measure number="2">"""))
        // 两个谱表各一个整小节休止
        assertEquals(2, Regex("<rest/>").findAll(converted.xml).count())
    }

    @Test
    fun `曲名里的特殊字符被转义`() {
        val xml = MidiToMusicXml.convert(song(), "a&b<c>d\"e'f").getOrFail().xml

        assertTrue(xml.contains("a&amp;b&lt;c&gt;d&quot;e&apos;f"))
        // 转义后不能再出现裸的 <c>，否则 XML 结构就被曲名破坏了
        assertFalse(xml.contains("<c>"))
    }

    @Test
    fun `速度写进 sound 与 metronome 两处`() {
        val xml = xmlOf(song(bpm = 96.4))

        // roundToInt 之后是 96
        assertTrue(xml.contains("<per-minute>96</per-minute>"))
        assertTrue(xml.contains("""<sound tempo="96"/>"""))
    }

    @Test
    fun `拍号写进第一小节的 attributes`() {
        val xml = xmlOf(song(beats = 3, beatType = 8))

        assertTrue(xml.contains("<beats>3</beats><beat-type>8</beat-type>"))
        assertTrue(xml.contains("<staves>2</staves>"))
    }

    @Test
    fun `转换结果同时给出 xml 与丢弃数`() {
        val converted = MidiToMusicXml.convert(song(), "t").getOrFail()

        assertTrue(converted.xml.startsWith("""<?xml version="1.0" encoding="UTF-8"?>"""))
        assertEquals(0, converted.droppedNotes)
    }
}
