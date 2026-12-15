package com.gang.piano.data

import com.gang.piano.domain.AppError
import com.gang.piano.domain.ParseReason
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UserScoreImporterTest {
    private val goodXml =
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <score-partwise>
          <work><work-title>测试小曲</work-title></work>
          <movement-title>测试小曲</movement-title>
          <identification><creator type="composer">张三</creator></identification>
          <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
          <part id="P1">
            <measure number="1">
              <attributes>
                <divisions>1</divisions>
                <time><beats>4</beats><beat-type>4</beat-type></time>
              </attributes>
              <direction>
                <direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>100</per-minute></metronome></direction-type>
                <sound tempo="100"/>
              </direction>
              <note><pitch><step>C</step><octave>4</octave></pitch><duration>4</duration><voice>1</voice><staff>1</staff></note>
            </measure>
          </part>
        </score-partwise>
        """.trimIndent().toByteArray(Charsets.UTF_8)

    @Test
    fun `合法 MusicXML 导入成功并提取元数据`() {
        val result = UserScoreImporter.inspect("我的曲子.musicxml", goodXml)
        assertTrue(result.reason.toString(), result.ok)
        val score = result.score!!
        assertEquals("测试小曲", score.meta.title)
        assertEquals("张三", score.meta.composer)
        assertEquals(100, score.meta.bpm)
        assertEquals(1, score.timeline.notes.size)
        assertTrue(score.meta.id.startsWith("user-"))
        assertTrue(score.meta.tags.contains("我的导入"))
        assertNotNull(score.xml)
    }

    /** 最小可用 MIDI：120 BPM、480 PPQ、一个中央 C 四分音符。 */
    private fun tinyMidi(): ByteArray =
        byteArrayOf(
            'M'.code.toByte(),
            'T'.code.toByte(),
            'h'.code.toByte(),
            'd'.code.toByte(),
            0,
            0,
            0,
            6,
            0,
            0, // format 0
            0,
            1, // 1 条轨道
            0x01,
            0xE0.toByte(), // 480 PPQ
            'M'.code.toByte(),
            'T'.code.toByte(),
            'r'.code.toByte(),
            'k'.code.toByte(),
            0,
            0,
            0,
            20,
            0x00,
            0xFF.toByte(),
            0x51,
            0x03,
            0x07,
            0xA1.toByte(),
            0x20, // tempo 120
            0x00,
            0x90.toByte(),
            60,
            64, // note on C4
            0x83.toByte(),
            0x60,
            0x80.toByte(),
            60,
            64, // delta 480 + note off
            0x00,
            0xFF.toByte(),
            0x2F,
            0x00, // end of track
        )

    @Test
    fun `MIDI 导入成功并转成 MusicXML`() {
        val result = UserScoreImporter.inspect("小曲.mid", tinyMidi())
        assertTrue(result.reason.toString(), result.ok)
        val score = result.score!!
        assertEquals(1, score.timeline.notes.size)
        assertEquals(60, score.timeline.notes[0].midi)
        assertEquals(120, score.meta.bpm.toInt())
        assertTrue(score.meta.tags.contains("MIDI 转换"))
        assertTrue(score.xml.contains("<score-partwise"))
    }

    @Test
    fun `损坏的 MIDI 给出具体原因`() {
        val result = UserScoreImporter.inspect("曲子.mid", byteArrayOf(0x4d, 0x54, 0x68, 0x64))
        assertFalse(result.ok)
        // 只有 MThd 四个字，读取头部长度时数据就已经用完
        assertEquals(AppError.Parse(ParseReason.Midi.Truncated), result.reason)
    }

    @Test
    fun `未知格式给出格式不支持原因`() {
        val result = UserScoreImporter.inspect("曲子.pdf", goodXml)
        assertFalse(result.ok)
        assertEquals(
            AppError.Parse(ParseReason.Import.UnsupportedExtension("pdf")),
            result.reason,
        )
    }

    @Test
    fun `损坏的 XML 给出谱面损坏原因`() {
        val result = UserScoreImporter.inspect("坏谱.musicxml", "<score-partwise><part>".toByteArray())
        assertFalse(result.ok)
        val reason = (result.reason as AppError.Parse).reason
        assertTrue(reason.toString(), reason is ParseReason.MusicXml.MalformedXml)
    }

    @Test
    fun `空文件给出可读原因`() {
        val result = UserScoreImporter.inspect("空.musicxml", ByteArray(0))
        assertFalse(result.ok)
        assertEquals(AppError.Parse(ParseReason.Import.EmptyFile), result.reason)
    }

    @Test
    fun `没有音符的谱面被拒绝`() {
        val xml =
            """
            <?xml version="1.0"?>
            <score-partwise>
              <part-list><score-part id="P1"><part-name>P</part-name></score-part></part-list>
              <part id="P1"><measure number="1">
                <attributes><divisions>1</divisions></attributes>
                <note><rest/><duration>4</duration><voice>1</voice><staff>1</staff></note>
              </measure></part>
            </score-partwise>
            """.trimIndent().toByteArray(Charsets.UTF_8)
        val result = UserScoreImporter.inspect("只有休止.musicxml", xml)
        assertFalse(result.ok)
        assertEquals(AppError.Parse(ParseReason.MusicXml.NoNote), result.reason)
    }
}
